package com.event.tickets.exceptions;

public class TicketsSoldOutException extends EventTicketException {

  /** Says how many are left when some are, so asking for too many doesn't read as "sold out". */
  public static TicketsSoldOutException left(int left) {
    if (left <= 0) {
      return new TicketsSoldOutException();
    }
    return new TicketsSoldOutException(
        left == 1 ? "Only 1 ticket is left." : "Only " + left + " tickets are left.");
  }

  public TicketsSoldOutException() {
  }

  public TicketsSoldOutException(String message) {
    super(message);
  }

  public TicketsSoldOutException(String message, Throwable cause) {
    super(message, cause);
  }

  public TicketsSoldOutException(Throwable cause) {
    super(cause);
  }

  public TicketsSoldOutException(String message, Throwable cause, boolean enableSuppression,
      boolean writableStackTrace) {
    super(message, cause, enableSuppression, writableStackTrace);
  }
}
