package com.event.tickets.util;

import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;

/**
 * Named stages of an important action, each with the time since it started:
 * RECEIVED, whatever the code marks on the way, then DONE or FAILED.
 *
 * <p>Call {@link #run} outside the transaction, so DONE means the change was saved.
 * Give it ids only: never passwords, tokens, invite codes, QR contents or emails.</p>
 */
@Slf4j
public final class Stages {

    private record Action(String name, long startedAt) {
        long millis() {
            return (System.nanoTime() - startedAt) / 1_000_000;
        }
    }

    private static final ThreadLocal<Action> CURRENT = new ThreadLocal<>();

    private Stages() {
    }

    public static <T> T run(String name, String ids, Supplier<T> work) {
        Action action = new Action(name, System.nanoTime());
        CURRENT.set(action);
        log.info("{} RECEIVED {}", name, ids);
        try {
            T result = work.get();
            log.info("{} DONE {}ms", name, action.millis());
            return result;
        } catch (RuntimeException e) {
            // the kind of failure only: messages can hold what the caller sent
            log.info("{} FAILED {} {}ms", name, e.getClass().getSimpleName(), action.millis());
            throw e;
        } finally {
            CURRENT.remove();
        }
    }

    /** Does nothing when no action is running. */
    public static void mark(String stage) {
        Action action = CURRENT.get();
        if (action != null) {
            log.info("{} {} {}ms", action.name(), stage, action.millis());
        }
    }
}
