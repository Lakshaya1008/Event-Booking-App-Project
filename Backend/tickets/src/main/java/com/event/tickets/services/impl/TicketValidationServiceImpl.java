package com.event.tickets.services.impl;

import com.event.tickets.exceptions.TicketAlreadyUsedException;
import com.event.tickets.util.Stages;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.QrCode;
import com.event.tickets.domain.entities.QrCodeStatusEnum;
import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketValidation;
import com.event.tickets.domain.entities.TicketValidationMethod;
import com.event.tickets.domain.entities.TicketValidationStatusEnum;
import com.event.tickets.domain.entities.User;
import com.event.tickets.services.SystemUserProvider;
import com.event.tickets.exceptions.EventNotFoundException;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.exceptions.QrCodeNotFoundException;
import com.event.tickets.exceptions.TicketNotFoundException;
import com.event.tickets.exceptions.UserNotFoundException;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.QrCodeRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketValidationRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuthorizationService;
import com.event.tickets.services.TicketValidationService;
import com.event.tickets.services.AuditLogService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.event.tickets.util.RequestUtil.extractClientIp;
import static com.event.tickets.util.RequestUtil.extractUserAgent;
import static com.event.tickets.util.RequestUtil.getCurrentRequest;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class TicketValidationServiceImpl implements TicketValidationService {

    private final QrCodeRepository qrCodeRepository;
    private final TicketValidationRepository ticketValidationRepository;
    private final TicketRepository ticketRepository;
    private final EventRepository eventRepository;
    private final AuthorizationService authorizationService;
    private final UserRepository userRepository;
    private final SystemUserProvider systemUserProvider;
    private final AuditLogService auditLogService;

    // ── VALIDATE BY QR ────────────────────────────────────────────────────────

    @Override
    public TicketValidation validateTicketByQrCode(UUID userId, UUID qrCodeId) {
        User validator = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + userId));
        try {
            QrCode qrCode = qrCodeRepository.findByIdAndStatus(qrCodeId, QrCodeStatusEnum.ACTIVE)
                    .orElseThrow(() -> new QrCodeNotFoundException(
                            String.format("QR Code with ID %s was not found or is not active", qrCodeId)));
            // Lock the ticket row before reading its status, so two scans of the same code at
            // once can't both see PURCHASED; the second waits and then sees VALIDATED.
            Ticket ticket = ticketRepository.findByIdForUpdate(qrCode.getTicket().getId())
                    .orElseThrow(TicketNotFoundException::new);
            Event event = ticket.getTicketType().getEvent();
            Stages.mark("TICKET_FOUND ticketId=" + ticket.getId());
            authorizationService.requireOrganizerOrStaffAccess(userId, event);
            Stages.mark("ACCESS_CHECKED");
            TicketValidation result = validateOrRecordRefusal(ticket, TicketValidationMethod.QR_SCAN, validator);
            emitSuccessfulTicketValidation(validator, ticket, "QR_SCAN");
            return result;
        } catch (QrCodeNotFoundException e) {
            emitFailedTicketValidation(validator, null, "QR_CODE_NOT_FOUND: " + e.getMessage(), "QR_SCAN");
            throw e;
        } catch (TicketNotFoundException e) {
            // the ticket was removed after its QR code was found
            emitFailedTicketValidation(validator, null, "TICKET_NOT_FOUND: " + e.getMessage(), "QR_SCAN");
            throw e;
        }
    }

    // ── VALIDATE MANUALLY ─────────────────────────────────────────────────────

    @Override
    public TicketValidation validateTicketManually(UUID userId, UUID ticketId) {
        User validator = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("User not found: " + userId));
        try {
            // Locked for the same reason as the QR path.
            Ticket ticket = ticketRepository.findByIdForUpdate(ticketId)
                    .orElseThrow(TicketNotFoundException::new);
            Event event = ticket.getTicketType().getEvent();
            Stages.mark("TICKET_FOUND ticketId=" + ticket.getId());
            authorizationService.requireOrganizerOrStaffAccess(userId, event);
            Stages.mark("ACCESS_CHECKED");
            TicketValidation result = validateOrRecordRefusal(ticket, TicketValidationMethod.MANUAL, validator);
            emitSuccessfulTicketValidation(validator, ticket, "MANUAL");
            return result;
        } catch (TicketNotFoundException e) {
            emitFailedTicketValidation(validator, null, "TICKET_NOT_FOUND: " + e.getMessage(), "MANUAL");
            throw e;
        }
    }

    // ── CORE VALIDATION LOGIC ─────────────────────────────────────────────────

    /**
     * State machine:
     *   CANCELLED  → throws (cannot validate a cancelled ticket)
     *   VALIDATED  → throws (already validated — fast path, no query needed)
     *   PURCHASED  → checks for prior VALID scan via EXISTS query
     *                  - no prior VALID → creates VALID record, transitions ticket to VALIDATED
     *                  - prior VALID found → creates INVALID record (duplicate scan)
     */
    /** A refused ticket, such as one already used, is what the audit log most needs to show. */
    private TicketValidation validateOrRecordRefusal(Ticket ticket, TicketValidationMethod method, User validator) {
        try {
            return validateTicket(ticket, method, validator);
        } catch (InvalidBusinessStateException e) {
            String reason = e instanceof TicketAlreadyUsedException ? "TICKET_ALREADY_USED"
                    : TicketStatusEnum.CANCELLED.equals(ticket.getStatus()) ? "TICKET_CANCELLED"
                    : "TICKET_NOT_VALID";
            emitFailedTicketValidation(validator, ticket, reason, method.name());
            throw e;
        }
    }

    private TicketValidation validateTicket(Ticket ticket, TicketValidationMethod method, User validator) {
        if (TicketStatusEnum.CANCELLED.equals(ticket.getStatus())) {
            throw new InvalidBusinessStateException("This ticket was cancelled.");
        }

        // Fast path — VALIDATED status written after first scan, so second scan never reaches the DB check
        if (TicketStatusEnum.VALIDATED.equals(ticket.getStatus())) {
            throw new TicketAlreadyUsedException();
        }

        if (!TicketStatusEnum.PURCHASED.equals(ticket.getStatus())) {
            throw new InvalidBusinessStateException(
                    "Ticket must be in PURCHASED status to validate, but is " + ticket.getStatus());
        }

        boolean hasPriorValidScan = ticketValidationRepository
                .existsByTicketIdAndStatus(ticket.getId(), TicketValidationStatusEnum.VALID);

        TicketValidationStatusEnum validationStatus = hasPriorValidScan
                ? TicketValidationStatusEnum.INVALID   // duplicate scan
                : TicketValidationStatusEnum.VALID;    // first valid scan

        // Transition ticket status to VALIDATED on first successful scan
        if (TicketValidationStatusEnum.VALID.equals(validationStatus)) {
            ticket.setStatus(TicketStatusEnum.VALIDATED);
            ticketRepository.save(ticket);
            log.info("Ticket {} marked as VALIDATED after first successful scan", ticket.getId());
        }

        TicketValidation validation = new TicketValidation();
        validation.setTicket(ticket);
        validation.setValidationMethod(method);
        validation.setValidatedBy(validator);
        validation.setStatus(validationStatus);
        return ticketValidationRepository.save(validation);
    }

    // ── LIST / GET ────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public Page<TicketValidation> listValidationsForEvent(UUID userId, UUID eventId, Pageable pageable) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new EventNotFoundException(
                        String.format("Event with ID '%s' not found", eventId)));
        authorizationService.requireOrganizerOrStaffAccess(userId, event);
        return ticketValidationRepository.findByTicketTicketTypeEventId(eventId, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TicketValidation> getValidationsByTicket(UUID userId, UUID ticketId) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(TicketNotFoundException::new);
        authorizationService.requireOrganizerOrStaffAccess(userId, ticket.getTicketType().getEvent());
        return ticketValidationRepository.findByTicketId(ticketId);
    }

    private void emitSuccessfulTicketValidation(User validator, Ticket ticket, String method) {
        try {
            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.TICKET_VALIDATED)
                    .actor(validator)
                    .targetUser(ticket.getPurchaser())
                    .event(ticket.getTicketType().getEvent())
                    .resourceType("TICKET").resourceId(ticket.getId())
                    .details("method=" + method + ",validatorId=" + validator.getId())
                    .ipAddress(extractClientIp(getCurrentRequest()))
                    .userAgent(extractUserAgent(getCurrentRequest()))
                    .build();
            auditLogService.saveAuditLog(auditLog);
        } catch (Exception e) {
            log.error("Failed to emit TICKET_VALIDATED audit: ticketId={}", ticket.getId(), e);
        }
    }

    private void emitFailedTicketValidation(User user, Ticket ticket, String reason, String method) {
        try {
            if (user == null) user = systemUserProvider.getSystemUser();
            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.FAILED_TICKET_VALIDATION)
                    .actor(user).targetUser(user)
                    .event(ticket != null ? ticket.getTicketType().getEvent() : null)
                    .resourceType("TICKET")
                    .resourceId(ticket != null ? ticket.getId() : null)
                    .details("method=" + method + ",reason=" + reason)
                    .ipAddress(extractClientIp(getCurrentRequest()))
                    .userAgent(extractUserAgent(getCurrentRequest()))
                    .build();
            auditLogService.saveAuditLog(auditLog);
        } catch (Exception e) {
            log.error("Failed to emit FAILED_TICKET_VALIDATION audit: {}", e.getMessage());
        }
    }
}