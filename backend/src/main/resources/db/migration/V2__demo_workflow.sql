CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE shift ADD CONSTRAINT caregiver_schedule_overlap EXCLUDE USING gist
    (caregiver_id WITH =, tstzrange(start_at,end_at,'[)') WITH &&)
    WHERE (caregiver_id IS NOT NULL AND status IN ('SCHEDULED','ASSIGNED'));

ALTER TABLE audit_event ADD COLUMN actor varchar(80) NOT NULL DEFAULT 'CareFlow';
ALTER TABLE audit_event ADD COLUMN correlation_id uuid;
ALTER TABLE recovery_case ADD COLUMN closed_at timestamptz;
ALTER TABLE outreach_offer ADD COLUMN interpretation text;

CREATE TABLE candidate_evaluation (
    case_id uuid NOT NULL REFERENCES recovery_case(id),
    caregiver_id uuid NOT NULL REFERENCES caregiver(id),
    agency_id varchar(64) NOT NULL REFERENCES agency(id),
    eligible boolean NOT NULL,
    score int NOT NULL,
    reasons text NOT NULL,
    PRIMARY KEY(case_id, caregiver_id)
);
CREATE TABLE simulated_delivery (
    offer_id uuid PRIMARY KEY REFERENCES outreach_offer(id),
    delivered_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX policy_one_active_version ON policy_document(agency_id, lower(title))
    WHERE status = 'APPROVED';
