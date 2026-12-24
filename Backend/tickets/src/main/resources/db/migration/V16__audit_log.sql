-- V16: the new audit log (design Part 10). Rows can be added and read, never changed or removed.
-- The old table stays as it was, renamed and read-only.
SET LOCAL lock_timeout = '5s';

-- The application's database user. Created here without a password or login so the grants in
-- R__grants.sql always have someone to go to; db-setup (docker-compose.yml) gives it a login.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ticket_app') THEN
        CREATE ROLE ticket_app NOLOGIN;
    END IF;
END $$;

CREATE TABLE audit_actions (
    code            varchar(50) PRIMARY KEY,
    category        varchar(10) NOT NULL CHECK (category IN ('SECURITY', 'MONEY', 'BUSINESS', 'ACCESS')),
    retention_class varchar(10) NOT NULL CHECK (retention_class IN ('SECURITY', 'MONEY', 'BUSINESS', 'ACCESS', 'FAILED')),
    description     varchar(200)
);

-- The list in Part 10 section 3.
INSERT INTO audit_actions (code, category, retention_class)
SELECT code, 'SECURITY', 'SECURITY' FROM unnest(string_to_array(
    'ADMIN_BOOTSTRAP_CREATED,ADMIN_BOOTSTRAPPED,EMERGENCY_ADMIN_RECOVERY,ADMIN_APPROVED,ADMIN_REJECTED,ADMIN_SUSPENDED,ADMIN_RESTORED,TOTP_ENROLLED,TOTP_RESET,AUTHENTICATOR_CHANGED,ROLE_PAUSED,ROLE_RESUMED,ROLE_REMOVED,USER_BLOCKED,USER_UNBLOCKED,ACCOUNT_DELETED,INVITE_CREATED,INVITE_REDEEMED,INVITE_REVOKED,MEMBERSHIP_PAUSED,MEMBERSHIP_RESUMED,MEMBERSHIP_REMOVED,STAFF_ASSIGNED,ASSIGNMENT_ENDED,LEGACY_REQUEST_APPROVED,LEGACY_REQUEST_REJECTED,LEGACY_REQUEST_CLOSED,LEGACY_ROLE_MIGRATED,CHECKOUTS_PAUSED,CHECKOUTS_RESUMED,SUPPRESSION_ADDED,SUPPRESSION_REMOVED', ',')) AS code
UNION ALL
SELECT code, 'MONEY', 'MONEY' FROM unnest(string_to_array(
    'ORDER_PAID,ORDER_EXPIRED,ORDER_CANCELLED,LATE_PAYMENT_HONOURED,LATE_PAYMENT_REFUNDED,DUPLICATE_CAPTURE_REFUNDED,PAYMENT_MISMATCH_REFUNDED,CANCELLED_ORDER_PAYMENT_REFUNDED,REFUND_REQUESTED,REFUND_SUCCEEDED,REFUND_FAILED,REFUND_RETRIED,REFUND_OVERPAID,REFUND_OVERPAYMENT_CLOSED,ORDER_PARTIALLY_REFUNDED,ORDER_REFUNDED,DISCOUNT_USED,DISCOUNT_USE_RESTORED,TICKET_PRICE_CHANGED,ORGANIZER_OWN_EVENT_PURCHASE', ',')) AS code
UNION ALL
SELECT code, 'BUSINESS', 'BUSINESS' FROM unnest(string_to_array(
    'EVENT_CREATED,EVENT_UPDATED,EVENT_PUBLISHED,EVENT_UNPUBLISHED,EVENT_RESCHEDULED,EVENT_VENUE_CHANGED,EVENT_CANCELLED,EVENT_DELETED,TICKET_TYPE_CREATED,TICKET_TYPE_UPDATED,TICKET_TYPE_SELLING_STOPPED,DISCOUNT_CREATED,DISCOUNT_UPDATED,DISCOUNT_DISABLED,TICKETS_RESENT,QR_REISSUED,EMAIL_RETRIED,EMAIL_DISCARDED,ORGANIZER_PROFILE_UPDATED,JOB_CLEANUP_RUN', ',')) AS code
UNION ALL
SELECT code, 'ACCESS', 'ACCESS' FROM unnest(string_to_array(
    'ADMIN_DETAILS_VIEWED,ADMIN_EMAIL_SEARCHED,SECURITY_META_VIEWED,AUDIT_EXPORTED,AUDIT_EXPORT_DOWNLOADED', ',')) AS code
UNION ALL
SELECT code, 'SECURITY', 'FAILED' FROM unnest(string_to_array(
    'ACCESS_DENIED,WRONG_PROMO_CODE,WRONG_INVITE_CODE,RATE_LIMIT_HIT,WEBHOOK_SIGNATURE_FAILED,KEYCLOAK_EVENT_REJECTED,APPROVAL_GATE_BLOCKED', ',')) AS code;

-- TEMPORARY: actions today's code writes that the design replaces in a later phase. Each is removed
-- from the code when its phase lands; the row stays, because old audit rows point at it.
INSERT INTO audit_actions (code, category, retention_class, description) VALUES
    ('REGISTRATION_ATTEMPT',          'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('REGISTRATION_SUCCESS',          'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('REGISTRATION_FAILED',           'SECURITY', 'FAILED',   'temporary until Phase 4'),
    ('USER_APPROVED',                 'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('USER_REJECTED',                 'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('APPROVAL_GATE_VIOLATION',       'SECURITY', 'FAILED',   'temporary until Phase 4'),
    ('ROLE_ASSIGNED',                 'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('ROLE_REVOKED',                  'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('ADMIN_ROLE_GRANTED_VIA_INVITE', 'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('STAFF_REMOVED',                 'SECURITY', 'SECURITY', 'temporary until Phase 4'),
    ('FAILED_INVITE_REDEMPTION',      'SECURITY', 'FAILED',   'temporary until Phase 4'),
    ('TICKET_PURCHASED',              'MONEY',    'MONEY',    'temporary until Phase 6'),
    ('TICKET_PURCHASE_FAILED',        'MONEY',    'FAILED',   'temporary until Phase 6'),
    ('ORGANIZER_SELF_PURCHASE',       'MONEY',    'MONEY',    'temporary until Phase 6'),
    ('TICKET_CANCELLED_BY_EVENT',     'BUSINESS', 'BUSINESS', 'temporary until Phase 7'),
    ('TICKET_VALIDATED',              'ACCESS',   'ACCESS',   'temporary until the scan log, Phase 7'),
    ('FAILED_TICKET_VALIDATION',      'ACCESS',   'FAILED',   'temporary until the scan log, Phase 7'),
    ('QR_CODE_VIEWED',                'ACCESS',   'ACCESS',   'temporary until Phase 6'),
    ('QR_CODE_DOWNLOADED_PNG',        'ACCESS',   'ACCESS',   'temporary until Phase 6'),
    ('QR_CODE_DOWNLOADED_PDF',        'ACCESS',   'ACCESS',   'temporary until Phase 6'),
    ('SALES_REPORT_EXPORTED',         'ACCESS',   'ACCESS',   'temporary until Phase 8');

-- No foreign keys on actor, target or event: a row never blocks a delete and outlives what it names.
CREATE TABLE audit_log (
    id              uuid         NOT NULL,
    occurred_at     timestamptz  NOT NULL DEFAULT current_timestamp,
    actor_type      varchar(15)  NOT NULL CHECK (actor_type IN ('USER', 'ADMIN', 'SYSTEM_JOB', 'SERVER_SCRIPT', 'WEBHOOK')),
    actor_id        uuid,
    actor_role      varchar(20),
    action          varchar(50)  NOT NULL REFERENCES audit_actions (code),
    category        varchar(10)  NOT NULL,
    retention_class varchar(10)  NOT NULL,
    outcome         varchar(10)  NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILED', 'DENIED')),
    error_code      varchar(50),
    resource_type   varchar(50),
    resource_id     uuid,
    target_user_id  uuid,
    event_id        uuid,
    reason          varchar(1000),
    operation_id    varchar(64),
    changes         jsonb,
    details         varchar(1000),
    PRIMARY KEY (id, retention_class, occurred_at)
) PARTITION BY LIST (retention_class);

CREATE TABLE audit_security_meta (
    audit_id    uuid        NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT current_timestamp,
    ip_address  varchar(45),
    user_agent  varchar(255),
    PRIMARY KEY (audit_id, occurred_at)
) PARTITION BY RANGE (occurred_at);

-- Partitions: by retention class, then month; IP and browser by month. Three years are made here.
-- The default partition catches anything later, so a write never fails for want of a partition.
-- shortcut: monthly partitions stop 36 months out, add the maintenance job before then (step 3.7).
DO $$
DECLARE
    class text;
    month date;
BEGIN
    FOREACH class IN ARRAY ARRAY['SECURITY', 'MONEY', 'BUSINESS', 'ACCESS', 'FAILED'] LOOP
        EXECUTE format('CREATE TABLE audit_log_%s PARTITION OF audit_log FOR VALUES IN (%L) PARTITION BY RANGE (occurred_at)',
                       lower(class), class);
        EXECUTE format('CREATE TABLE audit_log_%s_rest PARTITION OF audit_log_%s DEFAULT', lower(class), lower(class));
    END LOOP;
    FOR month IN SELECT generate_series(date_trunc('month', current_date), date_trunc('month', current_date) + interval '36 months', interval '1 month')::date LOOP
        FOREACH class IN ARRAY ARRAY['security', 'money', 'business', 'access', 'failed'] LOOP
            EXECUTE format('CREATE TABLE audit_log_%s_%s PARTITION OF audit_log_%s FOR VALUES FROM (%L) TO (%L)',
                           class, to_char(month, 'YYYYMM'), class,
                           month::text || ' 00:00:00+00', (month + interval '1 month')::date::text || ' 00:00:00+00');
        END LOOP;
        EXECUTE format('CREATE TABLE audit_security_meta_%s PARTITION OF audit_security_meta FOR VALUES FROM (%L) TO (%L)',
                       to_char(month, 'YYYYMM'),
                       month::text || ' 00:00:00+00', (month + interval '1 month')::date::text || ' 00:00:00+00');
    END LOOP;
    CREATE TABLE audit_security_meta_rest PARTITION OF audit_security_meta DEFAULT;
END $$;

CREATE INDEX idx_audit_log_event ON audit_log (event_id, occurred_at DESC);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_id, occurred_at DESC);
CREATE INDEX idx_audit_log_target_user ON audit_log (target_user_id, occurred_at DESC);
CREATE INDEX idx_audit_log_resource ON audit_log (resource_id, occurred_at DESC);
CREATE INDEX idx_audit_log_action ON audit_log (action, occurred_at DESC);
CREATE INDEX idx_audit_log_operation ON audit_log (operation_id);

CREATE TABLE audit_exports (
    id         uuid PRIMARY KEY,
    requested_by uuid        NOT NULL,
    scope      varchar(20)   NOT NULL,
    filters    jsonb,
    row_count  integer,
    status     varchar(15)   NOT NULL,
    object_key varchar(200),
    expires_at timestamptz,
    created_at timestamptz   NOT NULL DEFAULT current_timestamp
);

CREATE TABLE audit_failure_bursts (
    actor    varchar(80) NOT NULL,
    action   varchar(50) NOT NULL REFERENCES audit_actions (code),
    target   varchar(80) NOT NULL,
    first_at timestamptz NOT NULL DEFAULT current_timestamp,
    count    integer     NOT NULL DEFAULT 1,
    PRIMARY KEY (actor, action, target)
);

CREATE FUNCTION refuse_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit rows cannot be changed or removed (%)', TG_TABLE_NAME;
END $$;

CREATE TRIGGER audit_log_append_only BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION refuse_audit_change();
CREATE TRIGGER audit_log_no_truncate BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_audit_change();
CREATE TRIGGER audit_security_meta_append_only BEFORE UPDATE OR DELETE ON audit_security_meta
    FOR EACH ROW EXECUTE FUNCTION refuse_audit_change();
CREATE TRIGGER audit_security_meta_no_truncate BEFORE TRUNCATE ON audit_security_meta
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_audit_change();

-- The old table: kept read-only until its records expire. Its links to users and events go first,
-- or deleting an event would try to change it.
ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_event_id_fkey;
ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_actor_id_fkey;
ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_target_user_id_fkey;
ALTER TABLE audit_logs RENAME TO audit_logs_legacy;
CREATE TRIGGER audit_logs_legacy_read_only BEFORE INSERT OR UPDATE OR DELETE ON audit_logs_legacy
    FOR EACH ROW EXECUTE FUNCTION refuse_audit_change();
