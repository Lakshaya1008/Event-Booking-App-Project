-- V10: the database itself refuses a second VALID scan of one ticket.
--
-- The application already locks the ticket row so a second scan waits and is recorded INVALID.
-- This index is the safety net underneath: even a code path that forgets the lock, a manual SQL
-- insert, or a future bug cannot admit one ticket twice.
--
-- If an existing database already holds several VALID rows for one ticket (possible before the
-- row lock existed), the earliest stays VALID, which is the scan that really admitted the
-- person (a missing timestamp counts as the oldest; the id breaks ties). The later ones are changed to INVALID, which is what a duplicate scan is recorded as. Each change is first written to ticket_validation_demotions.

-- Record every row this migration is about to change, so the door history can be reconstructed:
-- which scan was demoted, for which ticket, and which scan was kept as the real admission.
CREATE TABLE IF NOT EXISTS ticket_validation_demotions (
    validation_id      UUID PRIMARY KEY,
    ticket_id          UUID NOT NULL,
    previous_status    VARCHAR(50) NOT NULL,
    kept_validation_id UUID NOT NULL,
    demoted_at         TIMESTAMP NOT NULL DEFAULT now()
);

INSERT INTO ticket_validation_demotions (validation_id, ticket_id, previous_status, kept_validation_id)
SELECT tv.id, tv.ticket_id, tv.status,
       (SELECT k.id
          FROM ticket_validations k
         WHERE k.ticket_id = tv.ticket_id AND k.status = 'VALID'
         ORDER BY COALESCE(k.validated_at, k.created_at, TIMESTAMP 'epoch'), k.id
         LIMIT 1)
FROM ticket_validations tv
WHERE tv.status = 'VALID'
  AND EXISTS (
      SELECT 1
      FROM ticket_validations earlier
      WHERE earlier.ticket_id = tv.ticket_id
        AND earlier.status = 'VALID'
        AND (COALESCE(earlier.validated_at, earlier.created_at, TIMESTAMP 'epoch'), earlier.id)
          < (COALESCE(tv.validated_at, tv.created_at, TIMESTAMP 'epoch'), tv.id)
  )
ON CONFLICT (validation_id) DO NOTHING;

UPDATE ticket_validations tv
SET status = 'INVALID'
WHERE tv.status = 'VALID'
  AND EXISTS (
      SELECT 1
      FROM ticket_validations earlier
      WHERE earlier.ticket_id = tv.ticket_id
        AND earlier.status = 'VALID'
        AND (COALESCE(earlier.validated_at, earlier.created_at, TIMESTAMP 'epoch'), earlier.id)
          < (COALESCE(tv.validated_at, tv.created_at, TIMESTAMP 'epoch'), tv.id)
  );

CREATE UNIQUE INDEX IF NOT EXISTS uq_ticket_validations_one_valid_per_ticket
    ON ticket_validations (ticket_id)
    WHERE status = 'VALID';
