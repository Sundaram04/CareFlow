package com.careflow;

import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "careflow.worker.enabled", havingValue = "true")
class WorkflowWorker {
    private static final org.slf4j.Logger log = LoggerFactory.getLogger(WorkflowWorker.class);
    private final JdbcTemplate jdbc;
    private final RecoveryService recovery;
    private final WorkspaceService workspaces;

    WorkflowWorker(JdbcTemplate jdbc, RecoveryService recovery, WorkspaceService workspaces) {
        this.jdbc = jdbc;
        this.recovery = recovery;
        this.workspaces = workspaces;
    }

    @Scheduled(fixedDelay = 60_000)
    void cleanUpDemos() {
        workspaces.deleteExpiredDemos();
    }

    @Scheduled(fixedDelayString = "${careflow.worker.poll-ms:500}")
    void tick() {
        for (var job : jdbc.queryForList("""
                SELECT id,agency_id FROM workflow_job WHERE state='QUEUED' AND due_at<=now()
                ORDER BY due_at,id LIMIT 50
                """)) {
            UUID id = (UUID) job.get("id");
            String agency = (String) job.get("agency_id");
            try {
                recovery.deliver(agency, id);
            } catch (RuntimeException error) {
                log.warn("Simulated delivery job {} failed", id, error);
                recovery.recordDeliveryFailure(agency, id);
            }
        }
        for (var item : jdbc.queryForList("""
                SELECT id,agency_id FROM recovery_case
                WHERE status NOT IN ('ASSIGNED','ESCALATED') AND deadline_at<=now()
                ORDER BY deadline_at,id LIMIT 50
                """)) {
            recovery.expire((String) item.get("agency_id"), (UUID) item.get("id"));
        }
    }
}
