package com.tb.serialusbmanager.ui;

import androidx.annotation.Nullable;

/** I5: Connect-as-Serial-Port gating (manager state only). */
public final class ConnectSerialPolicy {

    private ConnectSerialPolicy() {
    }

    private static boolean rowLooksPhysicallyAbsent(@Nullable ManagerStatusIndex.DeviceRow row) {
        if (row == null) {
            return false;
        }
        if ("disconnected".equals(row.state)) {
            return true;
        }
        return "usb_unplugged".equals(row.lastError);
    }

    public static boolean isExportablePtyConnected(
            boolean managerReachable, @Nullable ManagerStatusIndex.DeviceRow row, long nowMs) {
        if (!managerReachable || row == null) {
            return false;
        }
        if (rowLooksPhysicallyAbsent(row)) {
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

    /** Manager states where the user may tap Connect again (matches provision eligible retry). */
    public static boolean mayInitiateConnect(@Nullable ManagerStatusIndex.DeviceRow row) {
        if (row == null) {
            return false;
        }
        switch (row.state) {
            case "candidate":
            case "stale":
            case "failed":
            case "authorization_denied":
                return true;
            default:
                return false;
        }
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

    /** True after provision has left {@code candidate} for the pending connect attempt. */
    public static boolean isConnectProvisionInFlight(@Nullable ManagerStatusIndex.DeviceRow row) {
        if (row == null) {
            return false;
        }
        switch (row.state) {
            case "authorization_pending":
            case "bridge_starting":
                return true;
            default:
                return false;
        }
    }

    /** I5: Connect control when runtime is usable (not tied to native-install UI session flags). */
    public static boolean connectSerialUiEnabled(
            RuntimeControlPolicy.InstallUiState installUi,
            boolean managerReachable,
            boolean mayInvokeRuntimeCtl,
            boolean longOpInFlight) {
        return installUi == RuntimeControlPolicy.InstallUiState.VALID
                && managerReachable
                && mayInvokeRuntimeCtl
                && !longOpInFlight;
    }

    /** Manager reports {@code pty_active} with a PTY path (exportable {@code ports[]} not required). */
    public static boolean hasActivePtySession(@Nullable ManagerStatusIndex.DeviceRow row) {
        if (row == null || !"pty_active".equals(row.state)) {
            return false;
        }
        if (rowLooksPhysicallyAbsent(row)) {
            return false;
        }
        String pty = row.ptyPath;
        if ((pty == null || pty.isEmpty()) && row.portInfo != null) {
            pty = row.portInfo.ptyPath;
        }
        return pty != null && !pty.isEmpty();
    }

    public static boolean showDisconnectingLabel(
            @Nullable String pendingDisconnectUsbPath, String devicePath) {
        return pendingDisconnectUsbPath != null && pendingDisconnectUsbPath.equals(devicePath);
    }

    public static boolean showDisconnectButton(
            boolean connectSerialUiEnabled,
            @Nullable String pendingConnectUsbPath,
            @Nullable String pendingDisconnectUsbPath,
            @Nullable ManagerStatusIndex.DeviceRow row) {
        if (!connectSerialUiEnabled) {
            return false;
        }
        if (pendingDisconnectUsbPath != null && !pendingDisconnectUsbPath.isEmpty()) {
            return false;
        }
        if (pendingConnectUsbPath != null && !pendingConnectUsbPath.isEmpty()) {
            return false;
        }
        if (row == null) {
            return false;
        }
        if ("pty_active".equals(row.state) && !hasActivePtySession(row)) {
            return false;
        }
        switch (row.state) {
            case "pty_active":
            case "bridge_starting":
            case "authorization_pending":
                return true;
            default:
                return false;
        }
    }

    public static boolean showConnectButton(
            boolean connectSerialUiEnabled,
            boolean managerReachable,
            @Nullable String pendingConnectUsbPath,
            @Nullable String pendingDisconnectUsbPath,
            @Nullable ManagerStatusIndex.DeviceRow row,
            long nowMs) {
        if (!connectSerialUiEnabled) {
            return false;
        }
        if (pendingDisconnectUsbPath != null && !pendingDisconnectUsbPath.isEmpty()) {
            return false;
        }
        if (pendingConnectUsbPath != null && !pendingConnectUsbPath.isEmpty()) {
            return false;
        }
        if (row == null) {
            return managerReachable;
        }
        if ("pty_active".equals(row.state)) {
            boolean live =
                    isExportablePtyConnected(managerReachable, row, nowMs)
                            || hasActivePtySession(row);
            if (!live) {
                return true;
            }
            return false;
        }
        return mayInitiateConnect(row);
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