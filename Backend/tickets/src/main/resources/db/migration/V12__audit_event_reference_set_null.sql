-- V12: deleting an event keeps its audit rows.
--
-- audit_logs.event_id referenced events(id) with no ON DELETE rule, so an event that had any audit
-- row (every event has EVENT_CREATED) could never be deleted. The rows are history and must outlive
-- the event; they keep resource_id and their details, and lose only the reference.

ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_event_id_fkey;
ALTER TABLE audit_logs
    ADD CONSTRAINT audit_logs_event_id_fkey FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE SET NULL;
