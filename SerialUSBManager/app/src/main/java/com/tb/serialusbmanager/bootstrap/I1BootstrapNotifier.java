package com.tb.serialusbmanager.bootstrap;

import androidx.annotation.Nullable;

/** Delivers I1 bootstrap completion to the active GUI coordinator. */
public final class I1BootstrapNotifier {

    public interface Listener {
        void onBootstrapFinished(String requestId, boolean ok, @Nullable String errorCode);
    }

    private static final class Pending {
        final String requestId;
        final boolean ok;
        final @Nullable String errorCode;

        Pending(String requestId, boolean ok, @Nullable String errorCode) {
            this.requestId = requestId;
            this.ok = ok;
            this.errorCode = errorCode;
        }
    }

    private static volatile @Nullable Listener listener;
    private static volatile @Nullable Pending pending;

    private I1BootstrapNotifier() {
    }

    public static void setListener(@Nullable Listener value) {
        listener = value;
        flushPending();
    }

    public static void dispatch(String requestId, boolean ok, @Nullable String errorCode) {
        Listener l = listener;
        if (l != null) {
            l.onBootstrapFinished(requestId, ok, errorCode);
            return;
        }
        pending = new Pending(requestId, ok, errorCode);
    }

    /** Deliver a bootstrap result that arrived while no listener was registered. */
    public static void flushPending() {
        Listener l = listener;
        Pending p = pending;
        if (l == null || p == null) {
            return;
        }
        pending = null;
        l.onBootstrapFinished(p.requestId, p.ok, p.errorCode);
    }
}