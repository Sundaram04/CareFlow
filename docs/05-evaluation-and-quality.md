# 05. Evaluation and quality strategy

Status: **Test plan, not test results**. No metrics have been measured yet.

## 1. Test layers

| Layer | Tooling | Critical examples |
| --- | --- | --- |
| Domain unit | JUnit | Eligibility filters, ranking ties, time zones, state transitions |
| Database integration | Spring Boot test + Testcontainers/PostgreSQL | Unique constraints, transactions, isolation, outbox, job leases |
| API contract | MockMvc/OpenAPI checks | Roles, validation, error shape, idempotent webhooks |
| Frontend unit | Vitest | Form validation, status presentation, accessible interactions |
| Browser journey | Playwright | Cancellation to approval, no-candidate escalation, refresh/resume |
| AI evaluation | Fixed fictional cases + deterministic scoring script | Intent, conditions, evidence, unsupported statements, fallback |
| Retrieval evaluation | Fixed agency policy corpus + labeled queries | Relevant passage recall, correct version, citation support, no cross-agency results |
| Operational drill | Container restart and backup/restore procedure | Worker recovery, retry, overdue deadline, data recovery |

## 2. LLM evaluation dataset

Versioned fictional fixtures will include clear accept/decline, conditional accept, ambiguous answer, multilingual or informal response, irrelevant text, prompt injection, delayed reply, conflicting details, and missing information. Each case records expected intent, extracted conditions, evidence span, and whether human review is required. Briefing cases record the verified facts and statements that must not appear.

Report exact numerator/denominator for intent accuracy, false acceptance rate, condition extraction, unsupported briefing statements, review routing, and latency/cost. Report results per prompt/model version. The most important guardrail is **zero automatic assignment from an AI output**; a false acceptance must route to review rather than cause a schedule change.

The RAG set includes answerable and unanswerable questions, obsolete policy versions, conflicting passages, similar policies from two agencies, and malicious instructions inside a document. Record retrieval recall at a specified top-k, citation validity, supported-claim rate, abstention on missing evidence, and agency leakage. Test ingestion, approval, replacement, and retirement separately. A citation is valid only when the linked approved passage supports the particular statement, not merely when a document ID exists.

## 3. Reliability and security scenarios

- Duplicate cancellation and inbound webhook delivery.
- Two simultaneous caregiver acceptances and two concurrent coordinator approvals.
- A caregiver's availability changing between match and approval.
- Worker crash after database commit and before simulated send; restart and reclaim.
- Provider timeout, malformed response, retry exhaustion, and deadline passing while offline.
- Cross-agency ID probing and role bypass attempts.
- Cross-agency vector retrieval, retired-policy retrieval, and prompt injection in retrieved text.
- Browser refresh during outreach and stale approval screen.

For each scenario, define expected state, audit entry, API response, and whether a job is retried or escalated. A passing test must assert effects in the database, not only an HTTP status.

## 4. Quality gates

Release blockers: unsafe or duplicate assignment, unauthorized cross-agency access or retrieval, fabricated policy citations presented as fact, lost accepted work, an unreviewed AI-triggered state change, failing critical journey, or inability to reproduce the demo. Noncritical cosmetic issues can be documented and scheduled after release. No numeric coverage target substitutes for the critical behavior tests.

## 5. Evidence discipline

Keep CI results, fixture versions, evaluation outputs, demo screenshots, and operational drill notes with the release. Distinguish simulated load from real usage. Do not claim real customers, healthcare compliance, or model accuracy without traceable evidence.
