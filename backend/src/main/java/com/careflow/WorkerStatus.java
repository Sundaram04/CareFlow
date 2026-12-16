package com.careflow;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.InstantSource;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component("workerPoll")
class WorkerStatus implements HealthIndicator {
    private static final long QUEUE_SAMPLE_MS = 5_000;
    private final InstantSource clock;
    private final boolean enabled;
    private final long staleAfterMs;
    private final long slowAfterNanos;
    private final Counter completed;
    private final Counter retried;
    private final Counter failed;
    private final Counter pollErrors;
    private final Timer processing;
    private volatile Long lastPollMillis;
    private volatile Long lastDeliveryMillis;
    private volatile Long activeSinceNanos;
    private volatile boolean lastPollFailed;
    private volatile boolean draining;
    private volatile QueueSample queue;
    private long nextPollMillis;
    private int consecutivePollFailures;

    @Autowired
    WorkerStatus(MeterRegistry registry, @Value("${careflow.worker.enabled}") boolean enabled,
                 @Value("${careflow.worker.stale-after:30s}") Duration staleAfter,
                 @Value("${careflow.worker.slow-after:5s}") Duration slowAfter) {
        this(registry, enabled, staleAfter, slowAfter, InstantSource.system());
    }

    WorkerStatus(MeterRegistry registry, boolean enabled, Duration staleAfter, Duration slowAfter, InstantSource clock) {
        this.clock = clock;
        this.enabled = enabled;
        this.staleAfterMs = staleAfter.toMillis();
        this.slowAfterNanos = slowAfter.toNanos();
        completed = registry.counter("careflow.jobs.completed");
        retried = registry.counter("careflow.jobs.retried");
        failed = registry.counter("careflow.jobs.failed");
        pollErrors = registry.counter("careflow.worker.poll.errors");
        processing = Timer.builder("careflow.job.processing.duration").publishPercentileHistogram().register(registry);
        Gauge.builder("careflow.worker.heartbeat.timestamp", this, status -> seconds(status.lastPollMillis)).baseUnit("seconds").register(registry);
        Gauge.builder("careflow.worker.last.successful.delivery.timestamp", this, status -> seconds(status.lastDeliveryMillis)).baseUnit("seconds").register(registry);
        registry.gauge("careflow.jobs.processing", this, status -> status.activeSinceNanos == null ? 0 : 1);
        registry.gauge("careflow.jobs.overdue.processing", this, WorkerStatus::overdue);
        registry.gauge("careflow.jobs.queued", this, status -> status.queue == null ? Double.NaN : status.queue.ready());
        registry.gauge("careflow.jobs.retry.waiting", this, status -> status.queue == null ? Double.NaN : status.queue.retryWaiting());
        Gauge.builder("careflow.oldest.queued.job.age", this, status -> status.queue == null ? Double.NaN : status.queue.oldestSeconds())
                .baseUnit("seconds").register(registry);
        Gauge.builder("careflow.queue.sample.timestamp", this, status -> status.queue == null ? Double.NaN : seconds(status.queue.atMillis()))
                .baseUnit("seconds").register(registry);
    }

    @Override
    public Health health() {
        Long lastPoll = lastPollMillis;
        if (!enabled || draining || lastPollFailed || lastPoll == null || clock.millis() - lastPoll > staleAfterMs) {
            return Health.outOfService().build();
        }
        return Health.up().build();
    }

    @EventListener(ContextClosedEvent.class)
    void drain() { draining = true; }

    boolean isDraining() { return draining; }

    boolean canPoll() { return !draining && clock.millis() >= nextPollMillis; }

    void pollSucceeded() {
        lastPollMillis = clock.millis();
        lastPollFailed = false;
        consecutivePollFailures = 0;
        nextPollMillis = 0;
    }

    boolean pollFailed() {
        boolean firstFailure = !lastPollFailed;
        lastPollFailed = true;
        consecutivePollFailures = Math.min(consecutivePollFailures + 1, 4);
        nextPollMillis = clock.millis() + (500L << consecutivePollFailures);
        pollErrors.increment();
        return firstFailure;
    }

    void beginDelivery() { activeSinceNanos = System.nanoTime(); }

    void finishDelivery() {
        Long started = activeSinceNanos;
        if (started != null) processing.record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
        activeSinceNanos = null;
    }

    void record(RecoveryService.DeliveryOutcome outcome) {
        switch (outcome) {
            case DELIVERED -> {
                lastDeliveryMillis = clock.millis();
                completed.increment();
            }
            case RETRIED -> retried.increment();
            case FAILED -> failed.increment();
            case SKIPPED -> { }
        }
    }

    void sampleQueue(JdbcTemplate jdbc) {
        long now = clock.millis();
        if (queue != null && now - queue.atMillis() < QUEUE_SAMPLE_MS) return;
        queue = jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE due_at<=now()),
                       count(*) FILTER (WHERE attempts>0 AND due_at>now()),
                       coalesce(max(extract(epoch FROM (now()-due_at))) FILTER (WHERE due_at<=now()), 0)
                FROM workflow_job WHERE state='QUEUED'
                """, (rs, n) -> new QueueSample(now, rs.getLong(1), rs.getLong(2), rs.getDouble(3)));
    }

    private double overdue() {
        Long started = activeSinceNanos;
        return started != null && System.nanoTime() - started > slowAfterNanos ? 1 : 0;
    }

    private static double seconds(Long millis) { return millis == null ? Double.NaN : millis / 1_000.0; }

    private record QueueSample(long atMillis, long ready, long retryWaiting, double oldestSeconds) {}
}
