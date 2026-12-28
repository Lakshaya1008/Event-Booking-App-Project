package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The application runs as ticket_app in these tests; see PostgresIntegrationTest. */
@DisplayName("The email queue, job and control tables on real PostgreSQL")
class QueueTablesPostgresTest extends PostgresIntegrationTest {

    @Autowired private JdbcTemplate db;

    private void queue(String deliveryKey, String status) {
        db.update("insert into email_outbox (id, type, delivery_key, priority, status) values (?, 'TEST', ?, 1, ?)",
                UUID.randomUUID(), deliveryKey, status);
    }

    @Test
    @DisplayName("the same delivery cannot be queued twice")
    void duplicateDeliveryKey() {
        String key = "test-" + UUID.randomUUID();
        queue(key, "PENDING");
        assertThatThrownBy(() -> queue(key, "PENDING")).hasStackTraceContaining("email_outbox_delivery_key_key");
    }

    @Test
    @DisplayName("an unknown email status is refused")
    void unknownStatus() {
        assertThatThrownBy(() -> queue("test-" + UUID.randomUUID(), "LOST"))
                .hasStackTraceContaining("email_outbox_status_check");
    }

    @Test
    @DisplayName("checkouts start unpaused, in the only row the controls table can hold")
    void oneControlsRow() throws Exception {
        assertThat(db.queryForList("select checkouts_paused from platform_controls", Boolean.class))
                .containsExactly(false);
        for (String sql : new String[] {
                "insert into platform_controls (id) values (2)", "delete from platform_controls",
                "delete from shedlock", "delete from integration_cursors"}) {
            assertThatThrownBy(() -> db.execute(sql)).as(sql).hasStackTraceContaining("permission denied");
        }
        // the owner has the right to add rows, so here the table itself must refuse
        String url = db.execute((Connection c) -> c.getMetaData().getURL());
        try (Connection c = DriverManager.getConnection(url, user(), password()); Statement s = c.createStatement()) {
            assertThatThrownBy(() -> s.execute("insert into platform_controls (id) values (2)"))
                    .hasMessageContaining("platform_controls_id_check");
        }
    }
}
