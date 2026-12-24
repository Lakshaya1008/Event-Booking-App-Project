package com.event.tickets.integration;

import java.time.Duration;
import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.domain.UpdateEventRequest;
import com.event.tickets.domain.UpdateTicketTypeRequest;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.services.EmailService;
import com.event.tickets.domain.dtos.CreateDiscountRequestDto;
import com.event.tickets.domain.entities.Discount;
import com.event.tickets.domain.entities.DiscountType;
import com.event.tickets.domain.entities.TicketValidationStatusEnum;
import com.event.tickets.exceptions.DiscountAlreadyExistsException;
import com.event.tickets.exceptions.TicketTypeNotFoundException;
import com.event.tickets.repositories.TicketValidationRepository;
import com.event.tickets.services.DiscountService;
import com.event.tickets.services.TicketValidationService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.QrCode;
import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.User;
import com.event.tickets.mappers.EventMapper;
import com.event.tickets.mappers.TicketMapper;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.AuditLogRepository;
import com.event.tickets.repositories.QrCodeRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.EventService;
import com.event.tickets.services.EventStaffService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.QrCodeService;
import com.event.tickets.services.TicketService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression tests for Phase 1 bugs. Data is saved in committed transactions and the
 * services and mappers are called outside any test transaction, the way controllers
 * call them, so lazy loading behaves as it does in production (open-in-view=false).
 */
@SpringBootTest
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Phase 1 regressions")
class Phase1RegressionTest {

    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTypeRepository ticketTypeRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private QrCodeRepository qrCodeRepository;
    @Autowired private AuditLogRepository auditLogRepository;

    @Autowired private TicketService ticketService;
    @Autowired private TicketMapper ticketMapper;
    @Autowired private QrCodeService qrCodeService;
    @Autowired private EventService eventService;
    @Autowired private EventMapper eventMapper;
    @Autowired private EventStaffService eventStaffService;
    @Autowired private DiscountService discountService;
    @Autowired private TicketValidationService ticketValidationService;
    @Autowired private TicketValidationRepository ticketValidationRepository;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private UUID organizerId;
    private UUID buyerId;
    private UUID staffId;
    private UUID eventId;
    private UUID ticketTypeId;
    private UUID ticketId;
    private String buyerEmail;

    @BeforeEach
    void setUp() {
        User organizer = saveUser("org");
        User buyer = saveUser("buyer");
        User staff = saveUser("staff");
        organizerId = organizer.getId();
        buyerId = buyer.getId();
        buyerEmail = buyer.getEmail();
        staffId = staff.getId();

        Event event = new Event();
        event.setName("Concert " + UUID.randomUUID());
        event.setVenue("Hall");
        event.setStatus(EventStatusEnum.PUBLISHED);
        event.setStart(Instant.now().plus(Duration.ofDays(10)));
        event.setEnd(Instant.now().plus(Duration.ofDays(11)));
        event.setOrganizer(organizer);
        event.setMaxCapacity(500);
        event = eventRepository.save(event);
        eventId = event.getId();

        TicketType type = new TicketType();
        type.setName("General");
        type.setPrice(new BigDecimal("50.00"));
        type.setTotalAvailable(100);
        type.setEvent(event);
        type = ticketTypeRepository.save(type);
        ticketTypeId = type.getId();

        Ticket ticket = new Ticket();
        ticket.setStatus(TicketStatusEnum.PURCHASED);
        ticket.setTicketType(type);
        ticket.setPurchaser(buyer);
        ticket.setOriginalPrice(new BigDecimal("50.00"));
        ticket.setPricePaid(new BigDecimal("50.00"));
        ticket = ticketRepository.save(ticket);
        ticketId = ticket.getId();

        qrCodeService.generateQrCode(ticket);
    }

    private User saveUser(String prefix) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setName(prefix);
        user.setEmail(prefix + "-" + UUID.randomUUID() + "@test.com");
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        return userRepository.save(user);
    }

    @Test
    @DisplayName("My Tickets list maps ticket type without a lazy loading error")
    void ticketListMaps() {
        var page = ticketService.listTicketsForUser(buyerId, PageRequest.of(0, 10))
                .map(ticketMapper::toListTicketResponseDto);
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getTicketType().getName()).isEqualTo("General");
        assertThat(page.getContent().get(0).getEventName()).startsWith("Concert");
        assertThat(page.getContent().get(0).getEventStart()).isNotNull();
        assertThat(page.getContent().get(0).getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("My Tickets keeps showing the amount paid after the ticket type's price changes")
    void ticketListShowsAmountPaid() {
        TicketType type = ticketTypeRepository.findById(ticketTypeId).orElseThrow();
        type.setPrice(new BigDecimal("80.00"));
        ticketTypeRepository.save(type);

        var dto = ticketService.listTicketsForUser(buyerId, PageRequest.of(0, 10))
                .map(ticketMapper::toListTicketResponseDto).getContent().get(0);
        assertThat(dto.getPricePaid()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("Tickets with the same purchase time come in a fixed order, so pages do not repeat or skip them")
    void ticketListBreaksTiesById() {
        // eight tied tickets, so the database cannot match the id order by chance
        var expected = new java.util.ArrayList<UUID>(java.util.List.of(ticketId));
        for (int i = 0; i < 7; i++) {
            Ticket more = new Ticket();
            more.setStatus(TicketStatusEnum.PURCHASED);
            more.setTicketType(ticketTypeRepository.findById(ticketTypeId).orElseThrow());
            more.setPurchaser(userRepository.findById(buyerId).orElseThrow());
            expected.add(ticketRepository.save(more).getId());
        }
        jdbcTemplate.update("update tickets set created_at = now() where purchaser_id = ?", buyerId);
        expected.sort(java.util.Comparator.comparing(UUID::toString));

        var sort = Sort.by(Sort.Direction.DESC, "createdAt");
        var ids = java.util.stream.IntStream.range(0, expected.size())
                .mapToObj(page -> ticketService.listTicketsForUser(buyerId, PageRequest.of(page, 1, sort))
                        .getContent().get(0).getId())
                .toList();
        assertThat(ids).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("Ticket detail maps event fields without a lazy loading error")
    void ticketDetailMaps() {
        var dto = ticketService.getTicketForUser(buyerId, ticketId)
                .map(ticketMapper::toGetTicketResponseDto)
                .orElseThrow();
        assertThat(dto.getEventName()).startsWith("Concert");
        assertThat(dto.getPricePaid()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("Buyer can view their QR code")
    void buyerCanViewQrCode() {
        byte[] png = qrCodeService.generateQrCodePngForViewing(buyerId, ticketId);
        assertThat(png).isNotEmpty();
        byte[] stored = qrCodeService.getQrCodeImageForUserAndTicket(buyerId, ticketId);
        assertThat(stored).isNotEmpty();
    }

    @Test
    @DisplayName("Viewing a QR code leaves an audit row, although the QR service is read-only")
    void qrViewIsAudited() {
        qrCodeService.generateQrCodePngForViewing(buyerId, ticketId);

        boolean recorded = auditLogRepository.findByActorId(buyerId, Pageable.unpaged()).stream()
                .anyMatch(a -> a.getAction() == AuditAction.QR_CODE_VIEWED
                        && ticketId.equals(a.getResourceId()));
        assertThat(recorded).isTrue();
    }

    @Test
    @DisplayName("Only security rows keep the client's address and browser")
    void onlySecurityRowsKeepAddress() {
        User actor = userRepository.findById(buyerId).orElseThrow();
        AuditLog saved = auditLogRepository.saveAndFlush(AuditLog.builder()
                .action(AuditAction.TICKET_PURCHASED).actor(actor).ipAddress("127.0.0.1").userAgent("test").build());

        AuditLog stored = auditLogRepository.findById(saved.getId()).orElseThrow();
        assertThat(stored.getIpAddress()).isNull();
        assertThat(stored.getUserAgent()).isNull();
        assertThat(stored.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("An audit row with an oversized address or user agent is saved, cut to the column size")
    void oversizedAuditValuesAreCut() {
        User actor = userRepository.findById(buyerId).orElseThrow();
        AuditLog saved = auditLogRepository.saveAndFlush(AuditLog.builder()
                .action(AuditAction.ROLE_ASSIGNED)
                .actor(actor)
                .ipAddress("1".repeat(300))
                .userAgent("u".repeat(600))
                .details("d".repeat(2000))
                .resourceType("r".repeat(100))
                .build());

        AuditLog stored = auditLogRepository.findById(saved.getId()).orElseThrow();
        assertThat(stored.getIpAddress()).hasSize(45);
        assertThat(stored.getUserAgent()).hasSize(255);
        assertThat(stored.getDetails()).hasSize(1000);
        assertThat(stored.getResourceType()).hasSize(50);
    }

    @Test
    @DisplayName("Organizer event list maps ticket types without a lazy loading error")
    void organizerEventListMaps() {
        var page = eventService.listEventsForOrganizer(organizerId, PageRequest.of(0, 10))
                .map(eventMapper::toListEventResponseDto);
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).getTicketTypes()).hasSize(1);
    }

    @Test
    @DisplayName("Published event detail maps ticket types without a lazy loading error")
    void publishedEventDetailMaps() {
        var dto = eventService.getPublishedEvent(eventId)
                .map(eventMapper::toGetPublishedEventDetailsResponseDto)
                .orElseThrow();
        assertThat(dto.getTicketTypes()).hasSize(1);
    }

    /** The event as the organizer's form would send it, with its one ticket type. */
    private UpdateEventRequest updateRequest(EventStatusEnum status, Integer maxCapacity, int typeQuantity) {
        Event current = eventRepository.findById(eventId).orElseThrow();
        UpdateEventRequest request = new UpdateEventRequest();
        request.setId(eventId);
        request.setName(current.getName());
        request.setVenue(current.getVenue());
        request.setStart(current.getStart());
        request.setEnd(current.getEnd());
        request.setStatus(status);
        request.setMaxCapacity(maxCapacity);
        request.setTicketTypes(List.of(new UpdateTicketTypeRequest(
                ticketTypeId, "General", new BigDecimal("50.00"), null, typeQuantity)));
        return request;
    }

    @Test
    @DisplayName("Cancelling an event emails buyers after the tickets are cancelled")
    void cancellationEmailsReachBuyers() {
        eventService.updateEventForOrganizer(organizerId, eventId,
                updateRequest(EventStatusEnum.CANCELLED, null, 100));

        verify(emailService, timeout(5000))
                .sendEventCancellationEmail(eq(buyerEmail), eq("buyer"), any());
        assertThat(ticketRepository.findById(ticketId).orElseThrow().getStatus())
                .isEqualTo(TicketStatusEnum.CANCELLED);
    }

    @Test
    @DisplayName("Saving an event without maxCapacity keeps the existing limit")
    void editKeepsCapacity() {
        eventService.updateEventForOrganizer(organizerId, eventId,
                updateRequest(EventStatusEnum.PUBLISHED, null, 100));

        assertThat(eventRepository.findById(eventId).orElseThrow().getMaxCapacity()).isEqualTo(500);
    }

    @Test
    @DisplayName("Editing an event can't set a ticket type's quantity below its sales")
    void editRejectsQuantityBelowSales() {
        assertThatThrownBy(() -> eventService.updateEventForOrganizer(organizerId, eventId,
                updateRequest(EventStatusEnum.PUBLISHED, null, 0)))
                .isInstanceOf(InvalidBusinessStateException.class)
                .hasMessageContaining("already sold");
    }

    private CreateDiscountRequestDto discountRequest(Boolean active) {
        CreateDiscountRequestDto request = new CreateDiscountRequestDto();
        request.setDiscountType(DiscountType.PERCENTAGE);
        request.setValue(new BigDecimal("10"));
        request.setValidFrom(Instant.now().plus(Duration.ofHours(1)));
        request.setValidTo(Instant.now().plus(Duration.ofDays(5)));
        request.setActive(active);
        return request;
    }

    @Test
    @DisplayName("An organizer can't reach another organizer's discounts through their own event")
    void discountsRequireTicketTypeOfOwnEvent() {
        Discount discount = discountService.createDiscount(organizerId, eventId, ticketTypeId, discountRequest(true));

        User otherOrganizer = saveUser("other-org");
        Event otherEvent = new Event();
        otherEvent.setName("Other " + UUID.randomUUID());
        otherEvent.setVenue("Elsewhere");
        otherEvent.setStatus(EventStatusEnum.DRAFT);
        otherEvent.setOrganizer(otherOrganizer);
        UUID otherEventId = eventRepository.save(otherEvent).getId();
        UUID otherId = otherOrganizer.getId();

        assertThatThrownBy(() -> discountService.listDiscounts(otherId, otherEventId, ticketTypeId))
                .isInstanceOf(TicketTypeNotFoundException.class);
        assertThatThrownBy(() -> discountService.getDiscount(otherId, otherEventId, ticketTypeId, discount.getId()))
                .isInstanceOf(TicketTypeNotFoundException.class);
        assertThatThrownBy(() -> discountService.deleteDiscount(otherId, otherEventId, ticketTypeId, discount.getId()))
                .isInstanceOf(TicketTypeNotFoundException.class);
        assertThatThrownBy(() -> discountService.updateDiscount(
                otherId, otherEventId, ticketTypeId, discount.getId(), discountRequest(true)))
                .isInstanceOf(TicketTypeNotFoundException.class);
    }

    @Test
    @DisplayName("Creating a second discount without 'active' is refused while one is active")
    void duplicateDiscountRefusedWhenActiveOmitted() {
        discountService.createDiscount(organizerId, eventId, ticketTypeId, discountRequest(null));

        assertThatThrownBy(() ->
                discountService.createDiscount(organizerId, eventId, ticketTypeId, discountRequest(null)))
                .isInstanceOf(DiscountAlreadyExistsException.class);
    }

    @Test
    @DisplayName("Two simultaneous scans of one ticket: exactly one succeeds")
    void concurrentScansAdmitOnce() throws Exception {
        when(keycloakAdminService.getUserRoles(organizerId)).thenReturn(List.of("ORGANIZER"));

        int scanners = 2;
        ExecutorService pool = Executors.newFixedThreadPool(scanners);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < scanners; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    ticketValidationService.validateTicketManually(organizerId, ticketId);
                    return true;
                } catch (InvalidBusinessStateException alreadyUsed) {
                    return false;
                }
            }));
        }
        start.countDown();
        int admitted = 0;
        for (Future<Boolean> result : results) {
            if (result.get(30, TimeUnit.SECONDS)) admitted++;
        }
        pool.shutdown();

        assertThat(admitted).isEqualTo(1);
        assertThat(ticketValidationRepository.findByTicketId(ticketId))
                .filteredOn(v -> v.getStatus() == TicketValidationStatusEnum.VALID)
                .hasSize(1);
    }

    @Test
    @DisplayName("Assigning staff is saved to the database")
    void staffAssignmentIsSaved() {
        when(keycloakAdminService.userHasRole(eq(staffId), any())).thenReturn(true);

        eventStaffService.assignStaffToEvent(organizerId, eventId, staffId);

        assertThat(eventRepository.isStaffMember(eventId, staffId)).isTrue();
        assertThat(eventStaffService.listEventStaff(organizerId, eventId))
                .anyMatch(s -> s.getUserId().equals(staffId));
    }
}
