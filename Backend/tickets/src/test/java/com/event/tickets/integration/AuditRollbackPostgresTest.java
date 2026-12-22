package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.AuditLogRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.KeycloakAdminService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The audit rows that matter most are for actions that fail and roll back. This checks, on real
 * PostgreSQL, that such an attempt leaves exactly one audit row, and a committed action exactly one.
 * (A mocked repository cannot show this: the second write used to fail only against a real database.)
 */
@DisplayName("Audit log rows on real PostgreSQL")
class AuditRollbackPostgresTest extends PostgresIntegrationTest {

    @Autowired private AuditLogService auditLogService;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    private User actor() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setName("actor");
        user.setEmail("actor-" + UUID.randomUUID() + "@test.com");
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        return userRepository.save(user);
    }

    private List<AuditLog> rowsFor(String marker) {
        return auditLogRepository.findAll().stream()
                .filter(a -> marker.equals(a.getDetails()))
                .toList();
    }

    private AuditLog entry(User actor, AuditAction action, String marker) {
        return AuditLog.builder().action(action).actor(actor)
                .resourceType("TICKET").details(marker).ipAddress("127.0.0.1").userAgent("test").build();
    }

    @Test
    @DisplayName("an action that rolls back still leaves one audit row for the failed attempt")
    void rolledBackAttemptLeavesOneRow() {
        User actor = actor();
        String marker = "rollback-" + UUID.randomUUID();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            auditLogService.saveAuditLog(entry(actor, AuditAction.TICKET_PURCHASE_FAILED, marker));
            status.setRollbackOnly();
        });

        assertThat(auditLogService.awaitPendingWrites(Duration.ofSeconds(10))).isTrue();
        List<AuditLog> rows = rowsFor(marker);
        assertThat(rows).as("audit rows for the rolled-back attempt").hasSize(1);
        assertThat(rows.get(0).getAction()).isEqualTo(AuditAction.TICKET_PURCHASE_FAILED);
        assertThat(rows.get(0).getActor().getId()).isEqualTo(actor.getId());
    }

    @Test
    @DisplayName("an action that commits leaves exactly one audit row")
    void committedActionLeavesOneRow() {
        User actor = actor();
        String marker = "commit-" + UUID.randomUUID();

        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                auditLogService.saveAuditLog(entry(actor, AuditAction.TICKET_PURCHASED, marker)));

        assertThat(auditLogService.awaitPendingWrites(Duration.ofSeconds(10))).isTrue();
        assertThat(rowsFor(marker)).as("audit rows for the committed action").hasSize(1);
    }
}
