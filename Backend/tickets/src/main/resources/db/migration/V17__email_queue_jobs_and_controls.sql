-- V17: tables for the email queue, scheduled jobs, rate limits and the pause switch
-- (design Part 15 section 2). Nothing uses them yet.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

-- Emails and Keycloak follow-up calls waiting to be sent. A follow-up call has no recipient_email.
CREATE TABLE email_outbox (
    id                  uuid         PRIMARY KEY,
    type                varchar(50)  NOT NULL,
    recipient_email     varchar(320),
    recipient_user_id   uuid         REFERENCES users (id) ON DELETE RESTRICT,
    delivery_key        varchar(200) NOT NULL UNIQUE,
    payload             jsonb        NOT NULL DEFAULT '{}',
    encrypted_secret    text,
    body                text,
    priority            smallint     NOT NULL,
    status              varchar(15)  NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'DEAD', 'SUPPRESSED', 'DISCARDED')),
    attempts            integer      NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at     timestamptz  NOT NULL DEFAULT current_timestamp,
    claimed_until       timestamptz,
    claimed_by          varchar(100),
    provider_message_id varchar(200),
    sent_at             timestamptz,
    last_error_code     varchar(50),
    request_id          varchar(64),
    created_at          timestamptz  NOT NULL DEFAULT current_timestamp
);
CREATE INDEX idx_email_outbox_queue ON email_outbox (status, priority, next_attempt_at);
CREATE INDEX idx_email_outbox_recipient_user_id ON email_outbox (recipient_user_id);

-- Addresses that must not be emailed.
CREATE TABLE email_suppressions (
    email_or_hash   varchar(320) PRIMARY KEY, -- the normalised address, or its hash once the account is deleted
    reason          varchar(15)  NOT NULL CHECK (reason IN ('HARD_BOUNCE', 'COMPLAINT', 'ADMIN')),
    source_event_id varchar(200),
    created_at      timestamptz  NOT NULL DEFAULT current_timestamp,
    created_by      uuid         REFERENCES users (id) ON DELETE RESTRICT
);
CREATE INDEX idx_email_suppressions_created_by ON email_suppressions (created_by);

-- Column names and types are Bucket4j's, for its SELECT FOR UPDATE variant with text keys.
CREATE TABLE rate_limit_buckets (
    id         varchar(200) PRIMARY KEY,
    state      bytea,
    expires_at bigint
);
CREATE INDEX idx_rate_limit_buckets_expires_at ON rate_limit_buckets (expires_at);

-- Exactly one row, added here. The app may change it but not add or delete it.
CREATE TABLE platform_controls (
    id               smallint    PRIMARY KEY CHECK (id = 1),
    checkouts_paused boolean     NOT NULL DEFAULT false,
    changed_at       timestamptz NOT NULL DEFAULT current_timestamp,
    changed_by       uuid        REFERENCES users (id) ON DELETE RESTRICT,
    version          bigint      NOT NULL DEFAULT 0
);
CREATE INDEX idx_platform_controls_changed_by ON platform_controls (changed_by);
INSERT INTO platform_controls (id) VALUES (1);

-- ShedLock's own definition. It writes UTC times into plain timestamp columns, so not timestamptz.
CREATE TABLE shedlock (
    name       varchar(64)  PRIMARY KEY,
    lock_until timestamp    NOT NULL,
    locked_at  timestamp    NOT NULL,
    locked_by  varchar(255) NOT NULL
);

-- One row per run of a scheduled job. No outcome yet means it is running, or the server died during it.
CREATE TABLE job_runs (
    run_id      uuid        PRIMARY KEY,
    job_name    varchar(64) NOT NULL,
    started_at  timestamptz NOT NULL DEFAULT current_timestamp,
    finished_at timestamptz,
    outcome     varchar(10) CHECK (outcome IN ('SUCCESS', 'FAILED')),
    item_count  integer,
    CHECK ((outcome IS NULL) = (finished_at IS NULL))
);
CREATE INDEX idx_job_runs_started_at ON job_runs (started_at);

-- How far each pull from another system has got, such as Keycloak's events.
CREATE TABLE integration_cursors (
    name       varchar(100) PRIMARY KEY,
    cursor     text,
    updated_at timestamptz  NOT NULL DEFAULT current_timestamp
);
