package com.tb.serialusbmanager.bootstrap;

import androidx.annotation.Nullable;

/** Delivers I1 bootstrap completion to the active GUI coordinator. */
public final class I1BootstrapNotifier {

    public interface Listener {
        void onBootstrapFinished(String requestId, boolean ok, @Nullable String errorCode);
    }

    private static volatile @Nullable Listener listener;

    private I1BootstrapNotifier() {
    }

    public static void setListener(@Nullable Listener value) {
        listener = value;
    }

    public static void dispatch(String requestId, boolean ok, @Nullable String errorCode) {
        Listener l = listener;
        if (l != null) {
            l.onBootstrapFinished(requestId, ok, errorCode);
        }
    }
}