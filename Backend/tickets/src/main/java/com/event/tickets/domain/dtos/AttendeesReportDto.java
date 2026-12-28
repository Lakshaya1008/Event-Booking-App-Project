package com.event.tickets.domain.dtos;

import java.time.Instant;
import java.util.List;

/** Everyone holding a ticket for one event. */
public record AttendeesReportDto(String eventName, int totalAttendees, List<Attendee> attendees) {

    public record Attendee(
            String attendeeName,
            String attendeeEmail,
            String ticketType,
            String ticketStatus,
            Instant purchaseDate,
            int validationCount) {
    }
}
