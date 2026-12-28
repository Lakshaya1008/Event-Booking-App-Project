-- What the application's database user may do. Every table is listed by name: a release that adds
-- one adds it here. An unlisted table gets no rights, so the tests fail; and editing this file makes
-- Flyway run it again on databases that already exist. Partitions get no grant of their own, so they
-- are reachable only through their parent table.
GRANT USAGE ON SCHEMA public TO ticket_app;

DO $$
DECLARE
    t record;
BEGIN
    FOR t IN SELECT * FROM (VALUES
        ('users', 'SELECT, INSERT, UPDATE, DELETE'),
        ('events', 'SELECT, INSERT, UPDATE, DELETE'),
        ('ticket_types', 'SELECT, INSERT, UPDATE, DELETE'),
        ('tickets', 'SELECT, INSERT, UPDATE, DELETE'),
        ('discounts', 'SELECT, INSERT, UPDATE, DELETE'),
        ('qr_codes', 'SELECT, INSERT, UPDATE, DELETE'),
        ('ticket_validations', 'SELECT, INSERT, UPDATE, DELETE'),
        ('ticket_validation_demotions', 'SELECT, INSERT, UPDATE, DELETE'),
        ('invite_codes', 'SELECT, INSERT, UPDATE, DELETE'),
        ('user_attending_events', 'SELECT, INSERT, UPDATE, DELETE'),
        ('user_staffing_events', 'SELECT, INSERT, UPDATE, DELETE'),
        ('audit_exports', 'SELECT, INSERT, UPDATE, DELETE'),
        ('audit_failure_bursts', 'SELECT, INSERT, UPDATE, DELETE'),
        ('email_outbox', 'SELECT, INSERT, UPDATE, DELETE'),
        ('email_suppressions', 'SELECT, INSERT, UPDATE, DELETE'),
        ('rate_limit_buckets', 'SELECT, INSERT, UPDATE, DELETE'),
        ('job_runs', 'SELECT, INSERT, UPDATE, DELETE'),
        -- rows of these are never deleted; platform_controls has its one row from V17
        ('shedlock', 'SELECT, INSERT, UPDATE'),
        ('integration_cursors', 'SELECT, INSERT, UPDATE'),
        ('platform_controls', 'SELECT, UPDATE'),
        -- the audit log is add and read only
        ('audit_log', 'SELECT, INSERT'),
        ('audit_security_meta', 'SELECT, INSERT'),
        ('audit_actions', 'SELECT'),
        ('audit_logs_legacy', 'SELECT'),
        ('flyway_schema_history', 'SELECT')
    ) AS rights (name, privileges)
    -- a migration stopped at an older version does not have every table yet
    WHERE to_regclass('public.' || name) IS NOT NULL
    LOOP
        EXECUTE format('REVOKE ALL ON %I FROM ticket_app', t.name);
        EXECUTE format('GRANT %s ON %I TO ticket_app', t.privileges, t.name);
    END LOOP;
END $$;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ticket_app;
