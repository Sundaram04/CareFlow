# CareFlow application operations

CareFlow stores outreach jobs and their simulated effects in PostgreSQL. Base Compose runs one API and one separate worker. Railway interactive mode schedules work inside the API process. The Railway read-only release starts no scheduled worker. TripPulse can continue to handle infrastructure monitoring and can watch CareFlow's public readiness route.

## Probes and metrics

| Endpoint | Meaning |
| --- | --- |
| `/healthz` on Caddy | Public API readiness. Returns `503` when the API cannot take traffic or obtain a database connection. |
| `/actuator/health/liveness` on the backend | Spring application liveness. A database outage does not make a live JVM unhealthy. |
| `/actuator/health/readiness` on the backend | Application startup/readiness and DataSource connectivity. |
| `/actuator/health/worker` on the worker JVM, or on the API JVM in embedded mode | Database and lifecycle readiness plus a recently completed poll. The initial state, disabled scheduler, a failed poll, a stale poll, and drain all report `503`. Idle workers remain ready when polls succeed. |
| `/actuator/metrics` and `/actuator/metrics/{name}` on the backend | Private Micrometer diagnostics. Set `CARE_METRICS_TOKEN` to a random value of at least 32 characters and present it as a Bearer token from the private network. The default denies access. Caddy does not forward Actuator routes. |

| Metric | Interpretation |
| --- | --- |
| `careflow.worker.heartbeat.timestamp` | Last completed job and deadline polling cycle in epoch seconds. No value before the first success. |
| `careflow.worker.last.successful.delivery.timestamp` | Last committed poller delivery of new offers in epoch seconds. An empty queue has no effect on this value. |
| `careflow.worker.poll.errors` | Failed cycles. A single outage can cause multiple failures, with capped backoff between cycles. |
| `careflow.jobs.queued`, `careflow.jobs.retry.waiting` | Ready-to-run jobs and jobs waiting for retry backoff. Sampled every five seconds at most. |
| `careflow.oldest.queued.job.age`, `careflow.queue.sample.timestamp` | Seconds since the oldest eligible job became due and the sample's epoch time. Zero age means no eligible jobs at sample time. |
| `careflow.jobs.processing`, `careflow.jobs.overdue.processing` | This worker's in-flight delivery attempt and whether its elapsed time exceeded `CARE_WORKER_SLOW_AFTER`. Includes lock wait. |
| `careflow.jobs.completed`, `careflow.jobs.retried`, `careflow.jobs.failed` | Process-local counters for committed delivery, retry, and terminal failure. Re-read or reset when the process restarts. |
| `careflow.job.processing.duration` | End-to-end attempt duration, including lock wait and retry bookkeeping when applicable. |
| `hikaricp.connections.*` | Connection usage, acquisition, waiting, and timeouts from the existing Hikari pool. |

Compare counters over time for throughput and outcome rates. Multiple workers sample the same database queue. Use one fresh snapshot for a shared backlog and aggregate process-local counters or in-flight gauges across workers. Keep job and agency identifiers out of metric labels. A Prometheus-format endpoint can be added through the Micrometer registry if TripPulse gains a private scrape path. The current integration surface is status-only HTTP probing and authenticated Micrometer diagnostics.

## Investigating failures

1. Check `/healthz`, then check liveness and worker readiness directly on the backend. If liveness stays up and readiness fails, check PostgreSQL reachability and the pool's pending and timeout metrics.
2. If API readiness is up and worker readiness fails, check the worker container or embedded scheduler, last completed poll, and queue sample timestamp. Growing queue age with an old heartbeat identifies a stalled drain path or poller. High in-flight duration with healthy PostgreSQL can indicate an agency row lock.
3. Use the `X-Request-ID` from a queued outreach response. Follow `correlationId` in JSON logs from the API into the worker, then use the logged `jobId` and case audit to inspect outcomes. `CARE_SERVICE_NAME` and `CARE_ENVIRONMENT` label the log stream. Keep payloads, reply text, cookies, passwords, and tokens out of operational logs. The case activity remains a separate product audit trail.
4. During an outage, allow polling to recover after PostgreSQL returns. A connection or transaction interruption leaves the retry budget intact. A job-specific failure records two bounded retries, then marks the job `FAILED` and an open case `NEEDS_REVIEW`. Leave terminal jobs for coordinator review or escalation. Directly editing attempts or resetting terminal state bypasses that workflow.
5. For planned shutdown, stop accepting new work and let the current transaction finish. The worker has an eight-second transaction budget by default, and Compose gives the process up to 35 seconds to stop. If the database rolls back after a hard kill, a replacement worker can process the same queued job. The agency lock, attempt check, and delivery marker prevent duplicate committed effects.

## Incident verification

Create a fresh `careflow-drill-*` Compose project on loopback with its own fictional database volume. The script stops PostgreSQL, kills a worker, and installs a temporary SQL trigger. Never point the drill at an existing development deployment or a public URL.

```powershell
$env:COMPOSE_PROJECT_NAME = 'careflow-drill-local'
$env:COMPOSE_ENV_FILES = '.env.example'
$env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N')
$env:CARE_WEB_BIND = '127.0.0.1:18188'
$env:CAREFLOW_URL = 'http://localhost:18188'
$env:CARE_METRICS_TOKEN = [guid]::NewGuid().ToString('N')
docker compose up -d --build --wait
node evaluation/worker-restart.mjs
node evaluation/worker-reliability.mjs
docker compose down
```

| Scenario | Check |
| --- | --- |
| Worker stopped before enqueue | The existing restart drill verifies one delivery event per offer and one overdue escalation when the worker returns. |
| Worker blocked by a database lock | The fault drill observes a timed-out transaction. The job is still queued with zero spent attempts, and worker readiness reports unavailable. |
| Worker killed mid-transaction | The fault drill kills the worker after the insert and before the offer update commits. It checks zero persisted deliveries before restart, followed by one marker and audit event per offer. |
| PostgreSQL outage and recovery | The fault drill checks that liveness stays up while readiness fails, then verifies the same API and worker processes recover and committed rows remain consistent. |
| Poison job, repeated failures, and two workers | The fault drill injects a constraint failure on one fictional case and starts a second worker. It checks exactly two retry events and one terminal failure, plus one successful delivery for a neighboring job. |
| API crash and graceful stop during active work | Rehearse separately in a fresh project. Restart the API and verify persisted jobs and a returning invited user's sign-in. Stop a worker during a known transaction and compare job, offer, delivery, and audit rows before and after restart. JVM browser sessions can be lost on an API restart. |
| Stale paused worker and pool saturation | The worker unit test checks heartbeat expiration. In a disposable stack, pause polling or exhaust a small Hikari pool and check that stale or unavailable status clears after release. |
| Restore and Flyway migration | Rehearse the [documented restore](08-deployment-runbook.md#backup-and-rollback) in a separate pgvector database. Verify Flyway startup, tenant boundaries, approved policy lookup, audit history, and a queued job's single delivery before considering promotion. |

Readiness thresholds can be adjusted with `CARE_WORKER_STALE_AFTER` and `CARE_WORKER_SLOW_AFTER`. `CARE_WORKER_TRANSACTION_TIMEOUT_SECONDS` controls each worker transaction and `CARE_DB_CONNECTION_TIMEOUT_MS` bounds connection acquisition. Keep the readiness client timeout and container stop budget larger than the relevant application deadlines.
