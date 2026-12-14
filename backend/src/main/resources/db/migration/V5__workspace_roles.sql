ALTER TABLE caregiver ADD CONSTRAINT caregiver_agency_identity UNIQUE (agency_id, id);

CREATE TABLE agency_member (
    id uuid PRIMARY KEY,
    agency_id varchar(64) NOT NULL REFERENCES agency(id) ON DELETE CASCADE,
    username varchar(48) NOT NULL,
    display_name varchar(100) NOT NULL,
    role varchar(16) NOT NULL CHECK (role IN ('ADMIN', 'COORDINATOR', 'CAREGIVER')),
    caregiver_id uuid,
    status varchar(10) NOT NULL CHECK (status IN ('PENDING', 'ACTIVE', 'REVOKED')),
    demo_persona boolean NOT NULL DEFAULT false,
    password_hash varchar(72),
    invite_hash varchar(64) UNIQUE,
    invite_expires_at timestamptz,
    UNIQUE (agency_id, username),
    FOREIGN KEY (agency_id, caregiver_id) REFERENCES caregiver(agency_id, id),
    CHECK ((role = 'CAREGIVER') = (caregiver_id IS NOT NULL))
);

CREATE UNIQUE INDEX one_active_member_per_caregiver
    ON agency_member(agency_id, caregiver_id) WHERE caregiver_id IS NOT NULL AND status <> 'REVOKED';

CREATE TABLE agency_access_event (
    id bigserial PRIMARY KEY,
    agency_id varchar(64) NOT NULL REFERENCES agency(id) ON DELETE CASCADE,
    actor varchar(100) NOT NULL,
    action varchar(32) NOT NULL,
    subject varchar(48) NOT NULL,
    at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX agency_access_event_recent ON agency_access_event(agency_id, id DESC);
