package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.dtos.CreateDiscountRequestDto;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Discount;
import com.event.tickets.domain.entities.DiscountType;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.DiscountAlreadyExistsException;
import com.event.tickets.repositories.DiscountRepository;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.DiscountService;
import com.event.tickets.services.KeycloakAdminService;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DisplayName("Discounts on real PostgreSQL")
class DiscountPostgresTest extends PostgresIntegrationTest {

    private static final int AT_ONCE = 8;

    @Autowired private DiscountService discountService;
    @Autowired private DiscountRepository discountRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTypeRepository ticketTypeRepository;

    @MockitoBean private KeycloakAdminService keycloakAdminService;

    private User organizer;
    private Event event;
    private TicketType type;

    @BeforeEach
    void setUp() {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setName("owner");
        u.setEmail("owner-" + UUID.randomUUID() + "@test.com");
        u.setApprovalStatus(ApprovalStatus.APPROVED);
        organizer = userRepository.save(u);
        when(keycloakAdminService.getUserRoles(organizer.getId())).thenReturn(List.of("ORGANIZER"));

        Event e = new Event();
        e.setName("Sale night");
        e.setVenue("Hall");
        e.setStatus(EventStatusEnum.PUBLISHED);
        e.setOrganizer(organizer);
        event = eventRepository.save(e);

        TicketType t = new TicketType();
        t.setName("Entry");
        t.setPrice(BigDecimal.TEN);
        t.setEvent(event);
        type = ticketTypeRepository.save(t);
    }

    @Test
    @DisplayName("creating discounts at the same moment leaves only one active")
    void concurrentCreates() throws Exception {
        runTogether(i -> discountService.createDiscount(
                organizer.getId(), event.getId(), type.getId(), request(true)));

        assertThat(activeDiscounts()).isEqualTo(1);
    }

    @Test
    @DisplayName("switching discounts on at the same moment leaves only one active")
    void concurrentActivations() throws Exception {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < AT_ONCE; i++) {
            ids.add(discountService.createDiscount(
                    organizer.getId(), event.getId(), type.getId(), request(false)).getId());
        }

        runTogether(i -> discountService.updateDiscount(
                organizer.getId(), event.getId(), type.getId(), ids.get(i), request(true)));

        assertThat(activeDiscounts()).isEqualTo(1);
    }

    private long activeDiscounts() {
        return discountRepository.findAll().stream()
                .filter(d -> d.getTicketType().getId().equals(type.getId()))
                .filter(Discount::isActive)
                .count();
    }

    private static CreateDiscountRequestDto request(boolean active) {
        return CreateDiscountRequestDto.builder()
                .discountType(DiscountType.PERCENTAGE)
                .value(BigDecimal.TEN)
                .validFrom(Instant.now().plus(Duration.ofHours(1)))
                .validTo(Instant.now().plus(Duration.ofDays(2)))
                .active(active)
                .build();
    }

    /** Releases all calls together. Only "already has an active discount" is an accepted refusal. */
    private void runTogether(IntConsumer call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(AT_ONCE);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < AT_ONCE; i++) {
            int n = i;
            futures.add(pool.submit(() -> {
                go.await();
                try {
                    call.accept(n);
                } catch (DiscountAlreadyExistsException expected) {
                    // the others lose the race
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();
    }
}
