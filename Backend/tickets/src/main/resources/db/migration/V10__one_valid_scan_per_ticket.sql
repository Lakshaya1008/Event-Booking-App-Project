-- V10: the database itself refuses a second VALID scan of one ticket.
--
-- The application already locks the ticket row so a second scan waits and is recorded INVALID.
-- This index is the safety net underneath: even a code path that forgets the lock, a manual SQL
-- insert, or a future bug cannot admit one ticket twice.
--
-- If an existing database already holds several VALID rows for one ticket (possible before the
-- row lock existed), the earliest stays VALID, which is the scan that really admitted the
-- person (a missing timestamp counts as the oldest; the id breaks ties). The later ones are changed to INVALID, which is what a duplicate scan is recorded as.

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
