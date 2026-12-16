package com.careflow;

import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.TransactionException;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "careflow.worker.enabled", havingValue = "true")
class WorkflowWorker {
    private static final org.slf4j.Logger log = LoggerFactory.getLogger(WorkflowWorker.class);
    private final JdbcTemplate jdbc;
    private final RecoveryService recovery;
    private final WorkspaceService workspaces;
    private final WorkerStatus status;

    WorkflowWorker(JdbcTemplate jdbc, RecoveryService recovery, WorkspaceService workspaces, WorkerStatus status) {
        this.jdbc = jdbc;
        this.recovery = recovery;
        this.workspaces = workspaces;
        this.status = status;
    }

    @Scheduled(fixedDelay = 60_000)
    void cleanUpDemos() {
        if (status.isDraining()) return;
        try {
            workspaces.deleteExpiredDemos();
        } catch (RuntimeException failure) {
            log.warn("Expired demo cleanup failed errorType={}", failure.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${careflow.worker.poll-ms:500}")
    void tick() {
        if (!status.canPoll()) return;
        try {
            for (var job : jdbc.queryForList("""
                    SELECT id,agency_id,attempts,correlation_id FROM workflow_job WHERE state='QUEUED' AND due_at<=now()
                    ORDER BY due_at,id LIMIT 50
                    """)) {
                if (status.isDraining()) return;
                deliver((String) job.get("agency_id"), (UUID) job.get("id"), (Integer) job.get("attempts"),
                        (UUID) job.get("correlation_id"));
            }
            for (var item : jdbc.queryForList("""
                    SELECT id,agency_id FROM recovery_case
                    WHERE status NOT IN ('ASSIGNED','ESCALATED') AND deadline_at<=now()
                    ORDER BY deadline_at,id LIMIT 50
                    """)) {
                if (status.isDraining()) return;
                recovery.expire((String) item.get("agency_id"), (UUID) item.get("id"));
            }
            status.sampleQueue(jdbc);
            status.pollSucceeded();
        } catch (RuntimeException failure) {
            if (status.pollFailed()) log.warn("Workflow polling failed errorType={}", failure.getClass().getSimpleName());
        }
    }

    private void deliver(String agency, UUID id, int expectedAttempts, UUID correlationId) {
        status.beginDelivery();
        try (var jobContext = MDC.putCloseable("jobId", id.toString());
             var correlation = correlationId == null ? null : MDC.putCloseable("correlationId", correlationId.toString())) {
            RecoveryService.DeliveryOutcome outcome;
            try {
                outcome = recovery.deliver(agency, id, expectedAttempts);
            } catch (RuntimeException failure) {
                if (failure instanceof TransactionException
                        || (failure instanceof DataAccessException && !(failure instanceof DataIntegrityViolationException))) {
                    throw failure;
                }
                outcome = recovery.recordDeliveryFailure(agency, id, expectedAttempts);
                log.warn("Simulated delivery failed jobId={} attempt={} outcome={} errorType={}",
                        id, expectedAttempts + 1, outcome, failure.getClass().getSimpleName());
            }
            status.record(outcome);
            if (outcome == RecoveryService.DeliveryOutcome.DELIVERED) log.info("Simulated delivery committed");
        } finally {
            status.finishDelivery();
        }
    }
}
