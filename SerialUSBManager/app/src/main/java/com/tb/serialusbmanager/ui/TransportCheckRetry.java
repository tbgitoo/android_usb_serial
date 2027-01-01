package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

/** One-shot signal from Install-backend dialog → {@link RuntimeUiCoordinator}. */
public final class TransportCheckRetry {

    public interface Listener {
        void onTransportCheckRetryRequested();
    }

    private static @Nullable Listener listener;

    private TransportCheckRetry() {
    }

    public static void setListener(@Nullable Listener listener) {
        TransportCheckRetry.listener = listener;
    }

    static void notifyRetryRequested() {
        Listener l = listener;
        if (l != null) {
            l.onTransportCheckRetryRequested();
        }
    }
}