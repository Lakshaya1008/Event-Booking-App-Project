package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.KeycloakAdminService;

/**
 * The app has to start on an empty PostgreSQL: every Flyway migration applies, and Hibernate's
 * schema validation (ddl-auto=validate) agrees with the result. H2 tests can't show this
 * because they build the schema from the entities and skip Flyway.
 */
@DisplayName("Flyway migrations on real PostgreSQL")
class FlywayMigrationPostgresTest extends PostgresIntegrationTest {

    @Autowired private DataSource dataSource;
    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    @Test
    @DisplayName("all migrations applied successfully")
    void allMigrationsSucceeded() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Integer failed = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = false", Integer.class);
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = true and version is not null",
                Integer.class);
        assertThat(failed).isZero();
        assertThat(applied).isGreaterThanOrEqualTo(6); // V1..V7 without V4
    }

    @Test
    @DisplayName("the SYSTEM user from the V2 migration exists")
    void systemUserExists() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Integer systemUsers = jdbc.queryForObject(
                "select count(*) from users where name = 'SYSTEM'", Integer.class);
        assertThat(systemUsers).isEqualTo(1);
    }

    @Test
    @DisplayName("qr_codes.qr_value is TEXT and the entity field is not @Lob (it was, which Hibernate reads as oid)")
    void qrCodeValueIsText() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String type = jdbc.queryForObject(
                "select data_type from information_schema.columns "
                        + "where table_name = 'qr_codes' and column_name = 'qr_value'", String.class);
        assertThat(type).isEqualTo("text");
        assertThat(com.event.tickets.domain.entities.QrCode.class
                .getDeclaredFields()).filteredOn(f -> f.getName().equals("value"))
                .allMatch(f -> !f.isAnnotationPresent(jakarta.persistence.Lob.class));
    }
}
