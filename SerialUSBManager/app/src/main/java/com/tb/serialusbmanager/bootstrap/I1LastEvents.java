package com.tb.serialusbmanager.bootstrap;

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/** In-memory I1 bootstrap events (maintainer / resume after rotation). */
public final class I1LastEvents {

    public static final class BootstrapResult {
        public final String requestId;
        public final boolean ok;
        public final @Nullable String errorCode;

        BootstrapResult(String requestId, boolean ok, @Nullable String errorCode) {
            this.requestId = requestId;
            this.ok = ok;
            this.errorCode = errorCode;
        }
    }

    private static final AtomicReference<String> LAST = new AtomicReference<>("");
    private static volatile @Nullable BootstrapResult lastBootstrap;

    private I1LastEvents() {
    }

    public static void recordBootstrap(
            String requestId, boolean ok, String version, @Nullable String errorCode) {
        lastBootstrap =
                new BootstrapResult(requestId, ok, errorCode == null || errorCode.isEmpty() ? null : errorCode);
        LAST.set("i1_bootstrap ok=" + ok + " id=" + requestId + " ver=" + version + " err=" + errorCode);
    }

    public static String getLastEventSummary() {
        return LAST.get();
    }

    /** Returns and clears the stored result when {@code requestId} matches (case-insensitive). */
    public static @Nullable BootstrapResult consumeBootstrap(String requestId) {
        if (requestId == null) {
            return null;
        }
        BootstrapResult b = lastBootstrap;
        if (b == null || !requestId.equalsIgnoreCase(b.requestId)) {
            return null;
        }
        lastBootstrap = null;
        return b;
    }

    public static void clear() {
        LAST.set("");
        lastBootstrap = null;
    }
}