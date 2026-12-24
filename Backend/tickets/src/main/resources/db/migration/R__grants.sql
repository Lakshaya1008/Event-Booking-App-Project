-- What the application's database user may do. Runs after the numbered migrations, and again only
-- when this file changes: a release that adds a table must edit it (a test fails otherwise).
-- Partitions get no grant of their own, so they are reachable only through their parent table.
GRANT USAGE ON SCHEMA public TO ticket_app;

DO $$
DECLARE
    t record;
BEGIN
    FOR t IN SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v') AND NOT c.relispartition LOOP
        EXECUTE format('REVOKE ALL ON %I FROM ticket_app', t.relname);
        IF t.relname IN ('audit_log', 'audit_security_meta') THEN
            EXECUTE format('GRANT SELECT, INSERT ON %I TO ticket_app', t.relname);
        ELSIF t.relname IN ('audit_actions', 'audit_logs_legacy', 'flyway_schema_history') THEN
            EXECUTE format('GRANT SELECT ON %I TO ticket_app', t.relname);
        ELSE
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON %I TO ticket_app', t.relname);
        END IF;
    END LOOP;
END $$;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ticket_app;
