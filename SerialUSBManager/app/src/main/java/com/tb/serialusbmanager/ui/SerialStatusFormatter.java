package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** P2 labels for per-device SERIAL STATUS (no CDC classifier). */
public final class SerialStatusFormatter {

    public static final long STALE_THRESHOLD_MS = 45_000L;

    private SerialStatusFormatter() {
    }

    public static boolean isRowStale(@Nullable String updatedAtIso, long nowMs) {
        if (updatedAtIso == null || updatedAtIso.isEmpty()) {
            return false;
        }
        try {
            long updated = Instant.parse(updatedAtIso).toEpochMilli();
            return nowMs - updated > STALE_THRESHOLD_MS;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    /** Compact PTY path for collapsed device header ({@code null} when not mapped). */
    public static @Nullable String headerSerialPortMapping(
            boolean managerReachable,
            @Nullable ManagerStatusIndex.DeviceRow row,
            long nowMs) {
        String pty = ptyDisplay(managerReachable, row, nowMs);
        if (pty == null || pty.isEmpty() || "—".equals(pty)) {
            return null;
        }
        return pty;
    }

    public static String managerStateLabel(boolean managerReachable, @Nullable ManagerStatusIndex.DeviceRow row) {
        if (!managerReachable) {
            return "UNKNOWN";
        }
        if (row == null || row.state.isEmpty()) {
            return "Waiting for manager (Stage-1 refresh…)";
        }
        return row.state;
    }

    public static String ptyDisplay(
            boolean managerReachable,
            @Nullable ManagerStatusIndex.DeviceRow row,
            long nowMs) {
        if (!managerReachable) {
            return "—";
        }
        if (row == null) {
            return "—";
        }
        if ("stale".equals(row.state)) {
            return "—";
        }
        if (!"pty_active".equals(row.state)) {
            return "—";
        }
        String pty = row.ptyPath;
        if ((pty == null || pty.isEmpty()) && row.portInfo != null) {
            pty = row.portInfo.ptyPath;
        }
        if (pty == null || pty.isEmpty()) {
            return "—";
        }
        // Still show live PTY path when snapshot is old; Updated line carries [Stale] until refresh.
        return pty;
    }

    public static String bridgeLine(boolean managerReachable, @Nullable ManagerStatusIndex.DeviceRow row) {
        if (!managerReachable || row == null) {
            return "—";
        }
        if ("bridge_starting".equals(row.state)) {
            return "Bridge starting";
        }
        if ("pty_active".equals(row.state) && row.portInfo != null && row.portInfo.bridgePid > 0) {
            return "Active pid " + row.portInfo.bridgePid;
        }
        if ("pty_active".equals(row.state)) {
            return "Active";
        }
        return "—";
    }

    /**
     * Android {@link android.hardware.usb.UsbManager#hasPermission} for this APK. I5 data plane uses
     * Termux {@code termux-usb}, so manager-authorized states mean USB access without APK open.
     */
    public static String apkUsbPermissionLine(
            boolean apkHasUsbPermission,
            boolean managerReachable,
            @Nullable ManagerStatusIndex.DeviceRow row,
            boolean termuxAuthMayPersistUntilUnplug) {
        if (apkHasUsbPermission) {
            return "granted (APK)";
        }
        if (!managerReachable || row == null || row.state.isEmpty()) {
            return "not granted";
        }
        switch (row.state) {
            case "authorization_pending":
                return "Termux authorization pending";
            case "authorization_denied":
                return "Termux authorization denied";
            case "bridge_starting":
            case "pty_active":
                return "Termux authorized (until unplug)";
            case "candidate":
                if (termuxAuthMayPersistUntilUnplug) {
                    return "unknown until reconnect (may persist until unplug)";
                }
                return "not granted (Connect via Termux)";
            default:
                return "not granted";
        }
    }

    public static String termuxAuthLine(
            boolean managerReachable,
            @Nullable ManagerStatusIndex.DeviceRow row,
            boolean termuxAuthMayPersistUntilUnplug) {
        if (!managerReachable) {
            return "UNKNOWN";
        }
        if (row == null || row.state.isEmpty()) {
            return "Waiting for manager record";
        }
        switch (row.state) {
            case "candidate":
                if (termuxAuthMayPersistUntilUnplug) {
                    return "Disconnected — Connect to verify (permission may be skipped)";
                }
                return "Not authorized yet (use Connect)";
            case "authorization_pending":
                return "Termux USB authorization pending";
            case "authorization_denied":
                return "Termux USB authorization denied";
            case "bridge_starting":
                return "Bridge starting";
            case "pty_active":
                return "Authorized / PTY active";
            default:
                return row.state;
        }
    }
}