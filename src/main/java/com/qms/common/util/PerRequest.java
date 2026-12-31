package com.qms.common.util;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.function.Supplier;

/**
 * Remembers a value for the web request being handled, so that asking for it
 * many times reads the database once. Outside a request (night jobs, start-up)
 * nothing is remembered and every call reads again.
 */
public final class PerRequest {

    private static final String PREFIX = PerRequest.class.getName() + ":";

    private PerRequest() {}

    @SuppressWarnings("unchecked")
    public static <T> T get(String key, Supplier<T> read) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) return read.get();
        Object known = request.getAttribute(PREFIX + key, RequestAttributes.SCOPE_REQUEST);
        if (known != null) return (T) known;
        T value = read.get();
        if (value != null) request.setAttribute(PREFIX + key, value, RequestAttributes.SCOPE_REQUEST);
        return value;
    }

    /** Call after changing the value, so that the rest of the request sees the change. */
    public static void forget(String key) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) request.removeAttribute(PREFIX + key, RequestAttributes.SCOPE_REQUEST);
    }
}
