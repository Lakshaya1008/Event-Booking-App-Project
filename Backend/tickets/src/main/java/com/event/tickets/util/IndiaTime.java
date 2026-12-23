package com.event.tickets.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How a moment reads in messages and reports. Events are in India until they carry their own time zone. */
public final class IndiaTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a 'India time'", Locale.ENGLISH).withZone(ZONE);

    private IndiaTime() {
    }

    public static String format(Instant moment) {
        return FORMAT.format(moment);
    }
}
