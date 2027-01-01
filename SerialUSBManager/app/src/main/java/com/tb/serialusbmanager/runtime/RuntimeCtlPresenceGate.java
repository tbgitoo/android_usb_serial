package com.tb.serialusbmanager.runtime;

import android.content.Context;

import androidx.annotation.Nullable;

/** Whether {@code ~/.local/lib/serialusb/serialusb-runtimectl} is installed and runnable in Termux. */
public final class RuntimeCtlPresenceGate {

    private static final String PREFS = "runtime_ctl_presence";
    private static final String KEY_DISK_PRESENT = "disk_present";

    public enum State {
        UNKNOWN,
        CHECKING,
        PRESENT,
        ABSENT
    }

    private static volatile State state = State.UNKNOWN;
    private static volatile boolean checkInFlight;
    private static @Nullable Runnable stateListener;
    private static @Nullable Context appContext;

    private RuntimeCtlPresenceGate() {
    }

    public static void attach(Context context) {
        if (context == null) {
            return;
        }
        appContext = context.getApplicationContext();
        if (state == State.UNKNOWN && isPersistedPresent()) {
            state = State.PRESENT;
            checkInFlight = false;
        }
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
        persistPresent(false);
        notifyListener();
    }

    public static void markPresent() {
        checkInFlight = false;
        state = State.PRESENT;
        persistPresent(true);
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
        persistPresent(present);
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

    private static boolean isPersistedPresent() {
        if (appContext == null) {
            return false;
        }
        return appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_DISK_PRESENT, false);
    }

    private static void persistPresent(boolean present) {
        if (appContext == null) {
            return;
        }
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_DISK_PRESENT, present)
                .apply();
    }

    private static void notifyListener() {
        Runnable l = stateListener;
        if (l != null) {
            l.run();
        }
    }
}