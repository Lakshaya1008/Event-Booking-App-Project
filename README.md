# Event Booking

[![CI](https://github.com/Lakshaya1008/Event-Booking-App-Project/actions/workflows/ci.yml/badge.svg)](https://github.com/Lakshaya1008/Event-Booking-App-Project/actions/workflows/ci.yml)

A small ticketing platform, like a cut-down Eventbrite without payments. Organizers publish events and sell tickets, attendees buy tickets and hold them as QR codes, staff scan the codes at the door so **one ticket admits one person**, and admins approve organizer, staff and admin accounts.

Spring Boot 3.5 (Java 21) · PostgreSQL 16 with Flyway · Keycloak 26 · React + Vite + Tailwind.

> **Status:** the backend is the finished part. The frontend works but is due for a rebuild (own login pages, new design). Until then, login goes through Keycloak's own login page. See [Honest limits](#honest-limits).

## What it does

| Role | Can do |
|---|---|
| Anyone | Browse and search published events, see their ticket types (no login needed) |
| Attendee | Buy 1 to 10 tickets per request, view and download QR codes (PNG, PDF) |
| Organizer | Create, edit, publish and cancel events; ticket types with price, quantity and sales window; one discount per ticket type; assign staff; sales dashboard, attendee report, Excel export |
| Staff | Scan a QR code or type a ticket ID for events they are assigned to; see scan history |
| Admin | Approve or reject accounts, manage roles and invite codes, read the audit log |

Organizer, staff and admin accounts need an invite code and admin approval. Attendees are approved at once.

## Architecture

```mermaid
flowchart LR
    Browser["React app<br/>(nginx, :3000)"] -- "/api" --> API["Spring Boot API<br/>(:8081)"]
    Browser -- "login (OIDC)" --> KC["Keycloak<br/>(:9090)"]
    API -- "users, roles (admin API)<br/>signing keys" --> KC
    API -- "JPA, row locks" --> DB[("PostgreSQL<br/>Flyway V1-V11")]
    API -. "outbox, sent by a job" .-> Mail["Email (Brevo)"]
```

Request path: JWT check → `UserAccessFilter` (user exists in the database and in Keycloak, account approved) → controller (`@PreAuthorize` roles) → service (per-resource authorization) → repository.

**Buying a ticket:** the service locks the event row, then the ticket-type row (`PESSIMISTIC_WRITE`), then checks status, sales window, capacity and the per-user limit, creates the tickets and QR codes, and writes an audit row after the transaction ends. Concurrent buyers queue on the lock, so the last seat cannot be sold twice.

**Scanning a ticket:** look up the QR code, load the ticket with `PESSIMISTIC_WRITE`, refuse if it is not in `PURCHASED` state, record the scan. A second scan at the same moment waits for the lock, sees `VALIDATED` and is refused with 409. Underneath that, a partial unique index (`uq_ticket_validations_one_valid_per_ticket`) makes the database itself refuse a second `VALID` scan of one ticket.

## Run it

You need Docker. One command starts PostgreSQL, Keycloak, the backend and the frontend.

```bash
cp .env.example .env     # fill in DB_PASSWORD, DB_APP_PASSWORD, KEYCLOAK_ADMIN_PASSWORD, DEMO_PASSWORD, BACKEND_CLIENT_SECRET
docker compose up --build
```

| | |
|---|---|
| Web app | http://localhost:3000 |
| API | http://localhost:8081 |
| Keycloak | http://localhost:9090 (user `admin`, your `KEYCLOAK_ADMIN_PASSWORD`) |

Demo accounts, all with your `DEMO_PASSWORD`: `admin@demo.example`, `organizer@demo.example`, `staff@demo.example`, `attendee@demo.example`. A published event ("Open Air Jazz Night", two ticket types, staff assigned) is already there. The `demo` profile that adds this data is for local runs only.

Passwords are only read the first time. If you change `KEYCLOAK_ADMIN_PASSWORD`, `DEMO_PASSWORD` or `BACKEND_CLIENT_SECRET` in `.env` later, run `docker compose down -v` first (this deletes the Keycloak, database and uploaded files volumes), otherwise Keycloak keeps the old values and the backend can no longer log in to it.

This stack is for local use: it runs the backend with the `demo` profile instead of `prod` (so error messages are returned to clients and there is no rate limiting), and all demo accounts share one password (one is ADMIN). Its ports are open to this computer only, so other devices on your network cannot reach it. Do not change that.

The backend connects to PostgreSQL as `ticket_app`, which cannot change the schema and can only add to and read the audit log. The `db-setup` service gives that user its password (`DB_APP_PASSWORD`) on every start; the migrations run as `postgres`. The backend container still holds the `postgres` password for those migrations, so this protects the audit log against SQL injection, not against someone who takes over the backend itself; a separate migration step removes that later.

Nothing has a default password: compose refuses to start with a blank value, and the app refuses to start without `DB_PASSWORD` and `KEYCLOAK_ADMIN_PASSWORD`.

### Without Docker for the app

```bash
docker compose up -d db keycloak            # just the infrastructure
cd Backend/tickets && cp .env.example .env  # fill in; the app reads these environment variables
mvn spring-boot:run                         # API on :8081
cd ../../Frontend && npm ci && npm run dev  # web app on :5173
```

## Tests

```bash
docker compose up -d test-db                                   # throwaway PostgreSQL on 127.0.0.1:5544
export TEST_PG_URL=jdbc:postgresql://127.0.0.1:5544/postgres   # PowerShell: $env:TEST_PG_URL = "..."
cd Backend/tickets
mvn verify                        # the whole suite, PostgreSQL tests included
```

The PostgreSQL tests use the `test-db` service from `docker-compose.yml`. It needs the `.env` from the Run section, because Compose reads the whole file. If `TEST_PG_URL` is not set they fail instead of being skipped. Each run creates its own empty database on that server and drops it afterwards. CI starts `test-db` and runs `mvn verify` on every push and pull request, and publishes the counts and coverage in the run summary.

### Browser tests

They drive the whole Compose stack from the Run section. Use a throwaway stack: they create events, tickets and users, and the last file uses up the request limit on purpose.

```bash
cd e2e
npm ci
npx playwright install chromium
node --env-file=../.env node_modules/@playwright/test/cli.js test
```

For a stack at other addresses, set `E2E_WEB_URL`, `E2E_API_URL` and `E2E_KEYCLOAK_URL`. The tests also read the database with `docker compose exec db` from the repository root, so it must be the Compose project that resolves there. CI runs these tests on every pull request.

### Results

Measured on a laptop-class Linux container with Docker 29, Java 21, `mvn verify` with `test-db`, commit `ea1eb94`:

| | |
|---|---|
| Tests run | **265** |
| Failures / errors / skipped | **0 / 0 / 0** |
| Total time | 51 s (warm Maven cache) |
| `ConcurrencyPostgresTest` (5 tests, 500 buyers for 100 seats among them) | 9.8 s, production connection pool of 20 |
| `MigrationUpgradePostgresTest` (6) | 3.4 s |
| `Phase1ApiTest` (14) | 3.2 s |
| `FlywayMigrationPostgresTest` (3) | 3.2 s |
| Code coverage (JaCoCo) | **49.9%** of instructions (8,619 of 17,258), 47.8% of branches, 52.0% of lines |

Coverage is middling and uneven: the services are covered best (80% for the service interfaces and about 58% for the implementations) and the controllers worst (18%), because most controller behaviour is exercised only through the API tests listed below. The suite is built around the risky paths (locking, authorization, migrations), not around a coverage number. The HTML report is in `Backend/tickets/target/site/jacoco/index.html` after a run, and CI uploads it as an artifact.

### What the tests cover

- **Concurrency on real PostgreSQL** (`ConcurrencyPostgresTest`): 500 buyers for 100 seats, 300 buyers asking for 1 to 3 tickets each, venue capacity shared by two ticket types, 20 simultaneous manual scans and 20 simultaneous QR scans of one ticket. It runs with the production connection pool (20), which is what exposed the audit-log stall below.
- **Migrations** (`FlywayMigrationPostgresTest`, `MigrationUpgradePostgresTest`): a fresh database, and an old V7 database with old-style data upgraded through V8 to V11, including duplicate `VALID` scans from before the row lock existed.
- **The Phase 1 fixes through HTTP** (`Phase1ApiTest`) and at service level (`Phase1RegressionTest`), with the real security filter chain.
- **Authorization between organizers**, the 503 on a Keycloak outage, purchase quantity validation, registration with an existing identity-provider account, invite-code role escalation.

## Issues found and fixed

Every fix has a regression test. Full detail with commits is in the pull requests.

1. `SecurityConfig` was truncated; the project did not compile.
2. Five screens failed with `LazyInitializationException` (my tickets, ticket detail, QR view, organizer event list, published event).
3. Organizers got 404 on the QR image of their own event's tickets.
4. Assigning staff to an event was never saved (only one side of the relationship was updated).
5. Cancelling an event emailed nobody, and was not asynchronous.
6. Editing an event without `maxCapacity` wiped the capacity.
7. A ticket type's quantity could be edited below what was already sold.
8. One organizer could create, read, change or delete another organizer's discounts; a discount on a free ticket type broke every purchase of it; a second active discount slipped through when `active` was omitted.
9. Two simultaneous scans of one ticket could both admit.
10. A Keycloak outage looked like "your account is missing" (401) instead of 503.
11. Purchase `quantity` could be null.
12. The welcome email said "pending approval" to everyone.
13. A fresh PostgreSQL could not run the migrations (Flyway substituted a placeholder inside a SQL comment).
14. The app could not start against the Flyway schema (`QrCode.value` was mapped as `@Lob`; the column is `TEXT`).
15. Every PostgreSQL test was silently skipped on current Docker (Testcontainers 1.21.3 speaks Docker API 1.32; Docker 29 refuses it).
16. **Purchases stalled under load.** Each audit write opened a second database connection while the purchase still held its own connection and the ticket-type row lock. With 500 simultaneous buyers all 20 pooled connections belonged to threads waiting for that lock, the lock holder waited for a connection, and requests failed. Audit rows are now written after the purchase's transaction ends. The 500-buyer test found it; with the old code it fails again.
17. Registering with an email that already had a Keycloak account adopted that account without proof of ownership, and a later rollback could delete it. Now refused; only accounts the request created are deleted.
18. An approved user redeeming an organizer, staff or admin invite got the role at once. They now go back to pending approval.
19. Two default development passwords were still in the test configuration; a JWT with an email address and a Windows file listing were committed. Removed, and a test fails the build if they return.

## Security notes

- No default passwords anywhere in the current files (`NoFallbackPasswordsTest` scans every tracked file). **Old commits still contain the former development defaults (the scanner flagged them in c60db8f; the values are deliberately not repeated here so the secrets test stays strict).** They were never used for anything but local development; if you reused either anywhere real, change it.
- Roles come from the JWT; every organizer action also checks that the resource belongs to that organizer.
- A second `VALID` scan of one ticket is impossible at three levels: the row lock, the ticket state, and a unique index.
- Accounts for organizer, staff and admin go through invite codes and admin approval; a user waiting for approval is refused on every normal endpoint.
- Rate limiting is on; CORS is limited to the configured origins.
- CodeQL runs weekly and on pull requests; Dependabot proposes dependency updates weekly.

Known gaps are listed under Honest limits.

## Honest limits

- **No real payments.** Tickets are issued without charging anyone. No refunds, no waiting lists.
- **Login is Keycloak's page for now.** The plan is own login and registration pages with an httpOnly cookie session; that is not built. The frontend still uses `react-oidc-context` and keeps tokens in the browser.
- **The frontend is the old one.** CI builds and lints it, but its own tests (`npm test`) are few; the browser tests cover the main flows.
- **Local runs send email to Mailpit** (http://127.0.0.1:8025), never to real addresses; Brevo is used only with `MAIL_MODE=brevo`. The app does not start without `MAIL_MODE`, so a server cannot silently send nothing.
- **Single instance, single region.** No Redis or cache; roles are looked up in Keycloak once per request. Not built or tested for several backend servers.
- **Audit rows are written after the request commits.** If the server dies in that moment, that audit row is lost.
- **Known review findings not fixed yet:** scans do not check the event date, rejected scans are not audited, a user with both organizer and staff roles is checked as organizer only, the rate limiter trusts `X-Forwarded-For`, no token audience check, no idempotency key on purchases, organizers can see attendees' IP addresses in the audit endpoint.
- **Not run by me:** the Keycloak realm import and the full `docker compose up` (see the pull request for what was and was not verified), and nothing on real phones or Safari.
- No deployed demo yet.

## Repository layout

```
Backend/tickets/     Spring Boot API, Flyway migrations (src/main/resources/db), tests
Frontend/            React app (Vite), Dockerfile, nginx config
deploy/keycloak/     Realm for local runs: roles, client, one demo user per role
docker-compose.yml   The whole stack
.github/             CI, CodeQL, Dependabot
```
