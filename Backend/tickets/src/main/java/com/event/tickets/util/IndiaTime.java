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

    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH).withZone(ZONE);
    private static final DateTimeFormatter CLOCK =
            DateTimeFormatter.ofPattern("h:mm a 'IST'", Locale.ENGLISH).withZone(ZONE);

    private IndiaTime() {
    }

    /** Mon, 18 Jan 2027: the style guide's date. */
    public static String day(Instant moment) {
        return DAY.format(moment);
    }

    /** 7:00 PM IST */
    public static String clock(Instant moment) {
        return CLOCK.format(moment);
    }

    public static String format(Instant moment) {
        return FORMAT.format(moment);
    }
}
