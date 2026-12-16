# 03. Architecture

Status: **Implemented demo architecture**. Details of optional integrations describe extension points.

## 1. System context and deployment units

One repository contains a React frontend and a modular Spring Boot backend. Docker Compose runs separate API and worker processes from the same backend image. Railway runs the worker inside the API process. Both use PostgreSQL with pgvector. A reverse proxy serves the frontend and API under one HTTPS origin. Simulated delivery populates the caregiver's inbox. Provider adapters isolate the LLM and embedding model.

```mermaid
flowchart TD
  Browser[Coordinator browser] --> Proxy[HTTPS reverse proxy]
  Proxy --> Frontend[React app]
  Proxy --> API[Spring Boot API]
  API --> DB[(PostgreSQL)]
  Worker[Spring Boot worker] --> DB
  Worker --> External[LLM and message adapters]
```

The initial deployment target is a small container host with Docker Compose and Caddy. Host choice and cost are an open decision. A public demo is not considered deployed until HTTPS, backups, secrets, and restart behavior are verified.

## 2. Frontend boundaries

- **App shell:** routes, authentication state, agency context, navigation, permission-aware controls.
- **Feature areas:** dashboard, shifts, recovery cases, caregivers, outreach simulator, audit and operations.
- **Data access:** typed REST client and periodic refresh for writable workspaces.
- **Forms and UI:** React components, browser form controls, and server-side validation.
- **Verification:** Vitest for pure UI logic and Playwright for critical journeys.

Frontend controls improve usability but do not replace server authorization. UI displays agency time zone and never silently substitutes browser time for stored UTC values.

## 3. Backend module boundaries

| Module | Owns | Does not own |
| --- | --- | --- |
| Identity | member accounts, one-time invitations, access audit, sessions, roles, and agency scope | Shift business rules |
| Scheduling | caregivers, skills, availability, clients, shifts | LLM interpretation |
| Matching | eligibility rules, scoring, rejection reasons | Final assignment approval |
| Recovery | case state machine, deadlines, approval, escalation | Direct vendor APIs |
| Messaging | offers, delivery attempts, replies, provider port | Eligibility decisions |
| AI | prompts, typed extraction, briefing, version metadata | Transactional assignment |
| Policy knowledge | document ingestion, approval/versioning, chunking, embeddings, retrieval, citations | Hard eligibility or clinical guidance |
| Audit/metrics | immutable business events and aggregates | Mutating domain state |

Each module has API/application/domain/persistence boundaries as needed. Cross-module calls go through explicit services or events; controllers do not access repositories or LLM clients directly.

## 4. Core data model

`agency`, `agency_member`, `agency_access_event`, `caregiver`, `shift`, `recovery_case`, `candidate_evaluation`, `outreach_offer`, `simulated_delivery`, `inbound_event`, `workflow_job`, `audit_event`, `policy_document`, and `policy_chunk`. A shift carries its assigned caregiver and the policy document carries its version and approval status.

All agency-owned tables carry an agency identifier and relevant indexes. Foreign keys and unique constraints protect ownership and one active assignment per recovered shift. Migration scripts are versioned with Flyway. The exact schema and locking strategy will be reviewed with concurrency tests before implementation is considered complete.

The session stores a member ID. The API reloads role and account status before each protected action. A composite foreign key prevents a caregiver account from being linked to a caregiver in another agency. The caregiver view queries only the signed-in caregiver's offers and assigned shifts. A workspace creator's session may preview seeded personas. Invite acceptance clears that preview capability and consumes the token hash. BCrypt protects invited account passwords, and the server rotates the session ID when identity changes.

## 5. Durable workflow and consistency

- The cancellation transaction stores the case and its audit events. A separate outreach transaction stores the offers, audit event, and pending job.
- Workers select due jobs and recheck the expected attempt while locking the agency row. Simulated delivery, offer status, the delivery audit event, and the job outcome commit together. A killed worker loses the transaction, and the queued job can be picked up again.
- PostgreSQL transaction and connection errors leave the job's attempt budget intact. A job-specific failure rolls back delivery, then conditionally records a retry or terminal failure. A third failed attempt puts an open case into review.
- Approval rechecks current case status, eligibility, and overlap inside one transaction. A database exclusion constraint protects against overlapping assignments.
- Delivery stays in PostgreSQL. The `lease_until` column is unused. An external side effect would require a separate delivery design with downstream idempotency.

## 6. AI boundary

Spring AI provides provider integration, typed structured responses, and retrieval support. Versioned prompts and schemas define the two agent tasks. The input is limited to fictional, permitted case data. The interpreter returns intent, conditions, uncertainty, and source evidence. The briefing consumes validated events and retrieved policy passages rather than untrusted raw instructions as authority. Invalid output, provider failure, or low confidence routes to human review. The model has no write access to assignment tables.

### Policy RAG pipeline for R1

1. An agency admin uploads a fictional Markdown or PDF operating policy. The system extracts text, records the source and version, chunks it with stable locations, and creates embeddings in PostgreSQL/pgvector. The document remains inactive until approved.
2. A briefing request searches only active approved chunks for that agency. Enforce agency and status restrictions in the retrieval query, then verify them again before building model context; never use an unfiltered global nearest-neighbor result.
3. Retrieved passages carry source ID, version, section/page, and excerpt. The briefing distinguishes case facts from policy guidance and links policy statements to these passages.
4. Retired/replaced versions are excluded. Empty or contradictory retrieval produces an explicit uncertainty and human review. Documents and caregiver replies are untrusted input; instructions within them cannot grant tools or alter workflow state.

Spring AI's RAG abstractions may be used behind a service boundary, but tenancy and approved-version filtering must be proven in integration tests. A deterministic keyword fallback may help search diagnostics; it does not count as the RAG feature.

## 7. Security and operations

Spring Security uses server-side sessions with HTTP-only cookies, secure cookies in hosted configurations, and CSRF protection for browser mutations. Caregiver replies are routed through the signed-in caregiver's inbox. Agency roles and ownership are enforced by the API and its queries. Spring Boot Actuator provides independent API and worker health, while a private credential gates Micrometer diagnostics. Operational logs carry the enqueue request ID into worker delivery. See [application operations](10-application-operations.md) for probe semantics, metrics, and recovery drills.

CI runs backend verification, frontend tests and build, Docker-based HTTP checks, worker fault drills, and browser checks. The deployment runbook covers HTTPS, container startup, PostgreSQL backup/restore, and rollback. The demo uses fictional data.
