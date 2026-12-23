-- Every time becomes a moment in UTC. Stored values are read as UTC, which the server has been writing.
-- Event and discount times typed into the website before this release were India clock times; check those by hand.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

ALTER TABLE users
    ALTER COLUMN approved_at TYPE timestamptz USING approved_at AT TIME ZONE 'UTC',
    ALTER COLUMN rejected_at TYPE timestamptz USING rejected_at AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE events
    ALTER COLUMN event_start TYPE timestamptz USING event_start AT TIME ZONE 'UTC',
    ALTER COLUMN event_end TYPE timestamptz USING event_end AT TIME ZONE 'UTC',
    ALTER COLUMN sales_start TYPE timestamptz USING sales_start AT TIME ZONE 'UTC',
    ALTER COLUMN sales_end TYPE timestamptz USING sales_end AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE ticket_types
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE tickets
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE discounts
    ALTER COLUMN valid_from TYPE timestamptz USING valid_from AT TIME ZONE 'UTC',
    ALTER COLUMN valid_to TYPE timestamptz USING valid_to AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE qr_codes
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE ticket_validations
    ALTER COLUMN validated_at TYPE timestamptz USING validated_at AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE ticket_validation_demotions
    ALTER COLUMN demoted_at TYPE timestamptz USING demoted_at AT TIME ZONE 'UTC';

ALTER TABLE invite_codes
    ALTER COLUMN expires_at TYPE timestamptz USING expires_at AT TIME ZONE 'UTC',
    ALTER COLUMN redeemed_at TYPE timestamptz USING redeemed_at AT TIME ZONE 'UTC',
    ALTER COLUMN revoked_at TYPE timestamptz USING revoked_at AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE audit_logs
    ALTER COLUMN created_at TYPE timestamptz USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE timestamptz USING updated_at AT TIME ZONE 'UTC';
