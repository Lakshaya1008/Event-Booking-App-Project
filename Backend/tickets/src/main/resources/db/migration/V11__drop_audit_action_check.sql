-- V11: no database-level list of audit actions (replaces the loose script
-- fix_audit_logs_constraint.sql).
--
-- A database first created by Hibernate's ddl-auto carries an audit_logs_action_check constraint
-- that lists the AuditAction values known on that day. Every new AuditAction then fails to save
-- (and audit failures are swallowed, so the row is silently lost). The Java enum is the one
-- place that validates actions. Databases created by Flyway never had the constraint.

ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_action_check;
