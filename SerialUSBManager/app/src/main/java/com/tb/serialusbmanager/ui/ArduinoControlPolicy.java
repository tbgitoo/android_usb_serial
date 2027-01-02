package com.tb.serialusbmanager.ui;

/** A10.1-I6: which optional Arduino controls belong on the APK panel. */
public final class ArduinoControlPolicy {

    private ArduinoControlPolicy() {}

    public static boolean showInstall(
            boolean transportReady,
            boolean probeAnswered,
            boolean healthy,
            boolean arduinoCliPresent,
            boolean partialInstall) {
        if (!transportReady) {
            return false;
        }
        if (!probeAnswered) {
            return true;
        }
        if (healthy) {
            return false;
        }
        if (arduinoCliPresent && partialInstall) {
            return false;
        }
        return true;
    }

    /** Probe/details only after {@code arduino-cli} exists on disk. */
    public static boolean showInfo(
            boolean transportReady, boolean probeAnswered, boolean arduinoCliPresent) {
        return transportReady && probeAnswered && arduinoCliPresent;
    }

    /** {@code repair} only when CLI was installed at least once (partial or healthy tree). */
    public static boolean showUpdateOrRepair(
            boolean transportReady,
            boolean probeAnswered,
            boolean arduinoCliPresent,
            boolean partialInstall,
            boolean healthy) {
        if (!transportReady || !probeAnswered || !arduinoCliPresent) {
            return false;
        }
        return partialInstall || healthy;
    }
}