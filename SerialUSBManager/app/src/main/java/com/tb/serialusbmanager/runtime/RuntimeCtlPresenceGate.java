package com.tb.serialusbmanager.runtime;

import androidx.annotation.Nullable;

/** Whether {@code ~/.local/lib/serialusb/serialusb-runtimectl} is installed and runnable in Termux. */
public final class RuntimeCtlPresenceGate {

    public enum State {
        UNKNOWN,
        CHECKING,
        PRESENT,
        ABSENT
    }

    private static volatile State state = State.UNKNOWN;
    private static volatile boolean checkInFlight;
    private static @Nullable Runnable stateListener;

    private RuntimeCtlPresenceGate() {
    }

    public static State getState() {
        return state;
    }

    public static boolean isPresent() {
        return state == State.PRESENT;
    }

    public static boolean isAbsent() {
        return state == State.ABSENT;
    }

    public static boolean isCheckInFlight() {
        return checkInFlight;
    }

    public static void setStateListener(@Nullable Runnable listener) {
        stateListener = listener;
    }

    public static void reset() {
        state = State.UNKNOWN;
        checkInFlight = false;
        notifyListener();
    }

    public static void markPresent() {
        checkInFlight = false;
        state = State.PRESENT;
        notifyListener();
    }

    public static void markCheckDispatched() {
        checkInFlight = true;
        if (state != State.PRESENT) {
            state = State.CHECKING;
        }
        notifyListener();
    }

    public static void onProbeResult(boolean present) {
        checkInFlight = false;
        state = present ? State.PRESENT : State.ABSENT;
        notifyListener();
    }

    public static void onProbeInconclusive() {
        checkInFlight = false;
        if (state != State.PRESENT) {
            state = State.UNKNOWN;
        }
        notifyListener();
    }

    public static void prepareManualRetry() {
        checkInFlight = false;
        if (state != State.PRESENT) {
            state = State.UNKNOWN;
        }
        notifyListener();
    }

    private static void notifyListener() {
        Runnable l = stateListener;
        if (l != null) {
            l.run();
        }
    }
}