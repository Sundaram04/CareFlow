# CareFlow

CareFlow helps a fictional home-care agency cover cancelled visits. It matches eligible caregivers, queues simulated outreach, collects replies in caregiver inboxes, and records the coordinator's assignment or escalation. PostgreSQL persists schedules, job state, and audit history. The case briefing cites approved agency policies retrieved through pgvector.

[Open the live Railway demo](https://web-production-c410fc3a.up.railway.app/)

## Roles and permissions

| Role | Who grants access | Permissions |
| --- | --- | --- |
| Agency Admin | CareFlow provisions the first admin for each demo workspace | Invite users, update or revoke invited members' access, review access activity, and manage agency policies |
| Coordinator | Agency Admin | Manage caregivers and shifts, run recovery and outreach, review replies and policy citations, and approve or escalate assignments |
| Caregiver | Agency Admin, linked to a caregiver record | See their own assignments and delivered offers, and respond to offers addressed to them |
| Sample viewer | Open the demo URL | Inspect the shared fictional sample and start a private workspace |

The demo creator can preview the seeded roles in the workspace they started. Invited members sign in with their own credentials and have no preview switcher. Server checks enforce current role, agency, and caregiver ownership. A caregiver's acceptance leaves the case pending until the coordinator approves the assignment.

## Planning documents

1. [Product requirements](docs/01-product-requirements.md): problem, users, scope, business rules, and acceptance criteria.
2. [User and system flows](docs/02-flows.md): normal path, exceptions, states, and handoffs.
3. [Architecture](docs/03-architecture.md): components, data, integrations, security, and deployment.
4. [Delivery plan](docs/04-delivery-plan.md): SDLC stages, workstreams, milestones, reviews, and release gates.
5. [Evaluation and quality](docs/05-evaluation-and-quality.md): test strategy, AI evaluation, reliability scenarios, and evidence.
6. [Decisions and open questions](docs/06-decisions.md): agreed design choices, assumptions, and matters requiring resolution.
7. [Four-engineer delivery model](docs/07-team-workstreams.md): hypothetical roles, ownership, and review handoffs.
8. [Deployment runbook](docs/08-deployment-runbook.md): local run, public release prerequisites, and rollback.
9. [Railway deployment](docs/09-railway.md): interactive public demo, private networking, and HTTPS verification.
10. [Application operations](docs/10-application-operations.md): independent worker and API health, queue metrics, correlated logs, and reproducible recovery drills.

## Product goal

A coordinator can recover a cancelled shift without losing track of eligibility, replies, deadlines, or the final decision. The system proposes and records; an authorized coordinator approves assignment.

## Release boundary

The first release uses fictional US home-care data and a simulated messaging provider. It does not make clinical decisions, contact real people, connect to a real EHR, or claim compliance certification. These limits remain visible in the demo and documentation.

## Run the demo

Open the live demo or start Compose locally. Copy `.env.example` to `.env`, set a unique `POSTGRES_PASSWORD`, run `docker compose up -d --build --wait`, and open [localhost port 18088](http://localhost:18088).

1. Select **Start private demo**. As Coordinator, open **Schedule**, simulate a cancellation for Eleanor Price, and start outreach.
2. In **Preview demo role**, choose **Caregiver · Jordan Lee**. Open **My offers** and reply `Yes, I can cover this shift.` Switch to Sam Rivera if you want to decline the other offer.
3. Return to **Coordinator · Demo Coordinator**. Inspect the replies and policy citation, approve Jordan, and check the updated schedule. Rosa Martinez's visit exercises the no-eligible-caregiver escalation.
4. Switch to **Agency Admin · Demo Agency Admin** and open **Agency access**. Create an invitation for a fictional user. Open the invitation link in a separate browser session, set a password, and sign in. From the admin session, change or revoke that member's access and review the access activity log.

Invitation links expire after 30 minutes and can only be used once. Demo accounts use BCrypt and server sessions with CSRF protection. Sessions expire after 45 minutes of inactivity and fictional workspaces expire after four hours. The hosted demo uses simulated outreach and deterministic reply interpretation. Live AI is optional.

Run `mvn -f backend/pom.xml verify`, then run `npm ci`, `npm run build`, and `npm test` from `frontend`. With Compose running, execute `node --test evaluation/recovery.test.mjs` from the root for workflow, agency isolation, and access lifecycle checks. In `frontend`, run `npx playwright install chromium` and `npx playwright test` for browser verification. See the [evaluation README](evaluation/README.md) for the test matrix.
