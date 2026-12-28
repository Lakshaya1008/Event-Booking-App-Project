package com.event.tickets.services.impl;

import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.User;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.EmailType;
import com.event.tickets.util.IndiaTime;
import com.event.tickets.util.RequestIds;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class EmailServiceImpl implements EmailService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate db;
    private final EntityManager entityManager;

    @Override
    public void queueRegistration(User user, boolean requiresApproval) {
        queue(EmailType.REGISTRATION, user.getId(), user.getEmail(), user.getName(), user.getId().toString(),
                Map.of("pendingApproval", String.valueOf(requiresApproval)));
    }

    @Override
    public void queueApproval(User user) {
        queue(EmailType.ACCOUNT_APPROVED, user.getId(), user.getEmail(), user.getName(), user.getId().toString(),
                Map.of());
    }

    @Override
    public void queueRejection(User user, String reason) {
        queue(EmailType.ACCOUNT_REJECTED, user.getId(), user.getEmail(), user.getName(), user.getId().toString(),
                reason == null ? Map.of() : Map.of("reason", reason));
    }

    @Override
    public void queueTicketConfirmation(User buyer, TicketType ticketType, int quantity, BigDecimal paid,
                                        UUID firstTicketId) {
        Map<String, String> data = eventData(ticketType.getEvent());
        data.put("ticketType", ticketType.getName());
        data.put("quantity", String.valueOf(quantity));
        data.put("paid", paid.toPlainString());
        data.put("reference", firstTicketId.toString());
        queue(EmailType.TICKET_CONFIRMATION, buyer.getId(), buyer.getEmail(), buyer.getName(),
                firstTicketId.toString(), data);
    }

    @Override
    public void queueEventCancelled(Event event, UUID userId, String email, String name) {
        queue(EmailType.EVENT_CANCELLED, userId, email, name, event.getId() + ":" + userId, eventData(event));
    }

    @Override
    public void queueStaffAssigned(User user, Event event) {
        // a new key each time: someone removed and assigned again is told again
        queue(EmailType.STAFF_ASSIGNED, user.getId(), user.getEmail(), user.getName(),
                event.getId() + ":" + user.getId() + ":" + UUID.randomUUID(), eventData(event));
    }

    private Map<String, String> eventData(Event event) {
        Map<String, String> data = new HashMap<>();
        data.put("event", event.getName());
        if (event.getStart() != null) {
            data.put("date", IndiaTime.day(event.getStart()));
            data.put("time", IndiaTime.clock(event.getStart()));
        }
        if (event.getVenue() != null) {
            data.put("venue", event.getVenue());
        }
        return data;
    }

    private void queue(EmailType type, UUID userId, String email, String name, String target,
                       Map<String, String> details) {
        Map<String, String> data = new HashMap<>(details);
        data.put("name", name == null || name.isBlank() ? "there" : name.trim().split("\\s+")[0]);
        // the row refers to the user, who may still be waiting to be written
        entityManager.flush();
        db.update("""
                insert into email_outbox (id, type, recipient_email, recipient_user_id, delivery_key, payload,
                                          priority, request_id)
                values (?, ?, ?, ?, ?, cast(? as jsonb), ?, ?)
                on conflict (delivery_key) do nothing""",
                UUID.randomUUID(), type.name(), email, userId, type.name() + ":" + target,
                JSON.writeValueAsString(data), type.priority(), MDC.get(RequestIds.LOG_KEY));
    }
}
