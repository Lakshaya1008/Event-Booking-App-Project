package com.event.tickets.exceptions;

public class TicketAlreadyUsedException extends InvalidBusinessStateException {
    public TicketAlreadyUsedException() {
        super(ErrorCode.TICKET_ALREADY_USED.message());
    }
}
