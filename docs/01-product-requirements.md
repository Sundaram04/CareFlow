# 01. Product requirements

Status: **Draft for product and technical review**  
Owner: Product / engineering  
Target: First demonstrable release (R1)

## 1. Problem and outcome

When a caregiver cancels a scheduled home visit, agency staff must find eligible coverage quickly, contact candidates, track replies, avoid double assignment, and escalate when no one is available. Fragmented calls and spreadsheets make the status hard to see. CareFlow provides one case timeline and a controlled recovery workflow.

The outcome is a usable demo where a fictional agency coordinator can take a cancellation to a safe, auditable assignment or an explicit escalation. The project is an independently designed portfolio application, not an integration with or replica of MapleCare's proprietary product.

## 2. Users and permissions

| Role | Needs | Allowed actions |
| --- | --- | --- |
| Coordinator | See open shifts, eligible candidates, replies, deadlines | Create/cancel shifts, start recovery, approve or reject a proposed assignment, escalate |
| Agency admin | Configure access and operating policy | Invite members, assign or revoke invited accounts, review access events, and manage policies |
| Caregiver | Manage their own offers and visits | See their own assignments and delivered offers, and reply only to addressed offers |
| Demo viewer | Inspect or try the product | Open the shared sample or start a private fictional workspace |

All records and authorization checks must be scoped to one agency. A user from agency A must never read or change agency B's data, including by guessing IDs.

Each demo workspace starts with a provisioned admin, coordinator and caregiver personas. Only the workspace creator can preview those seeded personas. Admin invitations are short lived and single use. An invited member signs in with workspace ID, username and password. Role changes and revocations take effect on the member's next request.

## 3. R1 functional requirements

| ID | Requirement | Acceptance evidence |
| --- | --- | --- |
| F-01 | Manage fictional caregivers, skills, availability, clients, and scheduled shifts | Coordinator can create and inspect records through the UI and API |
| F-02 | Cancel a shift and open exactly one active recovery case | Repeated cancellation requests do not create duplicate cases |
| F-03 | Filter candidates by active status, required skills, availability, and shift overlap | Ineligible candidates never appear as assignable; reasons are visible |
| F-04 | Rank eligible candidates with an explainable deterministic score | Ranking order and score factors are reproducible in tests |
| F-05 | Queue simulated outreach and record delivery, accept, decline, and no-response states | Every attempted message and reply is visible on the case timeline |
| F-06 | Interpret free-text replies and draft a coordinator briefing using an LLM | Schema-validated output cites its input; uncertainty triggers review, not an automatic assignment |
| F-07 | Let an authorized coordinator approve one eligible, confirmed caregiver | Transaction prevents concurrent approvals, stale acceptance, or overlapping assignment |
| F-08 | Escalate a case when its deadline passes or no candidate remains | Escalation is durable and visible after a worker restart |
| F-09 | Preserve an append-only audit trail of material transitions and actor | Timeline includes actor, event, timestamp, and correlation ID |
| F-10 | Expose status and outcome metrics | Dashboard shows counts and durations calculated from stored cases |
| F-11 | Let an agency admin ingest, review, activate, and retire fictional operating-policy documents | Only active, approved documents for the current agency are retrievable; version and status are visible |
| F-12 | Retrieve relevant policy passages for the coordinator briefing and show citations | Each policy-based statement links to a specific document version and passage; missing support is flagged rather than invented |

## 4. Business rules

- A cancelled shift cannot have more than one approved replacement assignment.
- Hard eligibility rules are enforced by code and database constraints, never delegated to the LLM.
- A caregiver's acceptance is an offer response, not an assignment. Only coordinator approval commits the assignment.
- Availability and overlap are checked again inside the approval transaction because they may change after ranking.
- Every external event carries an idempotency key. Duplicate delivery returns the prior outcome without repeating effects.
- An ambiguous reply, low-confidence interpretation, timeout, or malformed model output requires human review.
- Retrieved policy text is advisory context. It cannot override hard eligibility, authorization, or approval rules. An absent or conflicting policy yields an explicit `no reliable policy found` or review state.
- All timestamps are stored in UTC. The UI renders the agency's configured time zone and labels it.
- A deadline is explicit for each recovery case and can be changed only by an authorized coordinator, with an audit event.

## 5. Nonfunctional requirements

- **Reliability:** accepted work survives an API or worker restart; retries are bounded and visible.
- **Security:** role checks, agency isolation, input validation, secure session handling, and no secrets in the repository or logs.
- **Privacy:** fictional data in the demo; minimal fields in LLM prompts and logs; no real patient or caregiver information.
- **Usability:** keyboard-accessible approval flow, clear status and error messages, responsive desktop and mobile layouts.
- **Operability:** health checks, structured logs, correlation IDs, backup/restore instructions, and a failed-job view.
- **Reproducibility:** one documented local startup path, seed scenario, CI, and a fixed evaluation dataset.
- **Retrieval isolation:** search is restricted by agency and approved document version before source passages reach the model; a cross-agency retrieval is release-blocking.

## 6. Out of scope for R1

Real SMS/phone calls, payroll, live EHR sync, electronic visit verification, automated clinical advice, real patient data, caregiver hiring, clinical-document RAG, open-web search, and production health-care compliance claims. R1 RAG is limited to fictional agency operating policies. An integration port can be designed without claiming the integration exists.

## 7. Success measures and release acceptance

Measure on a fixed, published fictional scenario set: recovery outcome, time from cancellation to approval/escalation, duplicate-event rate, unsafe assignment count, AI extraction accuracy, policy retrieval recall, citation correctness, unsupported summary statements, and worker recovery after restart. No target number or resume metric will be invented ahead of a measured run.

R1 is accepted when a reviewer can run the seeded scenario, see a cancellation reach approval or escalation, inspect the full timeline, rerun the reliability tests, and reproduce the reported evaluation. Any unsafe assignment or cross-agency access is release-blocking.
