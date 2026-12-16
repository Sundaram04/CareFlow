# CareFlow verification and evaluation

The fixtures in this directory are fictional. No patient or caregiver records are real.

## Running application checks

Start the local Compose stack. Set `CAREFLOW_URL` to target a separate interactive test deployment. API and browser tests create disposable workspaces.

| Check | What it verifies |
| --- | --- |
| `node --test evaluation/recovery.test.mjs` | Cancellation, durable delivery, caregiver ownership, coordinator approval, concurrency, stale eligibility, agency isolation, policy retrieval, single-use invitations, role changes and revocation |
| `node --test evaluation/interactive-http.test.mjs` | Interactive proxy, health, CSRF protection, and blocked private metrics. Defaults to the Railway preview on port 18089. |
| `node --test evaluation/public-demo.test.mjs` | Optional read-only release, cited sample and blocked writes. Use its own preview or set `CAREFLOW_PUBLIC_URL`. |
| `node evaluation/worker-restart.mjs` | Recovery of queued work and overdue cases across a worker restart. Use an isolated local stack. |
| `node evaluation/worker-reliability.mjs` | PostgreSQL lock timeout, hard kill during delivery, outage recovery, protected metrics, retry exhaustion and two-worker consistency. Requires a fresh `careflow-drill-*` Compose project. See the [incident instructions](../docs/10-application-operations.md#incident-verification). |
| `npx playwright test` inside `frontend` | Role handoffs, schedule update, and admin invitation and revocation across separate browser sessions. |

## AI fixtures

`reply-cases.json` is the versioned acceptance set for interpreting caregiver replies. Each case has an expected intent, expected review flag, and conditions. The evaluation runner must report exact numerator and denominator for intent accuracy and false acceptance, including provider/model and prompt versions. It must not silently drop errors.

`policy-cases.json` is the retrieval set. Each answerable query names the expected agency, active document version, and passage. An unanswerable or cross-agency query must abstain. Report recall at a fixed top-k, citation validity, unsupported claims, and agency leakage.

These are initial fixtures, not measured results. Add adversarial and realistic cases before release. Never claim accuracy from this file alone.
