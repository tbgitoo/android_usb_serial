package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

/** Single user consent → coordinated Termux pkg + native USB Manager install. */
public final class AutomatedBackendSetupRequest {

    public interface Listener {
        /**
         * @param includeNativeInstall {@code true} to run ctl install after Termux packages;
         *     {@code false} stops when build deps are ready.
         */
        void onAutomatedBackendSetupProceed(boolean includeNativeInstall);
    }

    private static @Nullable Listener listener;

    private AutomatedBackendSetupRequest() {
    }

    public static void setListener(@Nullable Listener value) {
        listener = value;
    }

    public static void notifyProceed(boolean includeNativeInstall) {
        Listener l = listener;
        if (l != null) {
            l.onAutomatedBackendSetupProceed(includeNativeInstall);
        }
    }
}