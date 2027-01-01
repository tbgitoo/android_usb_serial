package com.tb.serialusbmanager.runtime;

import androidx.annotation.Nullable;

/** Whether the Termux {@code termux-api} package ({@code termux-usb}) is present. */
public final class TermuxApiPackageGate {

    public enum State {
        UNKNOWN,
        CHECKING,
        INSTALLED,
        NOT_INSTALLED
    }

    private static volatile State state = State.UNKNOWN;
    private static volatile boolean checkInFlight;
    private static volatile boolean installInFlight;
    private static @Nullable Runnable stateListener;

    private TermuxApiPackageGate() {
    }

    public static State getState() {
        return state;
    }

    public static boolean isInstalled() {
        return state == State.INSTALLED;
    }

    public static boolean isCheckInFlight() {
        return checkInFlight;
    }

    public static boolean isInstallInFlight() {
        return installInFlight;
    }

    public static void setStateListener(@Nullable Runnable listener) {
        stateListener = listener;
    }

    public static void reset() {
        state = State.UNKNOWN;
        checkInFlight = false;
        installInFlight = false;
    }

    public static void markInstallStarted() {
        installInFlight = true;
        checkInFlight = false;
        if (state != State.INSTALLED) {
            state = State.CHECKING;
        }
        notifyListener();
    }

    public static void markInstallFinished(boolean installed) {
        installInFlight = false;
        checkInFlight = false;
        state = installed ? State.INSTALLED : State.NOT_INSTALLED;
        notifyListener();
    }

    public static void markInstallFailed() {
        installInFlight = false;
        checkInFlight = false;
        if (state != State.INSTALLED) {
            state = State.NOT_INSTALLED;
        }
        notifyListener();
    }

    public static void markCheckDispatched() {
        checkInFlight = true;
        if (state != State.INSTALLED) {
            state = State.CHECKING;
        }
        notifyListener();
    }

    public static void onProbeResult(boolean installed) {
        checkInFlight = false;
        state = installed ? State.INSTALLED : State.NOT_INSTALLED;
        notifyListener();
    }

    public static void onProbeInconclusive() {
        checkInFlight = false;
        if (state != State.INSTALLED) {
            state = State.UNKNOWN;
        }
        notifyListener();
    }

    /** Manual retry from Install-backend dialog (includes after {@link State#NOT_INSTALLED}). */
    public static void prepareManualRetry() {
        checkInFlight = false;
        if (state != State.INSTALLED) {
            state = State.UNKNOWN;
        }
    }

    private static void notifyListener() {
        Runnable r = stateListener;
        if (r != null) {
            r.run();
        }
    }
}