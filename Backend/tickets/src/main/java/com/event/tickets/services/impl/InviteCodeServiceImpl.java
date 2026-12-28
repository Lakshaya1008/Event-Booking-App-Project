package com.event.tickets.services.impl;

import com.event.tickets.util.IndiaTime;
import java.time.Duration;
import com.event.tickets.util.Stages;
import com.event.tickets.domain.dtos.InviteCodeResponseDto;
import com.event.tickets.domain.dtos.RedeemInviteCodeResponseDto;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.InviteCode;
import com.event.tickets.domain.entities.InviteCodeStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.EventNotFoundException;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.exceptions.InvalidInputException;
import com.event.tickets.exceptions.InvalidInviteCodeException;
import com.event.tickets.exceptions.InviteCodeNotFoundException;
import com.event.tickets.exceptions.UserNotFoundException;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.InviteCodeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.InviteCodeService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.SystemUserProvider;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static com.event.tickets.util.RequestUtil.extractClientIp;
import static com.event.tickets.util.RequestUtil.extractUserAgent;
import static com.event.tickets.util.RequestUtil.getCurrentRequest;

@Service
@RequiredArgsConstructor
@Slf4j
public class InviteCodeServiceImpl implements InviteCodeService {

    private final InviteCodeRepository inviteCodeRepository;
    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final KeycloakAdminService keycloakAdminService;
    private final AuditLogService auditLogService;
    private final EmailService emailService;
    private final SystemUserProvider systemUserProvider;
    private final PlatformTransactionManager transactionManager;

    private static final String ADMIN = "ADMIN";

    private static final String CODE_CHARACTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 16;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final int MAX_INVITES_PER_EVENT = 100;
    private static final int MAX_INVITES_PER_ORGANIZER = 500;

    // ── GENERATE ──────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public InviteCodeResponseDto generateInviteCode(UUID creatorId, String roleName,
                                                    UUID eventId, int expirationHours) {
        log.info("Generating invite code: creator={}, role={}, event={}, expiresInHours={}",
                creatorId, roleName, eventId, expirationHours);

        User creator = userRepository.findById(creatorId)
                .orElseThrow(() -> new UserNotFoundException(
                        String.format("Creator with ID '%s' not found", creatorId)));

        if ("STAFF".equals(roleName) && eventId == null) {
            throw new InvalidInputException("Event ID is required for STAFF role invites");
        }

        Event event = null;
        if (eventId != null) {
            event = eventRepository.findById(eventId)
                    .orElseThrow(() -> new EventNotFoundException(
                            String.format("Event with ID '%s' not found", eventId)));

            long inviteCountForEvent = inviteCodeRepository.countByEventIdAndStatus(eventId, InviteCodeStatus.PENDING);
            if (inviteCountForEvent >= MAX_INVITES_PER_EVENT) {
                throw new InvalidBusinessStateException(
                        String.format("Event has reached maximum invite codes limit (%d)", MAX_INVITES_PER_EVENT));
            }
        }

        long inviteCountByCreator = inviteCodeRepository.countByCreatedByIdAndStatus(creatorId, InviteCodeStatus.PENDING);
        if (inviteCountByCreator >= MAX_INVITES_PER_ORGANIZER) {
            throw new InvalidBusinessStateException(
                    String.format("You have reached the maximum invite codes limit (%d)", MAX_INVITES_PER_ORGANIZER));
        }

        String code = generateRandomCode();
        Instant expiresAt = Instant.now().plus(Duration.ofHours(expirationHours));

        InviteCode inviteCode = InviteCode.builder()
                .code(code)
                .roleName(roleName)
                .event(event)
                .status(InviteCodeStatus.PENDING)
                .createdBy(creator)
                .expiresAt(expiresAt)
                .build();

        int maxAttempts = 5;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                inviteCode = inviteCodeRepository.save(inviteCode);
                break;
            } catch (DataIntegrityViolationException e) {
                if (attempt == maxAttempts) {
                    throw new InvalidBusinessStateException(
                            "Failed to generate unique invite code after " + maxAttempts + " attempts");
                }
                log.warn("Invite code collision on save (attempt {}/{}), retrying", attempt, maxAttempts);
                inviteCode.setCode(generateRandomCode());
            }
        }

        log.info("Generated invite '{}' for role '{}', expires at {}", inviteCode.getId(), roleName, expiresAt);
        return mapToResponseDto(inviteCode);
    }

    // ── REDEEM ────────────────────────────────────────────────────────────────

    @Override
    // A refused code is thrown before anything is written, except marking it expired: keep that.
    @Transactional(noRollbackFor = InvalidInviteCodeException.class)
    public RedeemInviteCodeResponseDto redeemInviteCode(UUID userId, String code) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(
                        String.format("User with ID '%s' not found", userId)));

        InviteCode inviteCode = null;
        try {
            inviteCode = inviteCodeRepository.findByCodeForUpdate(code)
                    .orElseThrow(() -> new InviteCodeNotFoundException("Invite code not found"));

            if ("STAFF".equals(inviteCode.getRoleName()) && inviteCode.getEvent() == null) {
                throw new InvalidInviteCodeException("STAFF invite code must be tied to an event");
            }

            // to prevent a concurrent redemption from bypassing the expiry check.
            InviteCodeStatus statusBeforeCheck = inviteCode.getStatus();
            inviteCode.checkAndMarkExpired();
            if (inviteCode.getStatus() == InviteCodeStatus.EXPIRED
                    && statusBeforeCheck != InviteCodeStatus.EXPIRED) {
                inviteCodeRepository.save(inviteCode);
                log.info("Persisted EXPIRED status for invite '{}' before validation", inviteCode.getId());
            }

            validateCodeForRedemption(inviteCode);
            Stages.mark("CODE_CHECKED inviteId=" + inviteCode.getId());

            List<String> rolesBefore;
            try {
                rolesBefore = keycloakAdminService.getUserRoles(userId);
            } catch (Exception e) {
                log.error("Could not read roles from Keycloak for user '{}'", userId, e);
                emitFailedInviteRedemption(user, inviteCode, "KEYCLOAK_UNAVAILABLE: " + e.getMessage());
                throw new InvalidBusinessStateException(
                        "Could not check your current roles right now. Please try again later.", e);
            }

            // Approval belongs to the whole account today, so an organizer cannot wait for approval
            // of the admin role without losing access to their own events. Refuse instead.
            if (ADMIN.equals(inviteCode.getRoleName())
                    && rolesBefore.contains("ORGANIZER") && !rolesBefore.contains(ADMIN)) {
                emitFailedInviteRedemption(user, inviteCode, "ADMIN_INVITE_USED_BY_ORGANIZER");
                throw new InvalidBusinessStateException(
                        "Admin invites can't be used by an organizer account. Ask an admin to give you the role.");
            }

            // Redeeming works for already-approved users and bypasses the approval gate, so a
            // privileged role must not become active without admin review. No new review is needed
            // when the user already holds this role or a higher one; otherwise an approved STAFF
            // member accepting a second STAFF invite would be locked out of what they already do.
            boolean needsApproval = false;
            if (!"ATTENDEE".equals(inviteCode.getRoleName())
                    && user.getApprovalStatus() == ApprovalStatus.APPROVED) {
                boolean alreadyCovered = rolesBefore.contains(ADMIN)
                        || rolesBefore.contains("ORGANIZER")
                        || rolesBefore.contains(inviteCode.getRoleName());
                if (!alreadyCovered) {
                    user.setApprovalStatus(ApprovalStatus.PENDING);
                    user.setApprovedAt(null);
                    userRepository.save(user);
                    needsApproval = true;
                    log.info("User '{}' set to PENDING approval after redeeming a {} invite",
                            userId, inviteCode.getRoleName());
                }
            }

            // Assign to event staff list if STAFF code
            String eventName = null;
            if ("STAFF".equals(inviteCode.getRoleName()) && inviteCode.getEvent() != null) {
                Event staffEvent = inviteCode.getEvent();
                if (!staffEvent.hasStaff(user.getId())) {
                    staffEvent.addStaff(user); // updates the owning side (User.staffingEvents) too
                    emailService.queueStaffAssigned(user, staffEvent);
                } else {
                    log.warn("User '{}' is already staff of event '{}' — skipping duplicate add",
                            user.getName(), staffEvent.getName());
                }
                eventRepository.save(staffEvent);
                eventName = staffEvent.getName();
                log.info("Assigned user '{}' as staff to event '{}'", user.getName(), staffEvent.getName());
            }

            // Mark code as redeemed
            inviteCode.setStatus(InviteCodeStatus.REDEEMED);
            inviteCode.setRedeemedBy(user);
            inviteCode.setRedeemedAt(Instant.now());
            inviteCodeRepository.save(inviteCode);

            Stages.mark("ACCESS_SAVED");
            emitInviteRedeemedAudit(user, inviteCode);
            if (ADMIN.equals(inviteCode.getRoleName())) {
                emitAdminRoleGrantedAudit(user, inviteCode);
            }

            // Keycloak cannot be rolled back with the database, so the role comes last: everything
            // above is already written, and the role is taken back if the save still fails.
            inviteCodeRepository.flush();
            if (!rolesBefore.contains(inviteCode.getRoleName())) {
                takeRoleBackIfNotCommitted(user, inviteCode);
            }
            try {
                keycloakAdminService.assignRoleToUser(userId, inviteCode.getRoleName());
            } catch (Exception e) {
                log.error("Failed to assign role in Keycloak", e);
                emitFailedInviteRedemption(user, inviteCode, "ROLE_ASSIGNMENT_FAILED: " + e.getMessage());
                throw new InvalidBusinessStateException(
                        "We couldn't give you this role right now. Your invite is still unused, so try again later.", e);
            }
            if (ADMIN.equals(inviteCode.getRoleName())) {
                log.warn("HIGH-SEVERITY: ADMIN role granted to user '{}' via invite '{}'",
                        userId, inviteCode.getId());
            }
            log.info("User '{}' redeemed invite '{}' for role '{}'",
                    userId, inviteCode.getId(), inviteCode.getRoleName());

            List<String> currentRoles = new ArrayList<>(rolesBefore);
            if (!currentRoles.contains(inviteCode.getRoleName())) {
                currentRoles.add(inviteCode.getRoleName());
            }

            return new RedeemInviteCodeResponseDto(
                    needsApproval
                            ? "Invite code redeemed. Your new role becomes active once an admin approves it."
                            : "Invite code redeemed successfully",
                    inviteCode.getRoleName(),
                    eventName,
                    currentRoles);

        } catch (InvalidInviteCodeException | InviteCodeNotFoundException e) {
            emitFailedInviteRedemption(user, inviteCode, e.getClass().getSimpleName() + ": " + e.getMessage());
            throw e;
        }
    }

    // ── REVOKE ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public void revokeInviteCode(UUID revokerId, UUID codeId, String reason, boolean isAdmin) {
        if (!userRepository.existsById(revokerId))
            throw new UserNotFoundException(String.format("Revoker with ID '%s' not found", revokerId));

        InviteCode inviteCode = inviteCodeRepository.findById(codeId)
                .orElseThrow(() -> new InviteCodeNotFoundException(
                        String.format("Invite code with ID '%s' not found", codeId)));

        // Admin can revoke any code. Non-admin can only revoke their own.
        if (!isAdmin && (inviteCode.getCreatedBy() == null
                || !revokerId.equals(inviteCode.getCreatedBy().getId()))) {
            throw new AccessDeniedException("You are not allowed to revoke invite codes created by other users.");
        }

        if (inviteCode.getStatus() != InviteCodeStatus.PENDING)
            throw new InvalidInviteCodeException(
                    String.format("Cannot revoke invite code: current status is %s", inviteCode.getStatus()));

        inviteCode.setStatus(InviteCodeStatus.REVOKED);
        inviteCode.setRevokedAt(Instant.now());
        inviteCode.setRevokedReason(reason);
        inviteCodeRepository.save(inviteCode);

        log.info("Revoked invite '{}' by revoker '{}' (admin={})", inviteCode.getId(), revokerId, isAdmin);
    }

    // ── GET / LIST ────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public InviteCodeResponseDto getInviteCode(UUID codeId) {
        InviteCode inviteCode = inviteCodeRepository.findById(codeId)
                .orElseThrow(() -> new InviteCodeNotFoundException(
                        String.format("Invite code with ID '%s' not found", codeId)));
        inviteCode.checkAndMarkExpired();
        if (inviteCode.getStatus() == InviteCodeStatus.EXPIRED) inviteCodeRepository.save(inviteCode);
        return mapToResponseDto(inviteCode);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InviteCodeResponseDto> listInviteCodesByCreator(UUID creatorId, Pageable pageable) {
        return inviteCodeRepository.findByCreatedById(creatorId, pageable).map(this::mapToResponseDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InviteCodeResponseDto> listInviteCodesByEvent(UUID eventId, Pageable pageable) {
        return inviteCodeRepository.findByEventId(eventId, pageable).map(this::mapToResponseDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InviteCodeResponseDto> listAllInviteCodes(Pageable pageable) {
        return inviteCodeRepository.findAll(pageable).map(this::mapToResponseDto);
    }

    @Override
    @Transactional
    public int markExpiredCodes() {
        int count = inviteCodeRepository.markExpiredCodes(Instant.now());
        log.info("Marked {} invite codes as expired", count);
        return count;
    }

    // ── PRIVATE HELPERS ───────────────────────────────────────────────────────

    private void validateCodeForRedemption(InviteCode inviteCode) {
        if (inviteCode.getStatus() == InviteCodeStatus.REDEEMED)
            throw new InvalidInviteCodeException("This invite code has already been redeemed");
        if (inviteCode.getStatus() == InviteCodeStatus.EXPIRED)
            throw new InvalidInviteCodeException("This invite code expired on " + IndiaTime.format(inviteCode.getExpiresAt()));
        if (inviteCode.getStatus() == InviteCodeStatus.REVOKED)
            throw new InvalidInviteCodeException(
                    "This invite code has been revoked. Reason: " + inviteCode.getRevokedReason());
        if (!inviteCode.isValid())
            throw new InvalidInviteCodeException("This invite code is not valid");
    }

    /**
     * Registers a check that runs when the transaction ends. If it did not commit, the invite is
     * unused again, so the new role must go too. If Keycloak cannot be reached at that moment the
     * role stays, and the log and the audit log say so for an admin to fix.
     */
    private void takeRoleBackIfNotCommitted(User user, InviteCode inviteCode) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        String roleName = inviteCode.getRoleName();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    return;
                }
                // The ended transaction is still attached to this thread, so use new ones.
                TransactionTemplate newTransaction = new TransactionTemplate(transactionManager);
                newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                try {
                    newTransaction.executeWithoutResult(s ->
                            keycloakAdminService.revokeRoleFromUser(user.getId(), roleName));
                    log.warn("Invite '{}' was not redeemed, role '{}' taken back from user '{}'",
                            inviteCode.getId(), roleName, user.getId());
                } catch (Exception e) {
                    log.error("ACTION NEEDED: user '{}' may still hold role '{}' in Keycloak after a failed "
                            + "redemption of invite '{}'. Remove it.", user.getId(), roleName, inviteCode.getId(), e);
                    newTransaction.executeWithoutResult(s -> emitFailedInviteRedemption(
                            user, inviteCode, "ROLE_NOT_TAKEN_BACK: " + roleName));
                }
            }
        });
    }

    private String generateRandomCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CODE_CHARACTERS.charAt(SECURE_RANDOM.nextInt(CODE_CHARACTERS.length())));
            if ((i + 1) % 4 == 0 && i < CODE_LENGTH - 1) code.append('-');
        }
        return code.toString();
    }

    private InviteCodeResponseDto mapToResponseDto(InviteCode inviteCode) {
        return InviteCodeResponseDto.builder()
                .id(inviteCode.getId())
                .code(inviteCode.getCode())
                .roleName(inviteCode.getRoleName())
                .eventId(inviteCode.getEvent() != null ? inviteCode.getEvent().getId() : null)
                .eventName(inviteCode.getEvent() != null ? inviteCode.getEvent().getName() : null)
                .status(inviteCode.getStatus().name())
                .createdBy(inviteCode.getCreatedBy().getName())
                .createdByUserId(inviteCode.getCreatedBy().getId())
                .createdAt(inviteCode.getCreatedAt())
                .expiresAt(inviteCode.getExpiresAt())
                .redeemedBy(inviteCode.getRedeemedBy() != null ? inviteCode.getRedeemedBy().getName() : null)
                .redeemedAt(inviteCode.getRedeemedAt())
                .revokedAt(inviteCode.getRevokedAt())
                .revokedReason(inviteCode.getRevokedReason())
                .build();
    }

    private void emitInviteRedeemedAudit(User user, InviteCode inviteCode) {
        try {
            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.INVITE_REDEEMED)
                    .actor(user).targetUser(user)
                    .event(inviteCode.getEvent())
                    .resourceType("INVITE_CODE").resourceId(inviteCode.getId())
                    .details("role=" + inviteCode.getRoleName())
                    .ipAddress(extractClientIp(getCurrentRequest()))
                    .userAgent(extractUserAgent(getCurrentRequest()))
                    .build();
            auditLogService.saveAuditLog(auditLog);
        } catch (Exception e) {
            log.error("Failed to emit INVITE_REDEEMED audit: {}", e.getMessage());
        }
    }

    private void emitAdminRoleGrantedAudit(User newAdmin, InviteCode inviteCode) {
        try {
            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.ADMIN_ROLE_GRANTED_VIA_INVITE)
                    .actor(newAdmin).targetUser(newAdmin)
                    .resourceType("INVITE_CODE").resourceId(inviteCode.getId())
                    .details(String.format("ADMIN role granted via invite created by '%s'",
                            inviteCode.getCreatedBy().getName()))
                    .ipAddress(extractClientIp(getCurrentRequest()))
                    .userAgent(extractUserAgent(getCurrentRequest()))
                    .build();
            auditLogService.saveAuditLog(auditLog);
        } catch (Exception e) {
            log.error("Failed to emit ADMIN_ROLE_GRANTED_VIA_INVITE audit: {}", e.getMessage());
        }
    }

    private void emitFailedInviteRedemption(User user, InviteCode inviteCode, String reason) {
        try {
            if (user == null) user = systemUserProvider.getSystemUser();
            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.FAILED_INVITE_REDEMPTION)
                    .actor(user).targetUser(user)
                    .event(inviteCode != null ? inviteCode.getEvent() : null)
                    .resourceType("INVITE_CODE")
                    .resourceId(inviteCode != null ? inviteCode.getId() : null)
                    .details("reason=" + reason)
                    .ipAddress(extractClientIp(getCurrentRequest()))
                    .userAgent(extractUserAgent(getCurrentRequest()))
                    .build();
            auditLogService.saveAuditLog(auditLog);
        } catch (Exception e) {
            log.error("Failed to emit FAILED_INVITE_REDEMPTION audit: {}", e.getMessage());
        }
    }
}