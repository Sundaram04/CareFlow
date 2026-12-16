# 08. Local run and deployment runbook

## Local Compose verification

1. Copy `.env.example` to `.env` and replace `POSTGRES_PASSWORD` with a unique secret.
2. Run `docker compose up -d --build --wait`. The database, API and worker stay on the Compose network. Caddy publishes the browser and API on [localhost port 18088](http://localhost:18088).
3. Run `docker compose ps` and check [API readiness](http://localhost:18088/healthz). Inspect the worker independently with `docker compose exec -T worker curl -fsS http://localhost:8080/actuator/health/worker`.
4. Follow the Eleanor Price walkthrough in the README. Run `node --test evaluation/recovery.test.mjs` for the API assertions and `npx playwright test` from `frontend` for the browser assertions.
5. Run `node evaluation/worker-restart.mjs` on a local test stack to check queued outreach and overdue escalation while the worker is offline.
6. Stop with `docker compose down`. The `pgdata` volume persists across ordinary shutdowns.

Use the [application operations runbook](10-application-operations.md) to reproduce a hard kill during delivery, a PostgreSQL outage, and retry exhaustion in a disposable Compose project.

## Public demo

Use a container host with inbound HTTPS, a DNS name pointing to the host and a managed backup destination. Keep the deployment secrets outside version control. Set `CARE_DOMAIN` to the DNS name. The public override serves a read-only sample and sets secure session cookies.

```sh
docker compose -p careflow-public -f compose.yaml -f compose.public.yaml config -q
docker compose -p careflow-public -f compose.yaml -f compose.public.yaml up -d --build --wait
```

Verify the configured HTTPS URL, `/healthz`, viewer access and a forbidden response from protected writes. Exercise the writable walkthrough in a separate local or restricted staging stack. Review container versions and scan the release images. Establish the host budget, backup rotation and off-host backup destination before publishing the URL.

## Backup and rollback

Use a host with enough disk capacity for a temporary dump and a restore rehearsal. Export before every database migration. Store an encrypted copy in the approved backup destination.

```sh
docker compose exec -T db sh -c 'pg_dump -Fc -U "$POSTGRES_USER" "$POSTGRES_DB"' > careflow.dump
docker compose exec -T db sh -c 'createdb -U "$POSTGRES_USER" careflow_restore'
docker compose exec -T db sh -c 'pg_restore --exit-on-error -U "$POSTGRES_USER" -d careflow_restore' < careflow.dump
```

Run these commands in a POSIX shell on the host to preserve binary dump streams. Compare restored row counts and inspect critical constraints. For rollback, deploy the previous known-good image if schema-compatible. For incompatible migrations, use the validated backup and a separately reviewed restore procedure.

## AI modes

Compose defaults to deterministic simulated reply interpretation and token-vector retrieval with pgvector. Spring AI supports optional OpenAI chat and embeddings using `CARE_CHAT_MODEL=openai`, `CARE_EMBEDDING_MODEL=openai` and a configured `OPENAI_API_KEY`. Ingest a fresh policy version after changing the embedding model so the indexed passages use the new embedding profile. Verify provider behavior against the fictional evaluation set before reporting provider results.
