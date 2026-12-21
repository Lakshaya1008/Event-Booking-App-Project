-- Demo data for local runs (profile "demo" only). The ids must match deploy/keycloak/event-ticket-platform-realm.json:
-- the Keycloak user id is the subject of the token, and the application looks the user up by it.
-- Passwords live in Keycloak only (DEMO_PASSWORD in .env), never here.

INSERT INTO users (id, name, email, approval_status, approved_at, created_at, updated_at) VALUES
  ('11111111-1111-4111-8111-000000000001', 'Demo Admin',     'admin@demo.example',     'APPROVED', now(), now(), now()),
  ('11111111-1111-4111-8111-000000000002', 'Demo Organizer', 'organizer@demo.example', 'APPROVED', now(), now(), now()),
  ('11111111-1111-4111-8111-000000000003', 'Demo Staff',     'staff@demo.example',     'APPROVED', now(), now(), now()),
  ('11111111-1111-4111-8111-000000000004', 'Demo Attendee',  'attendee@demo.example',  'APPROVED', now(), now(), now())
ON CONFLICT (id) DO NOTHING;

INSERT INTO events (id, name, venue, event_start, event_end, sales_start, sales_end, status, max_capacity, organizer_id, created_at, updated_at)
VALUES ('22222222-2222-4222-8222-000000000001', 'Open Air Jazz Night', 'Riverside Amphitheatre',
        now() + interval '30 days', now() + interval '30 days 4 hours',
        now() - interval '1 day', now() + interval '29 days',
        'PUBLISHED', 300, '11111111-1111-4111-8111-000000000002', now(), now())
ON CONFLICT (id) DO NOTHING;

INSERT INTO ticket_types (id, name, description, price, total_available, event_id, created_at, updated_at) VALUES
  ('33333333-3333-4333-8333-000000000001', 'General admission', 'Standing, all areas', 25.00, 200, '22222222-2222-4222-8222-000000000001', now(), now()),
  ('33333333-3333-4333-8333-000000000002', 'Front row',          'Seated, first three rows', 60.00, 50, '22222222-2222-4222-8222-000000000001', now(), now())
ON CONFLICT (id) DO NOTHING;

INSERT INTO user_staffing_events (user_id, event_id)
VALUES ('11111111-1111-4111-8111-000000000003', '22222222-2222-4222-8222-000000000001')
ON CONFLICT DO NOTHING;
