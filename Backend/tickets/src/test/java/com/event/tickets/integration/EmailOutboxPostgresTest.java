package com.event.tickets.integration;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.scheduler.EmailSender;
import com.event.tickets.services.ApprovalService;
import com.event.tickets.services.KeycloakAdminService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@DisplayName("Email outbox on real PostgreSQL")
class EmailOutboxPostgresTest extends PostgresIntegrationTest {

    @Autowired private ApprovalService approvalService;
    @Autowired private UserRepository userRepository;
    @Autowired private EmailSender sender;
    @Autowired private JdbcTemplate db;
    @Autowired private PlatformTransactionManager transactionManager;

    @MockitoBean private KeycloakAdminService keycloakAdminService;

    @BeforeEach
    void emptyOutbox() {
        db.update("delete from email_outbox");
        ReflectionTestUtils.setField(sender, "mode", EmailSender.Mode.LOG);
    }

    private User user(String email, ApprovalStatus status) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setName("Asha Rao");
        user.setEmail(email);
        user.setApprovalStatus(status);
        return userRepository.save(user);
    }

    private User approve() {
        User admin = user("admin-" + UUID.randomUUID() + "@test.com", ApprovalStatus.APPROVED);
        User pending = user("asha-" + UUID.randomUUID() + "@test.com", ApprovalStatus.PENDING);
        when(keycloakAdminService.getUserRoles(admin.getId())).thenReturn(List.of("ADMIN"));
        when(keycloakAdminService.getUserRoles(pending.getId())).thenReturn(List.of("ORGANIZER"));
        approvalService.approveUser(pending.getId(), admin.getId());
        return pending;
    }

    private Map<String, Object> row() {
        return db.queryForMap("select * from email_outbox");
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    private void makeDue() {
        db.update("update email_outbox set next_attempt_at = now()");
    }

    private void sendTo(String mailpitUrl) {
        ReflectionTestUtils.setField(sender, "mode", EmailSender.Mode.MAILPIT);
        ReflectionTestUtils.setField(sender, "mailpitUrl", mailpitUrl);
    }

    @Test
    @DisplayName("the action, its audit row and its email are saved together or not at all")
    void savedTogether() {
        User[] approved = new User[1];
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            approved[0] = approve();
            status.setRollbackOnly();
        });
        assertThat(count("select count(*) from email_outbox")).isZero();

        User user = approve();
        assertThat(row()).containsEntry("type", "ACCOUNT_APPROVED").containsEntry("status", "PENDING")
                .containsEntry("recipient_email", user.getEmail()).containsEntry("recipient_user_id", user.getId());
        assertThat(count("select count(*) from audit_log where target_user_id = ?", user.getId())).isEqualTo(1);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TEST_MAILPIT_URL", matches = ".+")
    @DisplayName("after a failed send the email is retried and arrives in Mailpit")
    void arrivesAfterAFailure() {
        String mailpit = System.getenv("TEST_MAILPIT_URL");
        User user = approve();

        sendTo("http://127.0.0.1:1");
        assertThat(sender.sendDue()).isZero();
        assertThat(row()).containsEntry("status", "PENDING").containsEntry("attempts", 1);
        assertThat(count("select count(*) from email_outbox where next_attempt_at"
                + " between now() + interval '50 seconds' and now() + interval '70 seconds'")).isEqualTo(1);
        assertThat(sender.hasDue()).isFalse();

        sendTo(mailpit);
        makeDue();
        assertThat(sender.sendDue()).isEqualTo(1);
        assertThat(row()).containsEntry("status", "SENT").containsEntry("attempts", 2);
        assertThat(row().get("provider_message_id")).isNotNull();
        Map<?, ?> found = new RestTemplate().getForObject(
                mailpit + "/api/v1/search?query={q}", Map.class, "to:" + user.getEmail());
        assertThat(found.get("messages_count")).isEqualTo(1);
    }

    @Test
    @DisplayName("the sixth failure is the last, and an invalid address is dead at once")
    void givesUp() {
        approve();
        sendTo("http://127.0.0.1:1");
        for (int attempt = 1; attempt <= 6; attempt++) {
            makeDue();
            sender.sendDue();
        }
        assertThat(row()).containsEntry("status", "DEAD").containsEntry("attempts", 6);

        db.update("delete from email_outbox");
        approve();
        db.update("update email_outbox set recipient_email = 'not-an-address'");
        sender.sendDue();
        assertThat(row()).containsEntry("status", "DEAD").containsEntry("attempts", 1)
                .containsEntry("last_error_code", "INVALID_ADDRESS");
    }

    @Test
    @DisplayName("when the provider refuses the account, the email waits without losing an attempt")
    void waitsWhenTheAccountIsRefused() throws Exception {
        approve();
        HttpServer provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/", exchange -> {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        provider.start();
        try {
            sendTo("http://127.0.0.1:" + provider.getAddress().getPort());
            assertThat(sender.sendDue()).isZero();
        } finally {
            provider.stop(0);
        }
        assertThat(row()).containsEntry("status", "PENDING").containsEntry("attempts", 0);
        assertThat(sender.hasDue()).isFalse();
    }

    @Test
    @DisplayName("a claimed row is left alone until its claim runs out")
    void respectsAnotherServersClaim() {
        approve();
        db.update("update email_outbox set status = 'SENDING', claimed_by = 'other',"
                + " claimed_until = now() + interval '5 minutes'");
        assertThat(sender.sendDue()).isZero();

        db.update("update email_outbox set claimed_until = now() - interval '1 second'");
        assertThat(sender.sendDue()).isEqualTo(1);
        assertThat(row()).containsEntry("status", "SENT");
    }
}
