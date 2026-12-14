# 06. Decisions, assumptions, and open questions

Status: **Initial design record**. These entries distinguish current direction from decisions to make before the relevant milestone.

## Accepted direction from this discussion

| ID | Decision | Reason |
| --- | --- | --- |
| D-01 | One new CareFlow project alongside TripPulse and SB Event Booking | It supplies the missing long-running AI operations evidence |
| D-02 | Build a complete shift recovery flow before optional features | Reviewers can verify an end-to-end outcome |
| D-03 | React/TypeScript, Java/Spring Boot, PostgreSQL, Spring AI, Docker, GitHub Actions | Coherent stack with depth in software engineering and AI evaluation |
| D-04 | Deterministic eligibility and human final approval | Prevent model output from becoming an unsafe assignment |
| D-05 | Fictional data and simulated communications in the public demo | Reproducible demonstration without contacting real people |
| D-06 | Plan and review before coding | Follow a company-style SDLC with explicit gates |
| D-07 | Include narrowly scoped policy RAG in R1 | Demonstrate grounded, evaluated LLM behavior that helps the coordinator, while keeping hard rules in code |

## Proposed technical choices to validate in design review

| ID | Proposal | Validation required |
| --- | --- | --- |
| P-01 | Modular monolith with separate API and worker processes | Confirm deployment and test simplicity |
| P-02 | PostgreSQL jobs, leases, and outbox before adding a broker | Prove restart, retry, and duplicate behavior |
| P-03 | Secure same-origin session cookies for coordinator UI | Review CSRF, demo access, and hosting arrangement |
| P-04 | Outreach and briefing as separate bounded AI tasks | Eval must show distinct value; otherwise describe as one long-running workflow |
| P-05 | Docker Compose plus Caddy on a small host | Verify budget, host preference, backups, and HTTPS |
| P-06 | PostgreSQL with pgvector for approved, agency-filtered policy passages | Prove ingestion/versioning, tenant isolation, citations, and retrieval evaluation |

## Questions to resolve before dependent work

| When | Question | Default working assumption |
| --- | --- | --- |
| Before repository setup | GitHub owner/repo name and whether the local folder should become a new repository? | Keep this folder local until explicitly chosen |
| Before deployment design | AWS or another host, monthly budget, and public demo domain? | Container-friendly small host; no paid resources yet |
| Before LLM integration | Which provider and account/key may be used? | Adapter and deterministic test double first; no secret stored in Git |
| Before UI implementation | Preferred visual style/branding and whether public demo allows guest access? | Professional neutral UI with a read-only demo viewer |
| Before release | Is there an opportunity for real tester feedback? | Use only the fictional scripted evaluation until authorized |

The absence of an answer does not block independent planning. It blocks only the stage that depends on that choice. Changes to scope or architecture should get a short decision record with reason and consequences.
