package com.event.tickets.integration;

import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.KeycloakOperationException;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.QrCodeService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The Phase 1 fixes seen from the outside: real HTTP requests through the real security filter
 * chain, UserAccessFilter, controllers, validation, services and an H2 database. Only Keycloak
 * (and email) are fakes. Phase1RegressionTest checks the same fixes by calling services directly.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Phase 1 fixes through the HTTP API")
class Phase1ApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTypeRepository ticketTypeRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private QrCodeService qrCodeService;
    @Autowired private com.event.tickets.repositories.TicketValidationRepository ticketValidationRepository;

    @MockitoBean private KeycloakAdminService keycloak;
    @MockitoBean private EmailService emailService;
    // counted in PostgreSQL, which this H2 test has not got (RateLimitPostgresTest covers it)
    @MockitoBean private com.event.tickets.config.SharedRateLimits sharedRateLimits;

    private User organizer;
    private User buyer;
    private Event event;
    private TicketType ticketType;

    @BeforeEach
    void setUp() {
        organizer = saveUser("org", ApprovalStatus.APPROVED);
        buyer = saveUser("buyer", ApprovalStatus.APPROVED);
        when(keycloak.userExists(any())).thenReturn(true);
        when(keycloak.getUserRoles(organizer.getId())).thenReturn(List.of("ORGANIZER"));
        when(keycloak.getUserRoles(buyer.getId())).thenReturn(List.of("ATTENDEE"));
        event = saveEvent(organizer);
        ticketType = saveTicketType(event, "General", "50.00", 100);
    }

    // ── fixtures ──────────────────────────────────────────────────────────────

    private User saveUser(String prefix, ApprovalStatus status) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setName(prefix);
        u.setEmail(prefix + "-" + UUID.randomUUID() + "@test.com");
        u.setApprovalStatus(status);
        return userRepository.save(u);
    }

    private Event saveEvent(User owner) {
        Event e = new Event();
        e.setName("Concert " + UUID.randomUUID());
        e.setVenue("Hall");
        e.setStatus(EventStatusEnum.PUBLISHED);
        e.setStart(Instant.now().plus(Duration.ofDays(10)));
        e.setEnd(Instant.now().plus(Duration.ofDays(11)));
        e.setOrganizer(owner);
        e.setMaxCapacity(500);
        return eventRepository.save(e);
    }

    private TicketType saveTicketType(Event e, String name, String price, int available) {
        TicketType t = new TicketType();
        t.setName(name);
        t.setPrice(new BigDecimal(price));
        t.setTotalAvailable(available);
        t.setEvent(e);
        return ticketTypeRepository.save(t);
    }

    private Ticket saveTicketFor(User owner) {
        Ticket t = new Ticket();
        t.setStatus(TicketStatusEnum.PURCHASED);
        t.setTicketType(ticketType);
        t.setPurchaser(owner);
        t.setOriginalPrice(ticketType.getPrice());
        t.setPricePaid(ticketType.getPrice());
        t = ticketRepository.save(t);
        qrCodeService.generateQrCode(t);
        return t;
    }

    private static RequestPostProcessor as(User user, String role) {
        return jwt().jwt(j -> j.subject(user.getId().toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private String purchaseUrl() {
        return "/api/v1/events/" + event.getId() + "/ticket-types/" + ticketType.getId() + "/tickets";
    }

    // ── purchase quantity (fix 11) ────────────────────────────────────────────

    @Test
    @DisplayName("purchase: null, 0, 11 and negative quantity are 400 and no ticket is created")
    void purchaseRejectsBadQuantity() throws Exception {
        long before = ticketRepository.count();
        for (String body : new String[] {"{\"quantity\":null}", "{\"quantity\":0}", "{\"quantity\":11}", "{\"quantity\":-3}"}) {
            mvc.perform(post(purchaseUrl()).with(as(buyer, "ATTENDEE")).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        assertThat(ticketRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("purchase: quantity 2 creates 2 tickets; omitting quantity creates 1")
    void purchaseCreatesTickets() throws Exception {
        mvc.perform(post(purchaseUrl()).with(as(buyer, "ATTENDEE")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(post(purchaseUrl()).with(as(buyer, "ATTENDEE")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(1));
    }

    // ── identity provider outage (fix 10) ─────────────────────────────────────

    @Test
    @DisplayName("Keycloak down: authenticated requests get 503, not 401")
    void keycloakDownIs503() throws Exception {
        when(keycloak.userExists(buyer.getId())).thenThrow(new KeycloakOperationException("down"));
        mvc.perform(get("/api/v1/tickets").with(as(buyer, "ATTENDEE"))).andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("a user really missing in Keycloak still gets 401")
    void missingInKeycloakIs401() throws Exception {
        when(keycloak.userExists(buyer.getId())).thenReturn(false);
        mvc.perform(get("/api/v1/tickets").with(as(buyer, "ATTENDEE"))).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a PENDING user is refused with 403 on a normal endpoint")
    void pendingUserIs403() throws Exception {
        User pending = saveUser("pending", ApprovalStatus.PENDING);
        mvc.perform(get("/api/v1/tickets").with(as(pending, "ORGANIZER"))).andExpect(status().isForbidden());
    }

    // ── QR access (fixes 2, 3) ────────────────────────────────────────────────

    @Test
    @DisplayName("the buyer can view their QR code")
    void buyerViewsQr() throws Exception {
        Ticket ticket = saveTicketFor(buyer);
        mvc.perform(get("/api/v1/tickets/" + ticket.getId() + "/qr-codes/view").with(as(buyer, "ATTENDEE")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.IMAGE_PNG));
    }

    @Test
    @DisplayName("the organizer of the event can view the QR code of a ticket for it")
    void organizerViewsQr() throws Exception {
        Ticket ticket = saveTicketFor(buyer);
        mvc.perform(get("/api/v1/tickets/" + ticket.getId() + "/qr-codes/view").with(as(organizer, "ORGANIZER")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.IMAGE_PNG));
    }

    @Test
    @DisplayName("another organizer cannot view it")
    void otherOrganizerCannotViewQr() throws Exception {
        Ticket ticket = saveTicketFor(buyer);
        User other = saveUser("other-org", ApprovalStatus.APPROVED);
        when(keycloak.getUserRoles(other.getId())).thenReturn(List.of("ORGANIZER"));
        int status = mvc.perform(get("/api/v1/tickets/" + ticket.getId() + "/qr-codes/view").with(as(other, "ORGANIZER")))
                .andReturn().getResponse().getStatus();
        assertThat(status).isIn(403, 404);
    }

    @Test
    @DisplayName("My Tickets lists the buyer's tickets (used to fail with a lazy loading error)")
    void myTicketsList() throws Exception {
        saveTicketFor(buyer);
        mvc.perform(get("/api/v1/tickets").with(as(buyer, "ATTENDEE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    // ── discounts (fix 8) ─────────────────────────────────────────────────────

    private String discountBody() {
        return "{\"discountType\":\"PERCENTAGE\",\"value\":10,\"validFrom\":\"" + Instant.now().plus(Duration.ofHours(1))
                + "\",\"validTo\":\"" + Instant.now().plus(Duration.ofDays(5)) + "\"}";
    }

    @Test
    @DisplayName("another organizer cannot create or read a discount through their own event's URL")
    void discountCrossOrganizer() throws Exception {
        User other = saveUser("other-org", ApprovalStatus.APPROVED);
        when(keycloak.getUserRoles(other.getId())).thenReturn(List.of("ORGANIZER"));
        Event otherEvent = saveEvent(other);
        String url = "/api/v1/events/" + otherEvent.getId() + "/ticket-types/" + ticketType.getId() + "/discounts";

        mvc.perform(post(url).with(as(other, "ORGANIZER")).contentType(MediaType.APPLICATION_JSON).content(discountBody()))
                .andExpect(status().isNotFound());
        mvc.perform(get(url).with(as(other, "ORGANIZER"))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a discount on a free ticket type is refused, and a second active discount is refused")
    void discountRules() throws Exception {
        TicketType free = saveTicketType(event, "Free", "0.00", 10);
        String freeUrl = "/api/v1/events/" + event.getId() + "/ticket-types/" + free.getId() + "/discounts";
        int freeStatus = mvc.perform(post(freeUrl).with(as(organizer, "ORGANIZER")).contentType(MediaType.APPLICATION_JSON)
                .content(discountBody())).andReturn().getResponse().getStatus();
        assertThat(freeStatus).isBetween(400, 422);

        String url = "/api/v1/events/" + event.getId() + "/ticket-types/" + ticketType.getId() + "/discounts";
        mvc.perform(post(url).with(as(organizer, "ORGANIZER")).contentType(MediaType.APPLICATION_JSON).content(discountBody()))
                .andExpect(status().isCreated());
        int second = mvc.perform(post(url).with(as(organizer, "ORGANIZER")).contentType(MediaType.APPLICATION_JSON)
                .content(discountBody())).andReturn().getResponse().getStatus();
        assertThat(second).isEqualTo(409);
    }

    // ── door scans (fix 9) ────────────────────────────────────────────────────

    @Test
    @DisplayName("scan: the first scan admits (VALID), the second is refused with 409 and nothing more is stored")
    void doubleScan() throws Exception {
        Ticket ticket = saveTicketFor(buyer);
        String body = "{\"id\":\"" + ticket.getId() + "\",\"method\":\"MANUAL\"}";

        mvc.perform(post("/api/v1/ticket-validations").with(as(organizer, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VALID"));
        mvc.perform(post("/api/v1/ticket-validations").with(as(organizer, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        assertThat(ticketValidationRepository.findByTicketId(ticket.getId()))
                .extracting(v -> v.getStatus().name()).containsExactly("VALID");
    }

    // ── event edit (fix 6) ────────────────────────────────────────────────────

    @Test
    @DisplayName("editing an event without maxCapacity keeps the capacity")
    void editKeepsCapacity() throws Exception {
        String body = "{\"name\":\"Renamed\",\"venue\":\"Hall\",\"status\":\"PUBLISHED\",\"start\":\"" + event.getStart() + "\",\"ticketTypes\":[{\"id\":\""
                + ticketType.getId() + "\",\"name\":\"General\",\"price\":50.00,\"totalAvailable\":100}]}";
        mvc.perform(put("/api/v1/events/" + event.getId()).with(as(organizer, "ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        assertThat(eventRepository.findById(event.getId()).orElseThrow().getMaxCapacity()).isEqualTo(500);
    }

    @Test
    @DisplayName("editing a ticket type's quantity below what is sold is refused")
    void editQuantityBelowSales() throws Exception {
        saveTicketFor(buyer);
        saveTicketFor(buyer);
        String body = "{\"name\":\"Concert\",\"venue\":\"Hall\",\"status\":\"PUBLISHED\",\"start\":\"" + event.getStart() + "\",\"ticketTypes\":[{\"id\":\""
                + ticketType.getId() + "\",\"name\":\"General\",\"price\":50.00,\"totalAvailable\":1}]}";
        int code = mvc.perform(put("/api/v1/events/" + event.getId()).with(as(organizer, "ORGANIZER"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
        assertThat(code).isBetween(400, 422);
        assertThat(ticketTypeRepository.findById(ticketType.getId()).orElseThrow().getTotalAvailable()).isEqualTo(100);
    }

    // ── account that exists only in Keycloak ──────────────────────────────────

    @Test
    @DisplayName("a Keycloak-only account can link itself with its own token, and only through claim-account")
    void claimAccount() throws Exception {
        java.util.UUID id = java.util.UUID.randomUUID();
        when(keycloak.userExists(id)).thenReturn(true);
        when(keycloak.getUserRoles(id)).thenReturn(java.util.List.of("ATTENDEE"));
        RequestPostProcessor token = jwt().jwt(j -> j.subject(id.toString())
                .claim("email", "Console.User@Example.com").claim("name", "Console User"))
                .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"));

        mvc.perform(get("/api/v1/tickets").with(token)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/claim-account").with(token)).andExpect(status().isOk());

        User created = userRepository.findById(id).orElseThrow();
        assertThat(created.getEmail()).isEqualTo("console.user@example.com");
        assertThat(created.getApprovalStatus()).isEqualTo(ApprovalStatus.APPROVED);
        mvc.perform(get("/api/v1/tickets").with(token)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("claim-account without a token is refused")
    void claimAccountNeedsToken() throws Exception {
        mvc.perform(post("/api/v1/auth/claim-account")).andExpect(status().isUnauthorized());
    }
}
