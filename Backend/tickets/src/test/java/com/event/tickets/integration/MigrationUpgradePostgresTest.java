package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.TimeZone;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.AbstractDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Upgrades an OLD database (schema at V7, with data written the old way) to the latest version and
 * checks what V8 to V11 do to it. FlywayMigrationPostgresTest only covers a fresh database.
 * Each test uses its own empty database on the test-db server so they cannot affect each other.
 */
@DisplayName("Flyway upgrade from V7 on real PostgreSQL")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(PostgresIntegrationTest.PostgresAvailable.class)
class MigrationUpgradePostgresTest {

    private final List<String> databases = new ArrayList<>();

    @AfterAll
    void dropDatabases() {
        databases.forEach(PostgresIntegrationTest::dropDatabase);
    }

    private String newDatabase() throws Exception {
        String name = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        databases.add(name);
        return PostgresIntegrationTest.createDatabase(name);
    }

    private Flyway flyway(String url, String target) {
        return Flyway.configure()
                .dataSource(url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password())
                .locations("classpath:db/migration")
                .placeholderReplacement(false)
                .target(target)
                .load();
    }

    private Connection connect(String url) throws Exception {
        return DriverManager.getConnection(url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password());
    }

    private static List<String> list(Statement s, String sql) throws Exception {
        List<String> out = new ArrayList<>();
        try (ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) out.add(rs.getString(1));
        }
        return out;
    }

    /** Inserts a ticket (with its owner chain) and returns the ticket id. */
    private UUID insertTicket(Statement s) throws Exception {
        UUID user = UUID.randomUUID(), event = UUID.randomUUID(), type = UUID.randomUUID(), ticket = UUID.randomUUID();
        s.execute("insert into users (id, name, email, approval_status, created_at, updated_at) values ('" + user
                + "', 'u', 'u-" + user + "@t.com', 'APPROVED', now(), now())");
        s.execute("insert into events (id, name, venue, status, organizer_id, created_at, updated_at) values ('" + event
                + "', 'e', 'v', 'PUBLISHED', '" + user + "', now(), now())");
        s.execute("insert into ticket_types (id, name, price, total_available, event_id, created_at, updated_at) values ('"
                + type + "', 't', 10, 5, '" + event + "', now(), now())");
        s.execute("insert into tickets (id, status, ticket_type_id, purchaser_id, created_at, updated_at) values ('"
                + ticket + "', 'PURCHASED', '" + type + "', '" + user + "', now(), now())");
        return ticket;
    }

    @Test
    @DisplayName("V14: a stored time is the same moment after the upgrade, whatever zone the upgrading server is in")
    void v14KeepsTheMoment() throws Exception {
        String url = newDatabase();
        flyway(url, "13").migrate();
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            insertTicket(s);
            s.execute("update events set event_start = timestamp '2027-03-10 04:30:00'");
        }

        TimeZone before = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata")); // the driver passes this on to the session
        try {
            flyway(url, "latest").migrate();
        } finally {
            TimeZone.setDefault(before);
        }

        try (Connection c = connect(url); Statement s = c.createStatement()) {
            assertThat(list(s, "select to_char(event_start at time zone 'UTC', 'YYYY-MM-DD HH24:MI') from events"))
                    .containsExactly("2027-03-10 04:30");
        }
    }

    @Test
    @DisplayName("the upgrade leaves no time limit behind on the connections the application goes on using")
    void upgradeLeavesNoTimeLimits() throws Exception {
        String url = newDatabase();
        List<Connection> opened = new ArrayList<>();
        DataSource pool = keepingOpen(url, opened);
        try {
            Flyway.configure().dataSource(pool).locations("classpath:db/migration")
                    .placeholderReplacement(false).load().migrate();

            assertThat(opened).isNotEmpty();
            for (Connection c : opened) {
                try (Statement s = c.createStatement()) {
                    assertThat(list(s, "show statement_timeout")).containsExactly("0");
                    assertThat(list(s, "show lock_timeout")).containsExactly("0");
                }
            }
        } finally {
            for (Connection c : opened) c.close();
        }
    }

    /** Like a connection pool: closing a connection does not end its database session. */
    private DataSource keepingOpen(String url, List<Connection> opened) {
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws java.sql.SQLException {
                Connection real = DriverManager.getConnection(
                        url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password());
                opened.add(real);
                return (Connection) Proxy.newProxyInstance(
                        Connection.class.getClassLoader(), new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("close")) return null;
                            try {
                                return method.invoke(real, args);
                            } catch (java.lang.reflect.InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
            }

            @Override
            public Connection getConnection(String user, String password) throws java.sql.SQLException {
                return getConnection();
            }
        };
    }

    @Test
    @DisplayName("V8: users with NULL approval status become APPROVED; unknown values are refused afterwards")
    void v8ApprovalConstraints() throws Exception {
        String url = newDatabase();
        flyway(url, "7").migrate();
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            s.execute("insert into users (id, name, email, approval_status) values ('" + UUID.randomUUID()
                    + "', 'old', 'old@t.com', null)");
        }

        flyway(url, "latest").migrate();

        try (Connection c = connect(url); Statement s = c.createStatement()) {
            assertThat(list(s, "select approval_status from users where email = 'old@t.com'")).containsExactly("APPROVED");
            assertThat(list(s, "select created_at is not null from users where email = 'old@t.com'")).containsExactly("t");
            assertThatThrownBy(() -> s.execute("insert into users (id, name, email, approval_status) values ('"
                    + UUID.randomUUID() + "', 'x', 'x@t.com', 'BANNED')")).hasMessageContaining("users_approval_status_check");
            assertThatThrownBy(() -> s.execute("insert into users (id, name, email, approval_status) values ('"
                    + UUID.randomUUID() + "', 'y', 'y@t.com', null)")).hasMessageContaining("approval_status");
        }
    }

    @Test
    @DisplayName("V9: the five foreign-key indexes exist")
    void v9Indexes() throws Exception {
        String url = newDatabase();
        flyway(url, "latest").migrate();
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            assertThat(list(s, "select indexname from pg_indexes where schemaname = 'public'"))
                    .contains("idx_tickets_ticket_type_id", "idx_tickets_purchaser_id", "idx_ticket_types_event_id",
                            "idx_qr_codes_ticket_id", "idx_ticket_validations_ticket_id");
        }
    }

    @Test
    @DisplayName("V10: old duplicate VALID scans keep the earliest and the upgrade succeeds")
    void v10DemotesOldDuplicates() throws Exception {
        String url = newDatabase();
        flyway(url, "9").migrate();
        UUID ticket;
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID();
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            ticket = insertTicket(s);
            s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('" + second
                    + "', '" + ticket + "', 'VALID', 'QR_SCAN', timestamp '2026-01-01 10:00:05')");
            s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('" + first
                    + "', '" + ticket + "', 'VALID', 'QR_SCAN', timestamp '2026-01-01 10:00:00')");
            s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('" + third
                    + "', '" + ticket + "', 'VALID', 'MANUAL', null)");
        }

        flyway(url, "latest").migrate();

        try (Connection c = connect(url); Statement s = c.createStatement()) {
            assertThat(list(s, "select id::text from ticket_validations where ticket_id = '" + ticket
                    + "' and status = 'VALID'")).as("only one VALID is left").hasSize(1);
            assertThat(list(s, "select status from ticket_validations where id = '" + third + "'"))
                    .as("the row without a timestamp counts as the oldest").containsExactly("VALID");
            assertThat(list(s, "select count(*)::text from ticket_validations where ticket_id = '" + ticket
                    + "' and status = 'INVALID'")).containsExactly("2");
            assertThat(list(s, "select count(*)::text from ticket_validation_demotions where ticket_id = '" + ticket + "'"))
                    .as("every demoted scan is recorded").containsExactly("2");
            assertThat(list(s, "select previous_status from ticket_validation_demotions where validation_id = '" + second + "'"))
                    .containsExactly("VALID");
            assertThat(list(s, "select distinct kept_validation_id::text from ticket_validation_demotions where ticket_id = '" + ticket + "'"))
                    .as("the record names the scan that stayed VALID").containsExactly(third.toString());
        }
    }

    @Test
    @DisplayName("V10: the database refuses a second VALID scan but allows any number of INVALID ones")
    void v10UniqueIndex() throws Exception {
        String url = newDatabase();
        flyway(url, "latest").migrate();
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            UUID ticket = insertTicket(s);
            s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('"
                    + UUID.randomUUID() + "', '" + ticket + "', 'VALID', 'QR_SCAN', now())");

            assertThatThrownBy(() -> s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('"
                    + UUID.randomUUID() + "', '" + ticket + "', 'VALID', 'MANUAL', now())"))
                    .hasMessageContaining("uq_ticket_validations_one_valid_per_ticket");

            for (int i = 0; i < 3; i++) {
                s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('"
                        + UUID.randomUUID() + "', '" + ticket + "', 'INVALID', 'QR_SCAN', now())");
            }
            assertThat(list(s, "select count(*)::text from ticket_validations where ticket_id = '" + ticket + "'"))
                    .containsExactly("4");

            UUID other = insertTicket(s);
            s.execute("insert into ticket_validations (id, ticket_id, status, validation_method, validated_at) values ('"
                    + UUID.randomUUID() + "', '" + other + "', 'VALID', 'QR_SCAN', now())");
        }
    }

    @Test
    @DisplayName("V11: an old audit action check constraint is dropped")
    void v11DropsAuditCheck() throws Exception {
        String url = newDatabase();
        flyway(url, "10").migrate();
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            s.execute("alter table audit_logs add constraint audit_logs_action_check check (action in ('ONLY_THIS'))");
        }

        flyway(url, "latest").migrate();

        try (Connection c = connect(url); Statement s = c.createStatement()) {
            assertThat(list(s, "select conname from pg_constraint where conname = 'audit_logs_action_check'")).isEmpty();
        }
    }

    @Test
    @DisplayName("demo seed: loads on top of the real migrations and its user ids match the Keycloak realm file")
    void demoSeedMatchesRealm() throws Exception {
        String url = newDatabase();
        Flyway.configure()
                .dataSource(url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password())
                .locations("classpath:db/migration", "classpath:db/demo")
                .placeholderReplacement(false)
                .load().migrate();

        java.util.Set<String> realmIds = new java.util.TreeSet<>();
        var realm = new tools.jackson.databind.ObjectMapper().readTree(
                java.nio.file.Files.readString(java.nio.file.Path.of("..", "..", "deploy", "keycloak",
                        "event-ticket-platform-realm.json")));
        realm.get("users").forEach(u -> realmIds.add(u.get("id").asString()));

        try (Connection c = connect(url); Statement st = c.createStatement()) {
            assertThat(list(st, "select id::text from users where email like '%@demo.example' order by id"))
                    .containsExactlyElementsOf(realmIds);
            assertThat(realmIds).hasSize(4);
            assertThat(list(st, "select count(*)::text from events where status = 'PUBLISHED'")).containsExactly("1");
            assertThat(list(st, "select count(*)::text from ticket_types")).containsExactly("2");
            assertThat(list(st, "select count(*)::text from user_staffing_events")).containsExactly("1");
        }
        // roles in the realm file: one of each, none of them a placeholder password in the file
        java.util.List<String> roles = new java.util.ArrayList<>();
        realm.get("users").forEach(u -> roles.add(u.get("realmRoles").get(0).asString()));
        assertThat(roles).containsExactlyInAnyOrder("ADMIN", "ORGANIZER", "STAFF", "ATTENDEE");
        realm.get("users").forEach(u -> assertThat(u.get("credentials").get(0).get("value").asString())
                .as("the demo password comes from the environment, not from the file").isEqualTo("${DEMO_PASSWORD}"));
    }

    @Test
    @DisplayName("V12: a demo database that already ran V100 still takes V12, because the demo profile allows out-of-order")
    void v12OnDatabaseThatAlreadyRanDemoData() throws Exception {
        String url = newDatabase();
        flyway(url, "11").migrate();
        Flyway.configure()
                .dataSource(url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password())
                .locations("classpath:db/demo").placeholderReplacement(false).validateOnMigrate(false).load().migrate();

        Flyway both = Flyway.configure()
                .dataSource(url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password())
                .locations("classpath:db/migration", "classpath:db/demo").placeholderReplacement(false).load();
        assertThatThrownBy(both::migrate).as("without the setting, V12 is refused after V100")
                .hasMessageContaining("Validate failed");

        org.springframework.core.env.PropertySource<?> demo =
                new org.springframework.core.io.support.ResourcePropertySource(
                        new org.springframework.core.io.ClassPathResource("application-demo.properties"));
        assertThat(demo.getProperty("spring.flyway.out-of-order")).as("the demo profile's setting").hasToString("true");
        Flyway.configure()
                .dataSource(url, PostgresIntegrationTest.user(), PostgresIntegrationTest.password())
                .locations("classpath:db/migration", "classpath:db/demo").placeholderReplacement(false)
                .outOfOrder(Boolean.parseBoolean(String.valueOf(demo.getProperty("spring.flyway.out-of-order"))))
                .load().migrate();

        try (Connection c = connect(url); Statement s = c.createStatement()) {
            // V16 later removes the constraint V12 made, so the history is what shows V12 ran.
            assertThat(list(s, "select version from flyway_schema_history where version in ('12', '16') and success order by installed_rank"))
                    .as("V12 applied out of order, and V16 after it").containsExactlyInAnyOrder("12", "16");
        }
    }
}
