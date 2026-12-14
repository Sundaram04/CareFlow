# CareFlow

CareFlow is a fictional home-care shift recovery demo. A coordinator cancels a visit, reviews eligibility, sends simulated offers and approves a confirmed replacement. PostgreSQL records the case history and queued work. The coordinator briefing includes passages from approved agency policies.

## Planning documents

1. [Product requirements](docs/01-product-requirements.md): problem, users, scope, business rules, and acceptance criteria.
2. [User and system flows](docs/02-flows.md): normal path, exceptions, states, and handoffs.
3. [Architecture](docs/03-architecture.md): components, data, integrations, security, and deployment.
4. [Delivery plan](docs/04-delivery-plan.md): SDLC stages, workstreams, milestones, reviews, and release gates.
5. [Evaluation and quality](docs/05-evaluation-and-quality.md): test strategy, AI evaluation, reliability scenarios, and evidence.
6. [Decisions and open questions](docs/06-decisions.md): agreed design choices, assumptions, and matters requiring resolution.
7. [Four-engineer delivery model](docs/07-team-workstreams.md): hypothetical roles, ownership, and review handoffs.
8. [Deployment runbook](docs/08-deployment-runbook.md): local run, public release prerequisites, and rollback.
9. [Railway deployment](docs/09-railway.md): read-only public demo, private networking, and HTTPS verification.

## Product goal

A coordinator can recover a cancelled shift without losing track of eligibility, replies, deadlines, or the final decision. The system proposes and records; an authorized coordinator approves assignment.

## Release boundary

The first release uses fictional US home-care data and a simulated messaging provider. It does not make clinical decisions, contact real people, connect to a real EHR, or claim compliance certification. These limits remain visible in the demo and documentation.

## Run the demo

Copy `.env.example` to `.env`, set a unique `POSTGRES_PASSWORD`, then run `docker compose up -d --build --wait`. Open [CareFlow on localhost](http://localhost:18088), select **Start private demo**, open **Schedule** and simulate a cancellation for Eleanor Price. Start demo outreach, wait for delivery, reply with `Yes, I can cover this shift.`, inspect the cited policy and approve the caregiver. Rosa Martinez exercises escalation without an eligible replacement.

Run `mvn -f backend/pom.xml verify`, then run `npm ci`, `npm run build` and `npm test` from `frontend`. With Compose running, execute `node --test evaluation/recovery.test.mjs` from the root. From `frontend`, run `npx playwright install chromium` and `npx playwright test` for the browser journey.
