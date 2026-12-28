package com.event.tickets.util;

import java.util.Map;
import org.slf4j.MDC;

/** The id that ties together the log lines of one request. */
public final class RequestIds {

    public static final String HEADER = "X-Request-Id";
    public static final String LOG_KEY = "requestId";
    /** Set only while a scheduled job runs, to its name; its run id is then the request id. */
    public static final String JOB_KEY = "job";

    private RequestIds() {
    }

    /** Wraps work that runs on another thread, so it logs under the id of the request that started it. */
    public static Runnable carry(Runnable work) {
        Map<String, String> context = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> before = MDC.getCopyOfContextMap();
            restore(context);
            try {
                work.run();
            } finally {
                restore(before);
            }
        };
    }

    private static void restore(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}
