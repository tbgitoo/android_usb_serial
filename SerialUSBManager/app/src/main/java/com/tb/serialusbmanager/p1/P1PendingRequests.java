package com.tb.serialusbmanager.p1;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Correlates outstanding P1 request_id values (not authentication). */
public final class P1PendingRequests {

    private static final Map<String, Long> PENDING = new ConcurrentHashMap<>();

    private P1PendingRequests() {
    }

    public static void register(String requestId) {
        if (requestId == null) {
            return;
        }
        PENDING.put(requestId.toLowerCase(Locale.US), System.currentTimeMillis());
    }

    public static boolean matchesPending(String requestId) {
        if (requestId == null) {
            return false;
        }
        return PENDING.containsKey(requestId.toLowerCase(Locale.US));
    }

    public static void complete(String requestId) {
        if (requestId == null) {
            return;
        }
        PENDING.remove(requestId.toLowerCase(Locale.US));
    }

    public static void clearAll() {
        PENDING.clear();
    }
}