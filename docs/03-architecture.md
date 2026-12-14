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
- **Data access:** typed REST client and TanStack Query; server state is not duplicated into a global store.
- **Forms and UI:** React Hook Form, Zod, reusable accessible components, responsive layout.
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

- API transactions persist the cancellation, case, audit event, and work item together.
- Workers claim due jobs with database locking, a lease, and bounded retries. A crashed worker's lease can expire and be reclaimed.
- External calls use stable idempotency keys. An outbox record ties a committed state change to outbound work so a process crash does not lose it.
- Approval rechecks case version, eligibility, and overlap inside one transaction. A database constraint is the final guard against duplicate assignment.
- Provider adapters return explicit success, retryable failure, or terminal failure; the audit trail records outcomes without logging sensitive message content unnecessarily.

## 6. AI boundary

Spring AI provides provider integration, typed structured responses, and retrieval support. Versioned prompts and schemas define the two agent tasks. The input is limited to fictional, permitted case data. The interpreter returns intent, conditions, uncertainty, and source evidence. The briefing consumes validated events and retrieved policy passages rather than untrusted raw instructions as authority. Invalid output, provider failure, or low confidence routes to human review. The model has no write access to assignment tables.

### Policy RAG pipeline for R1

1. An agency admin uploads a fictional Markdown or PDF operating policy. The system extracts text, records the source and version, chunks it with stable locations, and creates embeddings in PostgreSQL/pgvector. The document remains inactive until approved.
2. A briefing request searches only active approved chunks for that agency. Enforce agency and status restrictions in the retrieval query, then verify them again before building model context; never use an unfiltered global nearest-neighbor result.
3. Retrieved passages carry source ID, version, section/page, and excerpt. The briefing distinguishes case facts from policy guidance and links policy statements to these passages.
4. Retired/replaced versions are excluded. Empty or contradictory retrieval produces an explicit uncertainty and human review. Documents and caregiver replies are untrusted input; instructions within them cannot grant tools or alter workflow state.

Spring AI's RAG abstractions may be used behind a service boundary, but tenancy and approved-version filtering must be proven in integration tests. A deterministic keyword fallback may help search diagnostics; it does not count as the RAG feature.

## 7. Security and operations

Spring Security uses server-side sessions with secure HTTP-only cookies, CSRF protection for browser mutations, agency-scoped authorization on every read/write, and short-lived simulator tokens for caregiver responses. Secrets are environment supplied. Logs use correlation IDs and avoid real personal data. Spring Boot Actuator/Micrometer expose health and workflow metrics without public access to sensitive endpoints.

CI runs formatting, build, unit, integration, and browser checks. Deployment uses pinned container images, HTTPS, automated restart, PostgreSQL backup/restore instructions, and a documented rollback. The initial demo uses fictional data only and makes no HIPAA certification claim.
