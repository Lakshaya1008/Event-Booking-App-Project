package com.event.tickets.domain.entities;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Ticket type price")
class TicketTypePriceTest {

    @Test
    @DisplayName("is kept with the two decimals the database stores")
    void roundedToTwoDecimals() {
        TicketType ticketType = new TicketType();

        ticketType.setPrice(new BigDecimal("9.999"));

        assertThat(ticketType.getPrice()).isEqualTo(new BigDecimal("10.00"));
    }
}
