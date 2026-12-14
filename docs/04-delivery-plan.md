# 04. SDLC and delivery plan

Status: **Planning baseline; no implementation authorized by this document alone**

## 1. Working method

We will use short, reviewable increments. Each increment has an issue, acceptance criteria, design impact, tests, a review, and an observed demo. The four streams below define responsibilities and interfaces, not fictional contributors. Git history and resume claims must show actual authorship.

| Stream | Main deliverables | Review focus |
| --- | --- | --- |
| Product and frontend | User stories, flows, wireframes, accessible React views | Can a coordinator understand and complete the case? |
| Backend and data | API contract, domain rules, schema, worker, provider ports | Are assignments safe and work durable? |
| AI and evaluation | Prompt/schema versions, policy ingestion/retrieval, fictional fixtures, eval harness and report | Is retrieval isolated, cited, useful, and safely bounded? |
| Platform and quality | CI, containers, security checks, monitoring, runbook, demo deployment | Can others run, test, observe, and recover it? |

## 2. Stage gates

| Stage | Outputs | Exit gate |
| --- | --- | --- |
| 0. Discovery | Problem, users, journey, scope, assumptions | Product requirements and R1 boundary reviewed |
| 1. Solution design | Architecture, data model, API sketch, threat/failure scenarios, wireframes | Decisions and high-risk cases reviewed; no unresolved release blocker |
| 2. Foundation | Repository conventions, CI, local environment, migrations, auth skeleton | Fresh checkout builds and starts; tests run in CI |
| 3. Vertical slice | Cancel → match → coordinator approval with seed data | UI/API/database journey demonstrated; concurrency rules tested |
| 4. Workflow | Durable jobs, simulated outreach/replies, retry, deadlines, escalation | Restart/duplicate/failure tests pass |
| 5. AI, RAG, and evaluation | Two bounded AI tasks, policy ingestion and approval, pgvector retrieval, citations, fixtures, harness, analysis | No unsafe action or cross-agency retrieval; measured results published |
| 6. Hardening | Agency isolation, accessibility, observability, backup/restore | Critical tests pass and operational review is complete |
| 7. Release | HTTPS demo, documentation, runbook, metrics, evidence | Reviewer can reproduce the seeded journey and measured claims |

The order is deliberate: establish a working product path before expanding AI. RAG is included in R1 but follows the vertical slice so its value and security can be evaluated against a working case. Stages may be implemented in small pull requests, with a demo and review at each gate.

## 3. Definition of ready for an issue

An issue names the user outcome, agency/role involved, acceptance examples, failure cases, API or schema impact, test plan, and dependencies. An ambiguous issue returns to discovery rather than becoming speculative code.

## 4. Definition of done for an increment

- Behavior meets the issue acceptance criteria and has no hidden manual setup.
- Relevant unit, integration, and UI tests pass in CI; new business rules have negative tests.
- Security and agency isolation impact is checked; schema changes include migrations.
- Logs, metrics, and audit behavior are reviewed where workflow state changes.
- Docs and demo instructions match the implementation; claims are based on observed evidence.
- A reviewer can explain why the change belongs in its module and how failures recover.

## 5. Release review and evidence

The release packet will include a demo URL, commit/release identifier, architecture diagram, API documentation, seed scenario, test report, evaluation report, known limitations, and rollback/runbook. Resume bullets are written only from this packet and actual usage evidence. If there are no real users, the resume says deployed demo or tested fictional workload, not production agency adoption.
