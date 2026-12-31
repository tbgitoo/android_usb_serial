package com.tb.serialusbmanager.bootstrap;

import java.util.concurrent.atomic.AtomicReference;

/** In-memory I1 bootstrap events (tablet maintainer / log correlation). */
public final class I1LastEvents {

    private static final AtomicReference<String> LAST = new AtomicReference<>("");

    private I1LastEvents() {
    }

    public static void recordBootstrap(String requestId, boolean ok, String version, String errorCode) {
        LAST.set("i1_bootstrap ok=" + ok + " id=" + requestId + " ver=" + version + " err=" + errorCode);
    }

    public static String getLastEventSummary() {
        return LAST.get();
    }

    public static void clear() {
        LAST.set("");
    }
}