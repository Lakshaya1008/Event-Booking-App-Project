package com.event.tickets.controllers;

import com.event.tickets.util.Stages;
import static com.event.tickets.util.JwtUtil.parseUserId;

import com.event.tickets.domain.dtos.TicketValidationRequestDto;
import com.event.tickets.domain.dtos.TicketValidationResponseDto;
import com.event.tickets.domain.entities.TicketValidation;
import com.event.tickets.domain.entities.TicketValidationMethod;
import com.event.tickets.mappers.TicketValidationMapper;
import com.event.tickets.services.TicketValidationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/ticket-validations")
@RequiredArgsConstructor
public class TicketValidationController {

    private final TicketValidationService ticketValidationService;
    private final TicketValidationMapper ticketValidationMapper;

    @PostMapping
    @PreAuthorize("hasRole('STAFF') or hasRole('ORGANIZER')")
    public ResponseEntity<TicketValidationResponseDto> validateTicket(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody TicketValidationRequestDto ticketValidationRequestDto
    ) {
        UUID userId = parseUserId(jwt);
        TicketValidationMethod method = ticketValidationRequestDto.getMethod();
        // the id in the request is not logged: for a QR scan it is what the QR code holds
        TicketValidation ticketValidation = Stages.run("SCAN_TICKET", "userId=" + userId + " method=" + method,
                () -> TicketValidationMethod.MANUAL.equals(method)
                        ? ticketValidationService.validateTicketManually(userId, ticketValidationRequestDto.getId())
                        : ticketValidationService.validateTicketByQrCode(userId, ticketValidationRequestDto.getId()));
        return ResponseEntity.ok(ticketValidationMapper.toTicketValidationResponseDto(ticketValidation));
    }

    @GetMapping("/events/{eventId}")
    @PreAuthorize("hasRole('STAFF') or hasRole('ORGANIZER')")
    public ResponseEntity<Page<TicketValidationResponseDto>> listValidationsForEvent(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID eventId,
            Pageable pageable) {
        UUID userId = parseUserId(jwt);
        Page<TicketValidation> validations =
                ticketValidationService.listValidationsForEvent(userId, eventId, pageable);
        return ResponseEntity.ok(validations.map(ticketValidationMapper::toTicketValidationResponseDto));
    }

    @GetMapping("/tickets/{ticketId}")
    @PreAuthorize("hasRole('STAFF') or hasRole('ORGANIZER')")
    public ResponseEntity<List<TicketValidationResponseDto>> getValidationsByTicket(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID ticketId) {
        UUID userId = parseUserId(jwt);
        List<TicketValidation> validations =
                ticketValidationService.getValidationsByTicket(userId, ticketId);
        return ResponseEntity.ok(validations.stream()
                .map(ticketValidationMapper::toTicketValidationResponseDto)
                .toList());
    }
}