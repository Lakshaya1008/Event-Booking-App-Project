package com.event.tickets.integration;

import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.QrCode;
import com.event.tickets.domain.entities.QrCodeStatusEnum;
import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.TicketValidationStatusEnum;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.exceptions.TicketsSoldOutException;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.QrCodeRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.repositories.TicketValidationRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.QrCodeService;
import com.event.tickets.services.TicketTypeService;
import com.event.tickets.services.TicketValidationService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Concurrency tests on real PostgreSQL. Every call goes through the real service with its own
 * transaction, from its own thread, all released at the same instant.
 */
@DisplayName("Concurrency on real PostgreSQL")
class ConcurrencyPostgresTest extends PostgresIntegrationTest {

    private static final String OK = "OK";
    private static final String SOLD_OUT = "SOLD_OUT";
    private static final String NOT_ADMITTED = "NOT_ADMITTED";

    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTypeRepository ticketTypeRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private QrCodeRepository qrCodeRepository;
    @Autowired private TicketValidationRepository ticketValidationRepository;
    @Autowired private TicketTypeService ticketTypeService;
    @Autowired private TicketValidationService ticketValidationService;
    @Autowired private QrCodeService qrCodeService;
    @Autowired private com.event.tickets.repositories.AuditLogRepository auditLogRepository;
    @Autowired private com.event.tickets.services.AuditLogService auditLogService;

    @Autowired private com.event.tickets.mappers.EventMapper eventMapper;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    private User organizer;

    @BeforeEach
    void setUp() {
        organizer = saveUser("org");
        when(keycloakAdminService.getUserRoles(organizer.getId())).thenReturn(List.of("ORGANIZER"));
    }

    // ── fixtures ──────────────────────────────────────────────────────────────

    private User saveUser(String prefix) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setName(prefix);
        user.setEmail(prefix + "-" + UUID.randomUUID() + "@test.com");
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        return userRepository.save(user);
    }

    private List<User> saveBuyers(int count) {
        List<User> buyers = new ArrayList<>();
        for (int i = 0; i < count; i++) buyers.add(saveUser("buyer"));
        return buyers;
    }

    private Event publishedEvent(int maxCapacity) {
        Event event = new Event();
        event.setName("Concert " + UUID.randomUUID());
        event.setVenue("Hall");
        event.setStatus(EventStatusEnum.PUBLISHED);
        event.setStart(Instant.now().plus(Duration.ofDays(10)));
        event.setEnd(Instant.now().plus(Duration.ofDays(11)));
        event.setOrganizer(organizer);
        event.setMaxCapacity(maxCapacity);
        return eventRepository.save(event);
    }

    private TicketType ticketType(Event event, String name, int totalAvailable) {
        TicketType type = new TicketType();
        type.setName(name);
        type.setPrice(new BigDecimal("50.00"));
        type.setTotalAvailable(totalAvailable);
        type.setEvent(event);
        return ticketTypeRepository.save(type);
    }

    private Ticket purchasedTicket(TicketType type, User buyer) {
        Ticket ticket = new Ticket();
        ticket.setStatus(TicketStatusEnum.PURCHASED);
        ticket.setTicketType(type);
        ticket.setPurchaser(buyer);
        ticket.setOriginalPrice(type.getPrice());
        ticket.setPricePaid(type.getPrice());
        ticket = ticketRepository.save(ticket);
        qrCodeService.generateQrCode(ticket);
        return ticket;
    }

    /** Runs n tasks on n threads, released together. Returns one outcome label per task. */
    private List<String> runTogether(int n, IntFunction<Callable<String>> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Callable<String> work = task.apply(i);
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return work.call();
            }));
        }
        assertThat(ready.await(60, TimeUnit.SECONDS)).as("all threads started").isTrue();
        go.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> f : futures) outcomes.add(f.get(180, TimeUnit.SECONDS));
        pool.shutdown();
        return outcomes;
    }

    private Callable<String> purchase(User buyer, Event event, TicketType type, int quantity) {
        return () -> {
            try {
                ticketTypeService.purchaseTickets(buyer.getId(), event.getId(), type.getId(), quantity);
                return OK;
            } catch (TicketsSoldOutException e) {
                return SOLD_OUT;
            } catch (Exception e) {
                return "UNEXPECTED " + e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        };
    }

    private static long count(List<String> outcomes, String label) {
        return outcomes.stream().filter(label::equals).count();
    }

    private static List<String> unexpected(List<String> outcomes) {
        return outcomes.stream().filter(o -> o.startsWith("UNEXPECTED")).toList();
    }

    // ── sales closing ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("no sales end, event already started: sales are closed and nothing is sold")
    void noSalesEndClosesAtEventStart() {
        Event event = publishedEvent(10);
        event.setStart(Instant.now().minus(Duration.ofHours(1)));
        assertSalesClosed(eventRepository.save(event));
    }

    @Test
    @DisplayName("no sales end and no start: there is no closing time, so nothing is sold")
    void noDatesAtAllSellsNothing() {
        Event event = publishedEvent(10);
        event.setStart(null);
        event.setEnd(null);
        assertSalesClosed(eventRepository.save(event));
    }

    @Test
    @DisplayName("no sales end, event still ahead: tickets are sold")
    void noSalesEndStaysOpenBeforeStart() {
        Event event = publishedEvent(10);
        TicketType type = ticketType(event, "General", 10);

        assertThat(ticketTypeService.purchaseTickets(saveUser("buyer").getId(), event.getId(), type.getId(), 1))
                .hasSize(1);
        assertThat(salesOpen(event)).isTrue();
    }

    private void assertSalesClosed(Event event) {
        TicketType type = ticketType(event, "General", 10);
        User buyer = saveUser("buyer");

        assertThatThrownBy(() -> ticketTypeService.purchaseTickets(buyer.getId(), event.getId(), type.getId(), 1))
                .isInstanceOf(InvalidBusinessStateException.class)
                .hasMessageContaining("Sales have closed");
        assertThat(ticketRepository.countByTicketTypeIdAndPurchaserId(type.getId(), buyer.getId())).isZero();
        assertThat(salesOpen(event)).isFalse();
    }

    private boolean salesOpen(Event event) {
        var dto = new com.event.tickets.domain.dtos.ListPublishedEventResponseDto();
        eventMapper.computeSalesOpenForList(event, dto);
        return dto.isSalesOpen();
    }

    // ── purchases ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("500 buyers compete for 100 seats: exactly 100 get a ticket, nobody oversells")
    void fiveHundredBuyersForHundredSeats() throws Exception {
        Event event = publishedEvent(500);
        TicketType type = ticketType(event, "General", 100);
        List<User> buyers = saveBuyers(500);

        List<String> outcomes = runTogether(500, i -> purchase(buyers.get(i), event, type, 1));

        assertThat(unexpected(outcomes)).as("unexpected failures").isEmpty();
        assertThat(count(outcomes, OK)).as("buyers who got a ticket").isEqualTo(100);
        assertThat(count(outcomes, SOLD_OUT)).as("buyers told sold out").isEqualTo(400);

        int stored = ticketRepository.countActiveByTicketTypeId(type.getId(), TicketStatusEnum.CANCELLED);
        assertThat(stored).as("tickets stored in the database").isEqualTo(100);

        long buyersWithTicket = buyers.stream()
                .filter(b -> ticketRepository.countByTicketTypeIdAndPurchaserId(type.getId(), b.getId()) > 0)
                .count();
        assertThat(buyersWithTicket).as("distinct buyers holding a ticket").isEqualTo(100);

        // Every attempt is in the audit log: the 100 purchases and the 400 sold-out refusals.
        assertThat(auditLogService.awaitPendingWrites(java.time.Duration.ofSeconds(30))).isTrue();
        var rows = auditLogRepository.findAll().stream()
                .filter(a -> a.getEvent() != null && event.getId().equals(a.getEvent().getId())).toList();
        assertThat(rows.stream().filter(a -> a.getAction() == com.event.tickets.domain.entities.AuditAction.TICKET_PURCHASED).count())
                .as("TICKET_PURCHASED audit rows").isEqualTo(100);
        assertThat(rows.stream().filter(a -> a.getAction() == com.event.tickets.domain.entities.AuditAction.TICKET_PURCHASE_FAILED).count())
                .as("TICKET_PURCHASE_FAILED audit rows").isEqualTo(400);
    }

    @Test
    @DisplayName("300 buyers asking for 1 to 3 tickets each never exceed 100 seats")
    void mixedQuantitiesNeverOversell() throws Exception {
        Event event = publishedEvent(500);
        TicketType type = ticketType(event, "General", 100);
        List<User> buyers = saveBuyers(300);
        int[] wanted = new int[300];
        for (int i = 0; i < 300; i++) wanted[i] = 1 + (i % 3);

        List<String> outcomes = runTogether(300, i -> purchase(buyers.get(i), event, type, wanted[i]));

        assertThat(unexpected(outcomes)).as("unexpected failures").isEmpty();
        int soldByReceipts = 0;
        for (int i = 0; i < 300; i++) if (OK.equals(outcomes.get(i))) soldByReceipts += wanted[i];
        int stored = ticketRepository.countActiveByTicketTypeId(type.getId(), TicketStatusEnum.CANCELLED);

        assertThat(stored).as("stored tickets never exceed seats").isLessThanOrEqualTo(100);
        assertThat(stored).as("stored tickets equal what buyers were told they bought")
                .isEqualTo(soldByReceipts);
        assertThat(stored).as("seats are not left empty while buyers are turned away")
                .isGreaterThanOrEqualTo(98);
    }

    @Test
    @DisplayName("venue capacity of 100 holds across two ticket types of 100 each")
    void eventCapacityHoldsAcrossTicketTypes() throws Exception {
        Event event = publishedEvent(100);
        TicketType general = ticketType(event, "General", 100);
        TicketType vip = ticketType(event, "VIP", 100);
        List<User> buyers = saveBuyers(400);

        List<String> outcomes = runTogether(400,
                i -> purchase(buyers.get(i), event, i % 2 == 0 ? general : vip, 1));

        assertThat(unexpected(outcomes)).as("unexpected failures").isEmpty();
        assertThat(count(outcomes, OK)).isEqualTo(100);
        int inEvent = ticketRepository.countActiveTicketsByEventId(event.getId(), TicketStatusEnum.CANCELLED);
        assertThat(inEvent).as("tickets for the whole event").isEqualTo(100);
    }

    // ── door scans ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("20 simultaneous manual scans of one ticket: exactly one is admitted")
    void manualScansAdmitOnce() throws Exception {
        Event event = publishedEvent(10);
        TicketType type = ticketType(event, "General", 5);
        Ticket ticket = purchasedTicket(type, saveUser("holder"));

        List<String> outcomes = runTogether(20, i -> () -> {
            try {
                ticketValidationService.validateTicketManually(organizer.getId(), ticket.getId());
                return OK;
            } catch (InvalidBusinessStateException alreadyUsed) {
                return NOT_ADMITTED;
            } catch (Exception e) {
                return "UNEXPECTED " + e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        });

        assertThat(unexpected(outcomes)).isEmpty();
        assertThat(count(outcomes, OK)).as("admitted").isEqualTo(1);
        assertThat(count(outcomes, NOT_ADMITTED)).as("refused").isEqualTo(19);
        assertThat(ticketValidationRepository.findByTicketId(ticket.getId()))
                .filteredOn(v -> v.getStatus() == TicketValidationStatusEnum.VALID)
                .as("VALID scan records").hasSize(1);
    }

    @Test
    @DisplayName("20 simultaneous QR scans of one ticket: exactly one is admitted")
    void qrScansAdmitOnce() throws Exception {
        Event event = publishedEvent(10);
        TicketType type = ticketType(event, "General", 5);
        Ticket ticket = purchasedTicket(type, saveUser("holder"));
        QrCode qr = qrCodeRepository.findByTicketIdAndStatus(ticket.getId(), QrCodeStatusEnum.ACTIVE)
                .orElseThrow();

        List<String> outcomes = runTogether(20, i -> () -> {
            try {
                ticketValidationService.validateTicketByQrCode(organizer.getId(), qr.getId());
                return OK;
            } catch (InvalidBusinessStateException alreadyUsed) {
                return NOT_ADMITTED;
            } catch (Exception e) {
                return "UNEXPECTED " + e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        });

        assertThat(unexpected(outcomes)).isEmpty();
        assertThat(count(outcomes, OK)).as("admitted").isEqualTo(1);
        assertThat(ticketValidationRepository.findByTicketId(ticket.getId()))
                .filteredOn(v -> v.getStatus() == TicketValidationStatusEnum.VALID)
                .as("VALID scan records").hasSize(1);
    }
}
