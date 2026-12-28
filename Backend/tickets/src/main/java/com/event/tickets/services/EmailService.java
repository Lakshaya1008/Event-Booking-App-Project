package com.event.tickets.services;

import com.event.tickets.domain.entities.Event;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.domain.entities.User;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Puts emails in the outbox. Each method must be called inside the transaction of the change the email
 * is about, so both are saved or neither is. EmailSender delivers them afterwards.
 */
public interface EmailService {

    void queueRegistration(User user, boolean requiresApproval);

    void queueApproval(User user);

    void queueRejection(User user, String reason);

    void queueTicketConfirmation(User buyer, TicketType ticketType, int quantity, BigDecimal paid,
                                 UUID firstTicketId);

    void queueEventCancelled(Event event, UUID userId, String email, String name);

    void queueStaffAssigned(User user, Event event);
}
