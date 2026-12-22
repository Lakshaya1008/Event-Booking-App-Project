-- V9: indexes on the foreign keys the application filters and joins on.
-- PostgreSQL does not index foreign keys by itself. Without these, every capacity check,
-- "my tickets" page, QR lookup and duplicate-scan check reads the whole table.
--   tickets.ticket_type_id        capacity and sold counts on every purchase (row-locked path)
--   tickets.purchaser_id          "my tickets", per-buyer limit
--   ticket_types.event_id         ticket types of an event
--   qr_codes.ticket_id            QR lookup at the door and on download
--   ticket_validations.ticket_id  "was this ticket already scanned"

CREATE INDEX IF NOT EXISTS idx_tickets_ticket_type_id ON tickets (ticket_type_id);
CREATE INDEX IF NOT EXISTS idx_tickets_purchaser_id ON tickets (purchaser_id);
CREATE INDEX IF NOT EXISTS idx_ticket_types_event_id ON ticket_types (event_id);
CREATE INDEX IF NOT EXISTS idx_qr_codes_ticket_id ON qr_codes (ticket_id);
CREATE INDEX IF NOT EXISTS idx_ticket_validations_ticket_id ON ticket_validations (ticket_id);
