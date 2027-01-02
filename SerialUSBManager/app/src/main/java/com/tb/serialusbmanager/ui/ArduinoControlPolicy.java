package com.tb.serialusbmanager.ui;

/** A10.1-I6: which optional Arduino controls belong on the APK panel. */
public final class ArduinoControlPolicy {

    private ArduinoControlPolicy() {}

    public static boolean showInstall(
            boolean transportReady,
            boolean probeAnswered,
            boolean healthy,
            boolean arduinoCliPresent,
            boolean partialInstall,
            boolean lastInstallFailed) {
        if (!transportReady || lastInstallFailed) {
            return false;
        }
        if (healthy) {
            return false;
        }
        if (arduinoCliPresent || partialInstall) {
            return false;
        }
        if (!probeAnswered) {
            return true;
        }
        return true;
    }

    /** Component breakdown when any tooling exists, install failed, or verify is partial. */
    public static boolean showInfo(
            boolean transportReady,
            boolean probeAnswered,
            boolean arduinoCliPresent,
            boolean partialInstall,
            boolean lastInstallFailed,
            boolean anyComponentPresent) {
        if (!transportReady) {
            return false;
        }
        if (lastInstallFailed || partialInstall || anyComponentPresent) {
            return true;
        }
        return probeAnswered && arduinoCliPresent;
    }

    /** After a failed install, or when CLI exists but verify is not healthy. */
    public static boolean showUpdateOrRepair(
            boolean transportReady,
            boolean probeAnswered,
            boolean arduinoCliPresent,
            boolean partialInstall,
            boolean healthy,
            boolean lastInstallFailed,
            boolean longOpInFlight) {
        if (!transportReady || longOpInFlight) {
            return false;
        }
        if (lastInstallFailed) {
            return true;
        }
        if (!probeAnswered) {
            return false;
        }
        if (healthy) {
            return true;
        }
        return partialInstall || arduinoCliPresent;
    }

    /** Termux handoff when Arduino toolchain probe reports fully verified install. */
    public static boolean showTryArduinoCli(
            boolean transportReady,
            boolean probeAnswered,
            boolean healthy,
            boolean partialInstall,
            boolean lastInstallFailed,
            boolean longOpInFlight) {
        if (!transportReady || longOpInFlight) {
            return false;
        }
        if (!probeAnswered || !healthy || partialInstall || lastInstallFailed) {
            return false;
        }
        return true;
    }
}