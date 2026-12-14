# 07. Four-engineer delivery model

These are **planning personas** for dividing a company-style project. They do not assert that four people contributed to the repository. Git history, acknowledgements, and resume claims must reflect actual contributors.

| Persona | Experience | Role | Owns | Review responsibilities |
| --- | ---: | --- | --- | --- |
| Engineer 1 | 3 years | AI and evaluation engineer | Reply interpreter, policy RAG ingestion/retrieval, briefing agent, prompt/schema versions, fixed eval set | Grounding, citation accuracy, model failure paths, agency isolation |
| Engineer 2 | 4 years | Backend and data engineer | Scheduling, matching, recovery state machine, APIs, PostgreSQL schema/migrations, approval transaction, worker | Domain correctness, concurrency, idempotency, durable work |
| Engineer 3 | 2 years | Product frontend engineer | React screens, typed API client, coordinator journey, simulator UI, accessible components and browser tests | Usability, role-aware states, errors, responsive behavior |
| Engineer 4 | 5 years | Platform engineer and technical lead | Containers, CI, deployment, secrets/backup/runbook, observability, release packet | Integration, security gate, operability, release readiness |

## Shared working agreement

Each issue has a primary owner and a reviewer from another workstream. Contract changes are discussed before implementation. API and frontend agree on error shape and state names; backend and AI agree on validated interfaces; platform validates the runnable vertical slice. Reviews inspect behavior and failure recovery, not only formatting.

The technical lead coordinates milestones and integration, but product decisions remain visible in the requirements and decision record. The user may revise scope at each stage gate. No workstream claims another person's contribution or creates fabricated commit authors.

## Suggested order of handoffs

1. Product/frontend and backend agree on the cancellation-to-approval story and API contract.
2. Backend delivers seed data and a vertical slice; frontend builds against the contract.
3. Platform integrates container builds and local startup; CI exercises the slice.
4. AI adds bounded assistance and agency policy RAG behind the validated backend interface.
5. All workstreams run a release review using the fixed evaluation and operational drills.
