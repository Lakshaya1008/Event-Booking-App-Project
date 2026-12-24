package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.event.tickets.domain.entities.AuditAction;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The application runs as ticket_app in these tests; see PostgresIntegrationTest. */
@DisplayName("The audit log on real PostgreSQL")
class AuditTablePostgresTest extends PostgresIntegrationTest {

    @Autowired private DataSource dataSource;

    private JdbcTemplate app() {
        return new JdbcTemplate(dataSource);
    }

    private static final String INSERT = """
            insert into audit_log (id, action, category, retention_class, outcome, actor_type)
            values (?, ?, 'BUSINESS', 'BUSINESS', 'SUCCESS', 'USER')""";

    @Test
    @DisplayName("the app connects as the limited user")
    void appUser() {
        assertThat(app().queryForObject("select current_user", String.class)).isEqualTo("ticket_app");
    }

    @Test
    @DisplayName("the app can add and read audit rows but not change, delete or empty them")
    void appCannotChangeRows() {
        UUID id = UUID.randomUUID();
        app().update(INSERT, id, "EVENT_CREATED");

        assertThat(app().queryForObject("select count(*) from audit_log where id = ?", Integer.class, id)).isOne();
        for (String sql : new String[] {
                "update audit_log set details = 'x'", "delete from audit_log", "truncate audit_log",
                "update audit_security_meta set ip_address = 'x'", "delete from audit_security_meta",
                "delete from audit_logs_legacy", "delete from audit_actions", "create table nope (id int)"}) {
            // the grant itself must refuse, not only the trigger
            assertThatThrownBy(() -> app().execute(sql)).as(sql).hasStackTraceContaining("permission denied");
        }
    }

    @Test
    @DisplayName("even the owner is refused by the database")
    void ownerCannotChangeRows() throws Exception {
        UUID id = UUID.randomUUID();
        app().update(INSERT, id, "EVENT_CREATED");
        String url = app().execute((Connection c) -> c.getMetaData().getURL());

        try (Connection c = DriverManager.getConnection(url, user(), password()); Statement s = c.createStatement()) {
            assertThatThrownBy(() -> s.execute("delete from audit_log where id = '" + id + "'"))
                    .hasMessageContaining("cannot be changed");
        }
    }

    @Test
    @DisplayName("an action that is not in the list is refused")
    void unknownAction() {
        assertThatThrownBy(() -> app().update(INSERT, UUID.randomUUID(), "MADE_UP"))
                .hasStackTraceContaining("audit_actions");
    }

    @Test
    @DisplayName("every action the code can write is in the list, with the same category and retention")
    void codeMatchesList() {
        for (AuditAction a : AuditAction.values()) {
            assertThat(app().queryForList(
                    "select category || '/' || retention_class from audit_actions where code = ?",
                    String.class, a.name()))
                    .as(a.name()).containsExactly(a.category() + "/" + a.retention());
        }
    }

    @Test
    @DisplayName("every table is readable by the app, so a new one cannot be forgotten in the grants")
    void everyTableIsGranted() {
        assertThat(app().queryForList("""
                select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = 'public' and c.relkind in ('r', 'p', 'v', 'm') and not c.relispartition
                and not has_table_privilege('ticket_app', c.oid, 'SELECT')""", String.class)).isEmpty();
    }
}
