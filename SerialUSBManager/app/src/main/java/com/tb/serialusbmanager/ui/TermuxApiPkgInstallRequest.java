package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

/** User-authorized {@code pkg install termux-api} from Install-backend dialog. */
public final class TermuxApiPkgInstallRequest {

    public interface Listener {
        void onTermuxApiPackageInstallRequested();

        void onTermuxApiPackageProbeRetryRequested();
    }

    private static @Nullable Listener listener;

    private TermuxApiPkgInstallRequest() {
    }

    public static void setListener(@Nullable Listener listener) {
        TermuxApiPkgInstallRequest.listener = listener;
    }

    static void notifyInstallRequested() {
        Listener l = listener;
        if (l != null) {
            l.onTermuxApiPackageInstallRequested();
        }
    }

    static void notifyProbeRetryRequested() {
        Listener l = listener;
        if (l != null) {
            l.onTermuxApiPackageProbeRetryRequested();
        }
    }
}