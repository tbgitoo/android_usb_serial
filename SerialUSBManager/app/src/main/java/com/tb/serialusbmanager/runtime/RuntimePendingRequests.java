package com.tb.serialusbmanager.runtime;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class RuntimePendingRequests {

    public static final class Entry {
        public final long registeredAtMs;
        public final long timeoutAtMs;

        Entry(long registeredAtMs, long timeoutAtMs) {
            this.registeredAtMs = registeredAtMs;
            this.timeoutAtMs = timeoutAtMs;
        }
    }

    private static final Map<String, Entry> PENDING = new ConcurrentHashMap<>();

    private RuntimePendingRequests() {
    }

    public static void registerShortOp(String requestId) {
        registerOp(requestId, RuntimeConstants.SHORT_OP_TIMEOUT_MS);
    }

    public static void registerOp(String requestId, long timeoutMs) {
        if (requestId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        PENDING.put(
                requestId.toLowerCase(Locale.US),
                new Entry(now, now + timeoutMs));
    }

    public static boolean matchesPending(String requestId) {
        if (requestId == null) {
            return false;
        }
        return PENDING.containsKey(requestId.toLowerCase(Locale.US));
    }

    public static Entry get(String requestId) {
        if (requestId == null) {
            return null;
        }
        return PENDING.get(requestId.toLowerCase(Locale.US));
    }

    public static void complete(String requestId) {
        if (requestId == null) {
            return;
        }
        PENDING.remove(requestId.toLowerCase(Locale.US));
    }
}