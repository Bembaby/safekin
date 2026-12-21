-- Ephemeral loopback exercise only. Flyway uses a separate, non-superuser owner.
CREATE SCHEMA lab;
REVOKE ALL ON SCHEMA lab FROM PUBLIC;
GRANT USAGE ON SCHEMA lab TO safekin_app;
SET LOCAL search_path = lab, pg_catalog;
CREATE TABLE deliveries (
    owner_id uuid NOT NULL,
    delivery_id uuid NOT NULL,
    grant_id uuid NOT NULL UNIQUE,
    metric text NOT NULL CHECK (metric IN ('steps','sleep')),
    fingerprint text NOT NULL,
    ciphertext text CHECK (length(ciphertext) BETWEEN 64 AND 8192),
    expires_at timestamptz NOT NULL,
    PRIMARY KEY (owner_id, delivery_id)
);
CREATE TABLE events (
    owner_id uuid NOT NULL,
    grant_id uuid NOT NULL,
    action text NOT NULL CHECK (action IN ('published','withdrawn')),
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
GRANT SELECT, INSERT, UPDATE ON deliveries TO safekin_app;
GRANT INSERT ON events TO safekin_app;
ALTER TABLE deliveries ENABLE ROW LEVEL SECURITY;
ALTER TABLE events ENABLE ROW LEVEL SECURITY;
ALTER TABLE deliveries FORCE ROW LEVEL SECURITY;
ALTER TABLE events FORCE ROW LEVEL SECURITY;
CREATE POLICY review_events ON events FOR SELECT TO safekin_migrator USING (true);
CREATE POLICY scoped_deliveries ON deliveries TO safekin_app
    USING (owner_id = NULLIF(current_setting('lab.owner', true), '')::uuid)
    WITH CHECK (owner_id = NULLIF(current_setting('lab.owner', true), '')::uuid);
CREATE POLICY scoped_events ON events FOR INSERT TO safekin_app
    WITH CHECK (owner_id = NULLIF(current_setting('lab.owner', true), '')::uuid);
