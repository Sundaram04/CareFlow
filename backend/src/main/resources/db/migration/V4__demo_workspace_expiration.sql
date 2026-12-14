ALTER TABLE agency ADD COLUMN demo_expires_at timestamptz;

CREATE INDEX agency_demo_expiration ON agency(demo_expires_at)
    WHERE demo_expires_at IS NOT NULL;
