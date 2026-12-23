package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.event.tickets.domain.CreateEventRequest;
import com.event.tickets.domain.CreateTicketTypeRequest;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.AuditLogRepository;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.EventService;
import com.event.tickets.services.KeycloakAdminService;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DisplayName("Deleting an event on real PostgreSQL")
class EventDeletePostgresTest extends PostgresIntegrationTest {

    @Autowired private EventService eventService;
    @Autowired private EventRepository eventRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private AuditLogService auditLogService;
    @Autowired private UserRepository userRepository;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    @Test
    @DisplayName("an event with ticket types and audit history is deleted, and its audit rows stay")
    void deleteKeepsAuditHistory() {
        User organizer = new User();
        organizer.setId(UUID.randomUUID());
        organizer.setName("organizer");
        organizer.setEmail("org-" + UUID.randomUUID() + "@test.com");
        organizer.setApprovalStatus(ApprovalStatus.APPROVED);
        organizer = userRepository.save(organizer);

        CreateTicketTypeRequest type = new CreateTicketTypeRequest();
        type.setName("General");
        type.setPrice(BigDecimal.TEN);
        type.setTotalAvailable(10);
        CreateEventRequest request = new CreateEventRequest();
        request.setName("Delete me");
        request.setVenue("Hall");
        request.setStart(Instant.now().plus(Duration.ofDays(10)));
        request.setEnd(Instant.now().plus(Duration.ofDays(10)).plus(Duration.ofHours(3)));
        request.setSalesStart(Instant.now().plus(Duration.ofDays(1)));
        request.setSalesEnd(Instant.now().plus(Duration.ofDays(9)));
        request.setTicketTypes(List.of(type));

        Event event = eventService.createEvent(organizer.getId(), request);
        UUID eventId = event.getId();
        assertThat(rowsFor(eventId)).as("EVENT_CREATED row exists before the delete").hasSize(1);

        eventService.deleteEventForOrganizer(organizer.getId(), eventId);

        assertThat(auditLogService.awaitPendingWrites(Duration.ofSeconds(10))).isTrue();
        assertThat(eventRepository.findById(eventId)).as("event is gone").isEmpty();
        List<AuditLog> rows = rowsFor(eventId);
        assertThat(rows).extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder(AuditAction.EVENT_CREATED, AuditAction.EVENT_DELETED);
        assertThat(rows).allSatisfy(row -> assertThat(row.getEvent()).as("no reference to the deleted event").isNull());
    }

    private List<AuditLog> rowsFor(UUID eventId) {
        return auditLogRepository.findAll().stream()
                .filter(a -> eventId.equals(a.getResourceId()))
                .toList();
    }
}
