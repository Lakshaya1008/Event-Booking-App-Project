package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.TicketValidationStatusEnum;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.exceptions.TicketAlreadyUsedException;
import com.event.tickets.repositories.AuditLogRepository;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.TicketValidationService;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DisplayName("Scanning on real PostgreSQL")
class ScanningPostgresTest extends PostgresIntegrationTest {

    @Autowired private TicketValidationService validationService;
    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTypeRepository ticketTypeRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private AuditLogService auditLogService;
    @Autowired private PlatformTransactionManager transactionManager;

    @MockitoBean private KeycloakAdminService keycloakAdminService;

    private User organizer;
    private User helper; // runs their own events and also staffs this one
    private Event event;

    @BeforeEach
    void setUp() {
        organizer = saveUser("owner");
        helper = saveUser("helper");
        Event e = new Event();
        e.setName("Scan night");
        e.setVenue("Hall");
        e.setStatus(EventStatusEnum.PUBLISHED);
        e.setOrganizer(organizer);
        event = eventRepository.save(e);
        when(keycloakAdminService.getUserRoles(helper.getId())).thenReturn(List.of("ORGANIZER", "STAFF"));
    }

    private void makeStaff() {
        new TransactionTemplate(transactionManager).executeWithoutResult(s ->
                eventRepository.findById(event.getId()).orElseThrow()
                        .addStaff(userRepository.findById(helper.getId()).orElseThrow()));
    }

    @Test
    @DisplayName("an organizer who is staff of someone else's event can scan there")
    void organizerAsStaffCanScan() {
        makeStaff();
        Ticket ticket = saveTicket(TicketStatusEnum.PURCHASED);

        assertThat(validationService.validateTicketManually(helper.getId(), ticket.getId()).getStatus())
                .isEqualTo(TicketValidationStatusEnum.VALID);
    }

    @Test
    @DisplayName("an organizer who is not staff there is still refused")
    void otherOrganizerIsRefused() {
        Ticket ticket = saveTicket(TicketStatusEnum.PURCHASED);

        assertThatThrownBy(() -> validationService.validateTicketManually(helper.getId(), ticket.getId()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("trying a used ticket again is written to the audit log")
    void usedTicketIsAudited() {
        makeStaff();
        Ticket ticket = saveTicket(TicketStatusEnum.PURCHASED);
        validationService.validateTicketManually(helper.getId(), ticket.getId());

        assertThatThrownBy(() -> validationService.validateTicketManually(helper.getId(), ticket.getId()))
                .isInstanceOf(TicketAlreadyUsedException.class);

        assertThat(refusals(ticket)).containsExactly("method=MANUAL,reason=TICKET_ALREADY_USED");
    }

    @Test
    @DisplayName("trying a cancelled ticket is written to the audit log")
    void cancelledTicketIsAudited() {
        makeStaff();
        Ticket ticket = saveTicket(TicketStatusEnum.CANCELLED);

        assertThatThrownBy(() -> validationService.validateTicketManually(helper.getId(), ticket.getId()))
                .isInstanceOf(InvalidBusinessStateException.class);

        assertThat(refusals(ticket)).containsExactly("method=MANUAL,reason=TICKET_CANCELLED");
    }

    private List<String> refusals(Ticket ticket) {
        assertThat(auditLogService.awaitPendingWrites(Duration.ofSeconds(10))).isTrue();
        return auditLogRepository.findAll().stream()
                .filter(a -> a.getAction() == AuditAction.FAILED_TICKET_VALIDATION)
                .filter(a -> ticket.getId().equals(a.getResourceId()))
                .map(AuditLog::getDetails)
                .toList();
    }

    private Ticket saveTicket(TicketStatusEnum status) {
        TicketType type = new TicketType();
        type.setName("Entry");
        type.setPrice(BigDecimal.TEN);
        type.setEvent(event);
        Ticket ticket = new Ticket();
        ticket.setStatus(status);
        ticket.setTicketType(ticketTypeRepository.save(type));
        ticket.setPurchaser(organizer);
        return ticketRepository.save(ticket);
    }

    private User saveUser(String name) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setName(name);
        u.setEmail(name + "-" + UUID.randomUUID() + "@test.com");
        u.setApprovalStatus(ApprovalStatus.APPROVED);
        return userRepository.save(u);
    }
}
