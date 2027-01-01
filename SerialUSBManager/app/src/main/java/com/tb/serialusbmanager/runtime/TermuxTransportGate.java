package com.tb.serialusbmanager.runtime;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;

/** Termux {@code allow-external-apps} and RUN_COMMAND acceptance (distinct from APK permission). */
public final class TermuxTransportGate {

    public enum State {
        UNKNOWN,
        READY,
        ALLOW_EXTERNAL_APPS_DISABLED,
        FAILED_OTHER
    }

    private static final long PROBE_TIMEOUT_MS = 12_000L;

    private static volatile State state = State.UNKNOWN;
    private static volatile boolean probeInFlight;
    private static volatile long probeDispatchedElapsedMs;
    private static @Nullable Runnable stateListener;
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final Runnable probeTimeoutRunnable =
            () -> {
                if (!probeInFlight) {
                    return;
                }
                probeInFlight = false;
                if (state == State.UNKNOWN) {
                    state = State.FAILED_OTHER;
                    notifyListener();
                }
            };

    private TermuxTransportGate() {
    }

    public static State getState() {
        return state;
    }

    public static boolean isReady() {
        return state == State.READY;
    }

    public static boolean isAllowExternalAppsIssue() {
        return state == State.ALLOW_EXTERNAL_APPS_DISABLED;
    }

    public static void reset() {
        mainHandler.removeCallbacks(probeTimeoutRunnable);
        state = State.UNKNOWN;
        probeInFlight = false;
        probeDispatchedElapsedMs = 0L;
    }

    /** Clear stale in-flight probe before resume (keeps {@link State#READY} and policy failure). */
    public static void prepareRecheckOnResume() {
        if (state == State.READY || state == State.ALLOW_EXTERNAL_APPS_DISABLED) {
            return;
        }
        mainHandler.removeCallbacks(probeTimeoutRunnable);
        probeInFlight = false;
        if (state == State.FAILED_OTHER) {
            state = State.UNKNOWN;
        }
    }

    public static void setStateListener(@Nullable Runnable listener) {
        stateListener = listener;
    }

    /** Confirms transport when any ctl RUN_COMMAND round-trip succeeds (fallback if PI probe lags). */
    public static void markReadyFromSuccessfulRunCommand() {
        mainHandler.removeCallbacks(probeTimeoutRunnable);
        if (state == State.READY) {
            return;
        }
        probeInFlight = false;
        state = State.READY;
        notifyListener();
    }

    public static void onProbeResult(@Nullable Bundle resultBundle) {
        mainHandler.removeCallbacks(probeTimeoutRunnable);
        probeInFlight = false;
        if (resultBundle == null) {
            // PI fill-in extras missing on some builds; ctl round-trip confirms transport.
            notifyListener();
            return;
        }
        applyProbeBundleOnMain(resultBundle);
    }

    private static void applyProbeBundleOnMain(Bundle resultBundle) {
        mainHandler.post(
                () -> {
                    String errmsg = resultBundle.getString("errmsg");
                    if (errmsg != null
                            && errmsg.toLowerCase(java.util.Locale.US)
                                    .contains("allow-external-apps")) {
                        state = State.ALLOW_EXTERNAL_APPS_DISABLED;
                        notifyListener();
                        return;
                    }
                    boolean hasExit = resultBundle.containsKey("exitCode");
                    boolean hasErr = resultBundle.containsKey("err");
                    int exitCode = hasExit ? resultBundle.getInt("exitCode") : 0;
                    int err = hasErr ? resultBundle.getInt("err") : 0;
                    if (hasExit) {
                        state = exitCode == 0 ? State.READY : State.FAILED_OTHER;
                    } else if (hasErr && err > 0) {
                        state = State.FAILED_OTHER;
                    } else {
                        state = State.READY;
                    }
                    notifyListener();
                });
    }

    public static void requestProbeIfNeeded(Context context) {
        if (context == null) {
            return;
        }
        if (!TermuxRuntimePrerequisites.isTermuxInstalled(context)
                || !TermuxRuntimePrerequisites.isRunCommandPermissionGranted(context)) {
            reset();
            return;
        }
        if (state == State.READY) {
            return;
        }
        if (probeInFlight) {
            long elapsed = SystemClock.elapsedRealtime() - probeDispatchedElapsedMs;
            if (elapsed < PROBE_TIMEOUT_MS) {
                return;
            }
            probeInFlight = false;
        }
        probeInFlight = true;
        probeDispatchedElapsedMs = SystemClock.elapsedRealtime();
        mainHandler.removeCallbacks(probeTimeoutRunnable);
        mainHandler.postDelayed(probeTimeoutRunnable, PROBE_TIMEOUT_MS);
        TermuxRunCommandProbe.dispatch(context);
    }

    private static void notifyListener() {
        Runnable r = stateListener;
        if (r != null) {
            r.run();
        }
    }
}