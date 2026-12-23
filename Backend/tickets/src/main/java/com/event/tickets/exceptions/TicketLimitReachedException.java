package com.event.tickets.exceptions;

public class TicketLimitReachedException extends InvalidBusinessStateException {
    public TicketLimitReachedException(int limit, int held) {
        super("You can buy up to " + limit + " tickets of this type, and you have " + held + ".");
    }
}
