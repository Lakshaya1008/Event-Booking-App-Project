-- V8: approval-status integrity on users (replaces the loose script fix_approval_schema.sql).
--
-- V1 created the approval columns but left them loose: approval_status could be NULL, any text
-- was accepted, approved_by had no index. The application reads approval_status on every request
-- (UserAccessFilter), so a NULL is a 500 for that user and an unknown value silently passes the
-- gate. Every statement is safe to run on a database that already has the change.

UPDATE users
SET approval_status = 'APPROVED',
    approved_at     = COALESCE(approved_at, CURRENT_TIMESTAMP)
WHERE approval_status IS NULL;

UPDATE users SET created_at = CURRENT_TIMESTAMP WHERE created_at IS NULL;
UPDATE users SET updated_at = CURRENT_TIMESTAMP WHERE updated_at IS NULL;

ALTER TABLE users ALTER COLUMN approval_status SET NOT NULL;

ALTER TABLE users DROP CONSTRAINT IF EXISTS users_approval_status_check;
ALTER TABLE users ADD CONSTRAINT users_approval_status_check
    CHECK (approval_status IN ('PENDING', 'APPROVED', 'REJECTED'));

CREATE INDEX IF NOT EXISTS idx_users_approval_status ON users (approval_status);
CREATE INDEX IF NOT EXISTS idx_users_approved_by ON users (approved_by);
