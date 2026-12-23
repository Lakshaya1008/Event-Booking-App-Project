package com.event.tickets.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Times in messages")
class IndiaTimeTest {

    @Test
    @DisplayName("read as India time, also across midnight")
    void format() {
        assertThat(IndiaTime.format(Instant.parse("2027-03-10T20:00:00Z")))
                .isEqualTo("11 Mar 2027, 1:30 AM India time");
    }
}
