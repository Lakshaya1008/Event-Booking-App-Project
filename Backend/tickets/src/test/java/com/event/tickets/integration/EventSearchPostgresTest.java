package com.event.tickets.integration;

import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.EventStatusEnum;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.InvalidInputException;
import com.event.tickets.repositories.EventRepository;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.EventService;
import com.event.tickets.services.KeycloakAdminService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The search is a native PostgreSQL query, so H2 cannot run it. */
@DisplayName("Published event search on real PostgreSQL")
class EventSearchPostgresTest extends PostgresIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private EventService eventService;

    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    private User organizer;
    private String word;

    @BeforeEach
    void setUp() {
        word = "w" + UUID.randomUUID().toString().replace("-", "");
        organizer = new User();
        organizer.setId(UUID.randomUUID());
        organizer.setName("org");
        organizer.setEmail(word + "@test.com");
        organizer.setApprovalStatus(ApprovalStatus.APPROVED);
        organizer = userRepository.save(organizer);

        // Names and start dates are in opposite order, so sorting by the wrong one is noticed.
        saveEvent("B late", 20, EventStatusEnum.PUBLISHED);
        saveEvent("C early", 5, EventStatusEnum.PUBLISHED);
        saveEvent("A latest", 30, EventStatusEnum.PUBLISHED);
        saveEvent("D draft", 1, EventStatusEnum.DRAFT);
    }

    private void saveEvent(String name, int startsInDays, EventStatusEnum status) {
        Event event = new Event();
        event.setName(name + " " + word);
        event.setVenue("Hall");
        event.setStatus(status);
        event.setStart(Instant.now().plus(Duration.ofDays(startsInDays)));
        event.setEnd(Instant.now().plus(Duration.ofDays(startsInDays + 1)));
        event.setOrganizer(organizer);
        eventRepository.save(event);
    }

    private List<String> search(Sort sort) {
        return eventService.searchPublishedEvents(word, PageRequest.of(0, 8, sort))
                .map(event -> event.getName().replace(" " + word, ""))
                .getContent();
    }

    @Test
    @DisplayName("sorts by start date, the order the home page asks for")
    void sortsByStart() {
        assertThat(search(Sort.by("start"))).containsExactly("C early", "B late", "A latest");
        assertThat(search(Sort.by("start").descending())).containsExactly("A latest", "B late", "C early");
    }

    @Test
    @DisplayName("still sorts by name")
    void sortsByName() {
        assertThat(search(Sort.by("name"))).containsExactly("A latest", "B late", "C early");
    }

    @Test
    @DisplayName("refuses a field that is not in the list, instead of quietly sorting by date")
    void unknownSortIsRefused() {
        assertThatThrownBy(() -> search(Sort.by("nonsense"))).isInstanceOf(InvalidInputException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "createdAt", "name", "venue", "start", "end", "salesStart", "salesEnd"})
    @DisplayName("every field the events list allows also works in the search")
    void everyAllowedFieldWorks(String field) {
        assertThat(search(Sort.by(field))).hasSize(3);
    }

    @Test
    @DisplayName("works without a sort")
    void unsorted() {
        assertThat(search(Sort.unsorted())).containsExactlyInAnyOrder("A latest", "B late", "C early");
    }
}
