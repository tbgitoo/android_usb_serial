package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

/** I5: Connect-as-Serial-Port gating (manager state only). */
public final class ConnectSerialPolicy {

    private ConnectSerialPolicy() {
    }

    public static boolean isExportablePtyConnected(
            boolean managerReachable, @Nullable ManagerStatusIndex.DeviceRow row, long nowMs) {
        if (!managerReachable || row == null) {
            return false;
        }
        if (SerialStatusFormatter.isRowStale(row.updatedAt, nowMs) || "stale".equals(row.state)) {
            return false;
        }
        if (!"pty_active".equals(row.state)) {
            return false;
        }
        if (row.ptyPath == null || row.ptyPath.isEmpty()) {
            return false;
        }
        return row.portInfo != null;
    }

  /** Terminal manager states where Connect follow-up polling should stop. */
    public static boolean isConnectPollTerminal(@Nullable ManagerStatusIndex.DeviceRow row) {
        if (row == null) {
            return true;
        }
        switch (row.state) {
            case "authorization_denied":
            case "failed":
            case "disconnected":
                return true;
            default:
                return false;
        }
    }

    public static boolean showConnectButton(
            boolean runtimeCtlReady,
            boolean managerReachable,
            @Nullable String pendingConnectUsbPath,
            @Nullable ManagerStatusIndex.DeviceRow row) {
        if (!runtimeCtlReady || !managerReachable) {
            return false;
        }
        if (pendingConnectUsbPath != null && !pendingConnectUsbPath.isEmpty()) {
            return false;
        }
        return row != null && "candidate".equals(row.state);
    }

    public static boolean showConnectingLabel(
            @Nullable String pendingConnectUsbPath, String devicePath) {
        return pendingConnectUsbPath != null && pendingConnectUsbPath.equals(devicePath);
    }

    public static boolean showConnectedLabel(
            boolean managerReachable,
            @Nullable ManagerStatusIndex.DeviceRow row,
            long nowMs) {
        return isExportablePtyConnected(managerReachable, row, nowMs);
    }
}