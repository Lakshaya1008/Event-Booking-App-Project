package com.event.tickets.util;

import java.util.function.Supplier;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Memoizes a value for the lifetime of the current HTTP request.
 *
 * Used to avoid asking Keycloak for the same user's roles several times while serving one
 * request (filter, authorization checks, services). Values live in request attributes, so they
 * are dropped when the request ends and are never shared between requests or users.
 *
 * Outside a request (scheduled jobs, async threads, plain unit tests) nothing is cached and the
 * loader is called every time.
 */
public final class RequestCache {

    private static final String PREFIX = RequestCache.class.getName() + ":";

    private RequestCache() {
    }

    @SuppressWarnings("unchecked")
    public static <T> T get(String key, Supplier<T> loader) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return loader.get();
        }
        String name = PREFIX + key;
        Object cached = attributes.getAttribute(name, RequestAttributes.SCOPE_REQUEST);
        if (cached != null) {
            return (T) cached;
        }
        T value = loader.get();
        if (value != null) {
            attributes.setAttribute(name, value, RequestAttributes.SCOPE_REQUEST);
        }
        return value;
    }

    public static void evict(String key) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.removeAttribute(PREFIX + key, RequestAttributes.SCOPE_REQUEST);
        }
    }
}
