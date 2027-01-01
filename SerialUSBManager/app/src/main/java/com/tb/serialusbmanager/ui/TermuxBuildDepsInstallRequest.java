package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

/** User-authorized {@code pkg install} for native build tools from Install-backend dialog. */
public final class TermuxBuildDepsInstallRequest {

    public interface Listener {
        void onTermuxBuildDepsInstallRequested();

        void onTermuxBuildDepsProbeRetryRequested();
    }

    private static @Nullable Listener listener;

    private TermuxBuildDepsInstallRequest() {
    }

    public static void setListener(@Nullable Listener listener) {
        TermuxBuildDepsInstallRequest.listener = listener;
    }

    static void notifyInstallRequested() {
        Listener l = listener;
        if (l != null) {
            l.onTermuxBuildDepsInstallRequested();
        }
    }

    static void notifyProbeRetryRequested() {
        Listener l = listener;
        if (l != null) {
            l.onTermuxBuildDepsProbeRetryRequested();
        }
    }
}