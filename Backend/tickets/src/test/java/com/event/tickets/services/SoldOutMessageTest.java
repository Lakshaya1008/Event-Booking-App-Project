package com.event.tickets.services;

import static org.assertj.core.api.Assertions.assertThat;

import com.event.tickets.domain.dtos.ErrorDto;
import com.event.tickets.exceptions.ErrorCode;
import com.event.tickets.exceptions.TicketsSoldOutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Asking for more tickets than there are")
class SoldOutMessageTest {

    @ParameterizedTest
    @CsvSource({"7, Only 7 tickets are left.", "1, Only 1 ticket is left.",
            "0, These tickets are sold out.", "-2, These tickets are sold out."})
    @DisplayName("says how many are left, and sold out only when none are")
    void message(int left, String expected) {
        String message = TicketsSoldOutException.left(left).getMessage();
        assertThat(ErrorDto.of(ErrorCode.SOLD_OUT, message, null).message()).isEqualTo(expected);
    }
}
