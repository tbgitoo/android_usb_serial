package com.tb.serialusbmanager.runtime;

import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicReference;

/** In-process APK status model (authoritative truth remains on Termux disk). */
public final class RuntimeLastState {

    public enum TransportOutcome {
        NONE,
        PENDING,
        TIMEOUT_UNKNOWN,
        RECEIVED
    }

    public static final class Snapshot {
        public final String requestId;
        public final TransportOutcome transportOutcome;
        public final String kind;
        public final boolean ok;
        public final String resultJson;
        public final String errorCode;

        Snapshot(
                String requestId,
                TransportOutcome transportOutcome,
                String kind,
                boolean ok,
                String resultJson,
                String errorCode) {
            this.requestId = requestId;
            this.transportOutcome = transportOutcome;
            this.kind = kind;
            this.ok = ok;
            this.resultJson = resultJson;
            this.errorCode = errorCode;
        }
    }

    private static final AtomicReference<Snapshot> LAST = new AtomicReference<>(
            new Snapshot(null, TransportOutcome.NONE, null, false, null, null));

    private RuntimeLastState() {
    }

    public static void markPending(String requestId) {
        LAST.set(new Snapshot(requestId, TransportOutcome.PENDING, null, false, null, null));
    }

    public static void markTimeoutUnknown(String requestId) {
        LAST.set(new Snapshot(requestId, TransportOutcome.TIMEOUT_UNKNOWN, null, false, null, null));
    }

    public static void recordResponse(
            String requestId, String kind, boolean ok, JSONObject result, String errorCode) {
        String resultJson = result == null ? null : result.toString();
        LAST.set(new Snapshot(requestId, TransportOutcome.RECEIVED, kind, ok, resultJson, errorCode));
    }

    public static Snapshot get() {
        return LAST.get();
    }

    public static void clear() {
        LAST.set(new Snapshot(null, TransportOutcome.NONE, null, false, null, null));
    }
}