# 02. User and system flows

Status: **Draft**. These flows define behavior to review before API or UI implementation.

## 1. Primary user journey

1. A coordinator signs in and selects an agency-scoped shift.
2. The scheduled caregiver cancels. The UI displays an open recovery case and its deadline.
3. CareFlow evaluates active caregivers. It records rejection reasons and ranks eligible candidates.
4. The coordinator starts simulated outreach (or the agency's configured demo policy starts it). A durable job records each attempt.
5. Caregivers open their own inbox and accept or decline a delivered offer. Unanswered offers remain visible to the coordinator. The interpreter classifies free text, and ambiguous replies go to review.
6. The briefing agent retrieves approved, agency-specific operating-policy passages. The coordinator sees confirmed candidates, ranking reasons, a cited policy briefing, and outstanding uncertainties.
7. The coordinator approves one candidate. The backend rechecks authorization, eligibility, availability, and current case state within a transaction.
8. CareFlow commits one assignment and closes the case. The timeline shows all events and any notifications that followed.

### Invited account lifecycle

The agency admin assigns a role and, for a caregiver account, links the member to one caregiver record. CareFlow returns a one-time invitation link for the admin to share. The recipient sets a password in a separate browser session and returns using the workspace ID and username. Admin role changes and revocations are recorded in the access log and apply on the member's next request.

## 2. State model

| State | Entry condition | Allowed next states |
| --- | --- | --- |
| `OPEN` | Cancellation accepted | `MATCHING`, `ESCALATED` |
| `MATCHING` | Eligibility job started | `OUTREACH`, `NEEDS_REVIEW`, `ESCALATED` |
| `OUTREACH` | At least one eligible offer queued | `AWAITING_APPROVAL`, `NEEDS_REVIEW`, `ESCALATED` |
| `AWAITING_APPROVAL` | One or more valid confirmations | `ASSIGNED`, `OUTREACH`, `ESCALATED` |
| `NEEDS_REVIEW` | Uncertain reply, integration error, or exceptional rule | `OUTREACH`, `AWAITING_APPROVAL`, `ESCALATED` |
| `ASSIGNED` | Coordinator approval committed | Terminal for this recovery case |
| `ESCALATED` | Deadline passed or no eligible path remains | `AWAITING_APPROVAL` after explicit coordinator intervention, or terminal closure with reason |

Every transition is validated server-side and recorded. The UI never infers a state transition from a successful-looking AI response or message send.

## 3. Exception paths

| Situation | Required behavior |
| --- | --- |
| Two caregivers accept | Record both replies; do not assign either automatically; coordinator approves one |
| Two coordinators approve concurrently | One transaction succeeds; the other receives a conflict and refreshed case state |
| Duplicate cancellation or reply webhook | Return existing result; no duplicate case, offer, or assignment |
| Caregiver becomes unavailable after accepting | Approval fails safely and prompts a new match/review |
| No eligible caregivers | Escalate with rejection reasons |
| Messaging adapter fails | Retry with backoff; after limit, mark failed and alert coordinator |
| LLM times out or returns invalid structure | Preserve original text, mark `NEEDS_REVIEW`, never infer an acceptance |
| Worker restarts while waiting | Recover pending work from PostgreSQL without repeated side effects |
| Deadline passes while worker is offline | On resume, escalate based on persisted deadline and current case state |
| Agency access mismatch | Deny access and avoid disclosing another agency's case details |
| No relevant active policy | State that no reliable policy was found; do not invent an agency rule |
| Conflicting policy versions or prompt injection in a document | Exclude retired versions, flag conflicting active passages for review, and treat document text as untrusted data |

## 4. AI handoff

The **Outreach Agent** drafts a constrained message and interprets a reply into `ACCEPT`, `DECLINE`, or `UNCERTAIN` with extracted conditions and evidence. The **Coordinator Briefing Agent** retrieves approved policy passages, summarizes verified case events, cites relevant document versions/passages, and flags unresolved points. A deterministic workflow controller validates their outputs and decides whether to queue outreach, request human review, or show an approval option. Neither agent can directly assign a caregiver, and retrieved policy cannot change eligibility rules.

The two agents have distinct input, output, and evaluation criteria. If the second agent adds no measurable value, the implementation will keep the long-running workflow and describe it accurately rather than claiming multi-agent behavior for marketing.
