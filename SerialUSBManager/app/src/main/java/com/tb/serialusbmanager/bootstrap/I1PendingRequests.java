package com.tb.serialusbmanager.bootstrap;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class I1PendingRequests {

    private static final Map<String, Long> PENDING = new ConcurrentHashMap<>();

    private I1PendingRequests() {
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
}