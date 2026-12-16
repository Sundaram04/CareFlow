# Railway deployment

## Interactive release

Use the existing `web`, `api`, and `postgres` services. Railway terminates HTTPS at the existing `web` domain. Connect the `web` service to the repository root, and set its `RAILWAY_DOCKERFILE_PATH` to `/frontend/Dockerfile`. Connect the `api` service to the `backend` root directory so it finds `backend/Dockerfile`. Keep the existing private upstream, database reference variables and `PORT=8080`.

Update the `web` service variable:

```dotenv
CARE_CADDY_CONFIG=/etc/caddy/Caddyfile.railway-interactive
```

Update the `api` service variables:

```dotenv
CAREFLOW_DEMO_ENABLED=true
CARE_WORKER_ENABLED=true
CARE_WORKER_POLL_MS=2000
CARE_COOKIE_SECURE=true
CARE_DEMO_MAX_ACTIVE=20
CARE_CHAT_MODEL=none
CARE_EMBEDDING_MODEL=none
```

Keep one API replica because sessions are stored in its memory. The browser session expires after 45 minutes of inactivity or can be lost when the API redeploys. Invited members can sign in again until the fictional workspace expires after four hours. The worker then deletes its data. The cap limits simultaneous workspaces. The shared sample stays read-only. Write operations require a session, CSRF protection, and the appropriate agency role. Background polling can keep the service awake and consume free usage credits.

The public `/healthz` route verifies API readiness and PostgreSQL. The scheduler has an independent private status at `/actuator/health/worker` on the API service. The public Caddy route does not forward it. The optional metrics credential belongs in Railway service variables and should only be used by a client on the private network. See the [application operations runbook](10-application-operations.md).

Test the public workflow using **Start private demo**. Cancel and queue outreach as Coordinator, respond through the Caregiver inbox, then approve as Coordinator. As Agency Admin, issue an invitation, redeem it in a separate browser session, and revoke the invited account. Also confirm an independent workspace cannot see the first session's case. Verify `/healthz` and check that private metrics are unavailable. To revert, remove `CARE_CADDY_CONFIG` from `web` and set `CAREFLOW_DEMO_ENABLED` and `CARE_WORKER_ENABLED` to `false` in `api`, then redeploy. Existing migrations can remain in place.

## Read-only release

The Railway release uses three services. Only `web` gets a Railway-generated HTTPS domain. `api` and `postgres` communicate by private DNS. The production API variables disable writable demo sessions, the workflow worker, and external AI providers. On first start, the API creates a completed recovery and an escalation from fictional seed data. The public proxy serves the application, its health endpoint, and the read-only sample endpoint.

## Rehearse locally

Run from the project root. The preview project has its own database volume and uses port 18089.

```sh
docker compose -p careflow-railway-preview -f compose.yaml -f compose.railway.yaml up -d --build --wait
node --test evaluation/public-demo.test.mjs
```

Open [the read-only preview](http://localhost:18089). Confirm the Eleanor Price case opens with a confirmed reply, the approved policy citation and the approval audit event visible. The normal writable demo can continue to run on port 18088 using the default Compose file.

## Deploy in a Free workspace

In Railway, confirm the workspace is on a no-charge plan or has verified trial credits before creating or deploying services. Pause if proceeding requires a paid plan, billing activation or paid usage. The Free plan allows three services and one volume. It may sleep when idle, and credit exhaustion can take the demo offline. [Railway Free plan](https://docs.railway.com/pricing/free-plan)

1. Sign in to Railway and create a `CareFlow` project in the verified Free workspace, or select the existing CareFlow project there.
2. Create a Docker image service named `postgres` with `pgvector/pgvector:pg17`. Mount a volume at `/var/lib/postgresql/data`. Set `POSTGRES_DB=careflow` and `POSTGRES_USER=careflow`, and generate a fresh random `POSTGRES_PASSWORD` as a Railway service variable. Leave Public Networking empty, including TCP proxies.
3. Create an empty service named `api`. Leave Public Networking empty. Set the variables below, then upload `backend` as the archive root so Railway can detect its Dockerfile at the root.
4. Create an empty service named `web` and set its private upstream and port. Upload the project root. The web service selects its Dockerfile using `RAILWAY_DOCKERFILE_PATH`. The image starts with the read-only Caddy configuration by default.
5. After both deployments are healthy, generate a Railway domain only for `web` and target port 8080. Railway terminates TLS. Check both `api` and `postgres` have no public domains or TCP proxies. [Railway domains](https://docs.railway.com/networking/domains/working-with-domains) � [Railway private networking](https://docs.railway.com/networking/private-networking)

### API service variables

```dotenv
PORT=8080
CAREFLOW_DEMO_ENABLED=false
CARE_WORKER_ENABLED=false
CARE_COOKIE_SECURE=true
CARE_CHAT_MODEL=none
CARE_EMBEDDING_MODEL=none
SPRING_DATASOURCE_URL=jdbc:postgresql://${{postgres.RAILWAY_PRIVATE_DOMAIN}}:5432/${{postgres.POSTGRES_DB}}
SPRING_DATASOURCE_USERNAME=${{postgres.POSTGRES_USER}}
SPRING_DATASOURCE_PASSWORD=${{postgres.POSTGRES_PASSWORD}}
JAVA_TOOL_OPTIONS=-Xms48m -Xmx220m -XX:+UseSerialGC -XX:ActiveProcessorCount=1
SPRING_DATASOURCE_HIKARI_MINIMUMIDLE=0
SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=4
SPRING_DATASOURCE_HIKARI_IDLETIMEOUT=60000
```

### Web service variables

```dotenv
PORT=8080
RAILWAY_DOCKERFILE_PATH=/frontend/Dockerfile
CARE_API_UPSTREAM=${{api.RAILWAY_PRIVATE_DOMAIN}}:8080
```

With the CLI linked to this project, run these commands from the project root. The local `.env` is excluded from uploads by `.gitignore`. Retain the default ignore behavior.

```sh
railway up backend --path-as-root --service api
railway up --service web
railway domain --service web --port 8080
railway domain list --service api
railway tcp-proxy list --service api
railway domain list --service postgres
railway tcp-proxy list --service postgres
```

The last four commands should show no public endpoints. [Railway CLI uploads](https://docs.railway.com/cli/up) � [Railway TCP proxies](https://docs.railway.com/cli/tcp-proxy)

## Verify the generated HTTPS URL

Set `CAREFLOW_PUBLIC_URL` to the exact generated `https://.up.railway.app` origin and run the public smoke suite. It validates reachability, readiness, a completed fictional case, cited policy, blocked writes and hidden private endpoints. Open the same URL in a browser and click through the sample before sharing it externally.

```sh
node --test evaluation/public-demo.test.mjs
cd frontend
npx playwright test --grep 'public Railway preview'
```
