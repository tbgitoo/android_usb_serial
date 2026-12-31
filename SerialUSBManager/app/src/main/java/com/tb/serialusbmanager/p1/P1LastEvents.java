package com.tb.serialusbmanager.p1;

import java.util.concurrent.atomic.AtomicReference;

/** In-memory events for P1 test UI only (not durable). */
public final class P1LastEvents {

    private static final AtomicReference<String> LAST = new AtomicReference<>("");

    private P1LastEvents() {
    }

    public static void recordBootstrap(String requestId, boolean ok, String version, String errorCode) {
        LAST.set("bootstrap ok=" + ok + " id=" + requestId + " ver=" + version + " err=" + errorCode);
    }

    public static void recordOpRecord(String requestId, boolean ok, String payload, String errorCode) {
        LAST.set("op_record ok=" + ok + " id=" + requestId + " err=" + errorCode
                + " payload_len=" + (payload == null ? 0 : payload.length()));
    }

    public static String getLastEventSummary() {
        return LAST.get();
    }

    public static void clear() {
        LAST.set("");
    }
}