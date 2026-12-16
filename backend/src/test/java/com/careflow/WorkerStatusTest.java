package com.careflow;

import static org.assertj.core.api.Assertions.assertThat;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;

class WorkerStatusTest {
    private final AtomicReference<Instant> clock = new AtomicReference<>(Instant.EPOCH);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final WorkerStatus worker = new WorkerStatus(meters, true, Duration.ofSeconds(30), Duration.ofSeconds(5), clock::get);

    @Test
    void idlePollsAreHealthyUntilStaleAndDrainingNeverReportsReady() {
        clock.set(Instant.parse("2026-12-16T12:00:00Z"));
        assertThat(worker.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        worker.pollSucceeded();
        assertThat(worker.health().getStatus()).isEqualTo(Status.UP);
        assertThat(meters.get("careflow.worker.last.successful.delivery.timestamp").gauge().value()).isNaN();

        clock.set(Instant.parse("2026-12-16T12:00:31Z"));
        assertThat(worker.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        worker.pollSucceeded();
        assertThat(worker.health().getStatus()).isEqualTo(Status.UP);
        assertThat(worker.pollFailed()).isTrue();
        assertThat(worker.pollFailed()).isFalse();
        assertThat(worker.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        worker.pollSucceeded();
        worker.drain();
        assertThat(worker.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(meters.get("careflow.worker.poll.errors").counter().count()).isEqualTo(2);
    }

    @Test
    void onlyCommittedOutcomesUpdateDeliveryCounters() {
        clock.set(Instant.ofEpochSecond(42));
        worker.beginDelivery();
        assertThat(meters.get("careflow.jobs.processing").gauge().value()).isEqualTo(1);
        worker.record(RecoveryService.DeliveryOutcome.SKIPPED);
        worker.record(RecoveryService.DeliveryOutcome.RETRIED);
        worker.record(RecoveryService.DeliveryOutcome.FAILED);
        assertThat(meters.get("careflow.worker.last.successful.delivery.timestamp").gauge().value()).isNaN();
        worker.record(RecoveryService.DeliveryOutcome.DELIVERED);
        worker.finishDelivery();

        assertThat(meters.get("careflow.jobs.processing").gauge().value()).isZero();
        assertThat(meters.get("careflow.job.processing.duration").timer().count()).isEqualTo(1);
        assertThat(meters.get("careflow.jobs.completed").counter().count()).isEqualTo(1);
        assertThat(meters.get("careflow.jobs.retried").counter().count()).isEqualTo(1);
        assertThat(meters.get("careflow.jobs.failed").counter().count()).isEqualTo(1);
        assertThat(meters.get("careflow.worker.last.successful.delivery.timestamp").gauge().value()).isEqualTo(42);
    }
}
