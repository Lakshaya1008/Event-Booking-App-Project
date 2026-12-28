package com.event.tickets.services;

/** The emails the app sends. A lower priority is sent first: tickets before bulk sends. */
public enum EmailType {
    TICKET_CONFIRMATION(0),
    REGISTRATION(1),
    ACCOUNT_APPROVED(1),
    ACCOUNT_REJECTED(1),
    STAFF_ASSIGNED(1),
    EVENT_CANCELLED(2);

    private final int priority;

    EmailType(int priority) {
        this.priority = priority;
    }

    public int priority() {
        return priority;
    }
}
