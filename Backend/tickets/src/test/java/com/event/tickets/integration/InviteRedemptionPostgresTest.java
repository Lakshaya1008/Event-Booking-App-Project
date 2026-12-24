package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.InviteCode;
import com.event.tickets.domain.entities.InviteCodeStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.exceptions.InvalidInviteCodeException;
import com.event.tickets.exceptions.InviteCodeNotFoundException;
import com.event.tickets.repositories.AuditLogRepository;
import com.event.tickets.repositories.InviteCodeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.InviteCodeService;
import com.event.tickets.services.KeycloakAdminService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.event.tickets.exceptions.EmailAlreadyInUseException;
import com.event.tickets.domain.dtos.RegisterRequestDto;
import com.event.tickets.controllers.AuthController;

/**
 * Keycloak does not take part in the database transaction, so what happens to the role when the
 * redemption fails can only be checked with real transactions.
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Invite redemption on real PostgreSQL")
class InviteRedemptionPostgresTest extends PostgresIntegrationTest {

    @Autowired private InviteCodeService inviteCodeService;
    @Autowired private AuthController authController;
    @Autowired private InviteCodeRepository inviteCodeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private AuditLogService auditLogService;
    @Autowired private PlatformTransactionManager transactionManager;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    private User user;

    @BeforeEach
    void setUp() {
        user = saveUser("redeemer");
    }

    @Test
    @DisplayName("an organizer cannot use an admin invite, and the invite stays unused")
    void organizerCannotUseAdminInvite() {
        InviteCode invite = saveInvite("ADMIN");
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ORGANIZER"));

        assertThatThrownBy(() -> inviteCodeService.redeemInviteCode(user.getId(), invite.getCode()))
                .isInstanceOf(InvalidBusinessStateException.class)
                .hasMessageContaining("Ask an admin");

        verify(keycloakAdminService, never()).assignRoleToUser(any(), anyString());
        assertUnusedAndStillApproved(invite);
        assertThat(auditDetails()).containsExactly("reason=ADMIN_INVITE_USED_BY_ORGANIZER");
    }

    @Test
    @DisplayName("an admin can still use an admin invite")
    void adminCanUseAdminInvite() {
        InviteCode invite = saveInvite("ADMIN");
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ORGANIZER", "ADMIN"));

        inviteCodeService.redeemInviteCode(user.getId(), invite.getCode());

        assertThat(status(invite)).isEqualTo(InviteCodeStatus.REDEEMED);
        verify(keycloakAdminService, never()).revokeRoleFromUser(any(), anyString());
    }

    @Test
    @DisplayName("an error while giving the role undoes everything and takes the role back")
    void failedRoleAssignmentIsUndone() {
        InviteCode invite = saveInvite("ORGANIZER");
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ATTENDEE"));
        doThrow(new RuntimeException("timed out")).when(keycloakAdminService)
                .assignRoleToUser(user.getId(), "ORGANIZER");

        assertThatThrownBy(() -> inviteCodeService.redeemInviteCode(user.getId(), invite.getCode()))
                .isInstanceOf(InvalidBusinessStateException.class);

        verify(keycloakAdminService).revokeRoleFromUser(user.getId(), "ORGANIZER");
        assertUnusedAndStillApproved(invite);
    }

    @Test
    @DisplayName("a save that fails after the role was given takes the role back")
    void failedSaveTakesRoleBack() {
        InviteCode invite = saveInvite("ORGANIZER");
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ATTENDEE"));

        redeemAndRollBack(invite);

        verify(keycloakAdminService).assignRoleToUser(user.getId(), "ORGANIZER");
        verify(keycloakAdminService).revokeRoleFromUser(user.getId(), "ORGANIZER");
        assertUnusedAndStillApproved(invite);
    }

    @Test
    @DisplayName("a role the user already had is never taken away")
    void existingRoleIsKept() {
        InviteCode invite = saveInvite("ORGANIZER");
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ORGANIZER"));

        redeemAndRollBack(invite);

        verify(keycloakAdminService, never()).revokeRoleFromUser(any(), anyString());
    }

    @Test
    @DisplayName("a role that cannot be taken back is reported in the log and the audit log")
    void roleLeftBehindIsReported(CapturedOutput output) {
        InviteCode invite = saveInvite("ORGANIZER");
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ATTENDEE"));
        doThrow(new RuntimeException("Keycloak down")).when(keycloakAdminService)
                .revokeRoleFromUser(user.getId(), "ORGANIZER");

        redeemAndRollBack(invite);

        assertThat(output).contains("ACTION NEEDED");
        assertThat(auditDetails()).containsExactly("reason=ROLE_NOT_TAKEN_BACK: ORGANIZER");
    }

    @Test
    @DisplayName("no invite code appears in the log, the audit log or an error message")
    void codeIsNeverWritten(CapturedOutput output) {
        when(keycloakAdminService.getUserRoles(user.getId())).thenReturn(List.of("ATTENDEE"));
        String generated = inviteCodeService.generateInviteCode(user.getId(), "ORGANIZER", null, 24).getCode();
        InviteCode used = saveInvite("ATTENDEE");
        InviteCode revoked = saveInvite("ATTENDEE");
        InviteCode expired = saveInvite("ATTENDEE");
        expired.setExpiresAt(Instant.now().minus(Duration.ofHours(1)));
        inviteCodeRepository.save(expired);
        String unknown = newCode();

        inviteCodeService.redeemInviteCode(user.getId(), used.getCode());
        inviteCodeService.revokeInviteCode(user.getId(), revoked.getId(), "test", true);
        for (String code : List.of(used.getCode(), revoked.getCode(), expired.getCode())) {
            assertThatThrownBy(() -> inviteCodeService.redeemInviteCode(user.getId(), code))
                    .isInstanceOf(InvalidInviteCodeException.class)
                    .hasMessageNotContaining(code);
        }
        assertThatThrownBy(() -> inviteCodeService.redeemInviteCode(user.getId(), unknown))
                .isInstanceOf(InviteCodeNotFoundException.class)
                .hasMessageNotContaining(unknown);

        List<String> audit = auditDetails();
        assertThat(audit).hasSize(5);
        for (String code : List.of(generated, used.getCode(), revoked.getCode(), expired.getCode(), unknown)) {
            assertThat(output.getAll()).doesNotContain(code);
            assertThat(audit).noneMatch(details -> details.contains(code));
        }
    }

    @Test
    @DisplayName("an invite found to be expired when someone tries it stays marked as expired")
    void expiryFoundOnRedeemIsSaved() {
        InviteCode invite = saveInvite("ATTENDEE");
        invite.setExpiresAt(Instant.now().minus(Duration.ofHours(1)));
        inviteCodeRepository.save(invite);

        assertThatThrownBy(() -> inviteCodeService.redeemInviteCode(user.getId(), invite.getCode()))
                .isInstanceOf(InvalidInviteCodeException.class);

        assertThat(status(invite)).isEqualTo(InviteCodeStatus.EXPIRED);
    }

    @Test
    @DisplayName("registration writes no email address to the log, also when it is refused")
    void registrationLogsNoEmail(CapturedOutput output) {
        String email = "private-" + UUID.randomUUID() + "@example.com";
        when(keycloakAdminService.createUser(anyString(), anyString(), anyString())).thenReturn(UUID.randomUUID());
        RegisterRequestDto request = new RegisterRequestDto(null, email, "Passw0rd!x", "Private Person");

        authController.register(request);
        assertThatThrownBy(() -> authController.register(request)).isInstanceOf(EmailAlreadyInUseException.class);

        assertThat(output.getAll()).doesNotContain(email);
    }

    /** Redeems inside a transaction that then fails, like a lost database connection at the end. */
    private void redeemAndRollBack(InviteCode invite) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            inviteCodeService.redeemInviteCode(user.getId(), invite.getCode());
            status.setRollbackOnly();
        });
    }

    private void assertUnusedAndStillApproved(InviteCode invite) {
        assertThat(status(invite)).isEqualTo(InviteCodeStatus.PENDING);
        assertThat(userRepository.findById(user.getId()).orElseThrow().getApprovalStatus())
                .isEqualTo(ApprovalStatus.APPROVED);
    }

    private InviteCodeStatus status(InviteCode invite) {
        return inviteCodeRepository.findById(invite.getId()).orElseThrow().getStatus();
    }

    private List<String> auditDetails() {
        assertThat(auditLogService.awaitPendingWrites(Duration.ofSeconds(10))).isTrue();
        return auditLogRepository.findAll().stream()
                .filter(a -> a.getActor() != null && a.getActor().getId().equals(user.getId()))
                .map(AuditLog::getDetails)
                .toList();
    }

    private User saveUser(String name) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setName(name);
        u.setEmail(name + "-" + UUID.randomUUID() + "@test.com");
        u.setApprovalStatus(ApprovalStatus.APPROVED);
        return userRepository.save(u);
    }

    private InviteCode saveInvite(String roleName) {
        return inviteCodeRepository.save(InviteCode.builder()
                .code(newCode()).roleName(roleName).status(InviteCodeStatus.PENDING)
                .createdBy(user).expiresAt(Instant.now().plus(Duration.ofHours(1))).build());
    }

    private static String newCode() {
        return UUID.randomUUID().toString().substring(0, 19).toUpperCase();
    }
}
