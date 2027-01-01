package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ConnectSerialPolicyTest {

    @Test
    public void exportableRequiresPortInfo() {
        long now = System.currentTimeMillis();
        ManagerStatusIndex.PortInfo pi =
                new ManagerStatusIndex.PortInfo(42, "/dev/pts/1");
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/1",
                        "reg-1",
                        "2026-01-01T12:00:00Z",
                        "",
                        pi);
        assertTrue(ConnectSerialPolicy.isExportablePtyConnected(true, row, now));
        ManagerStatusIndex.DeviceRow noPort =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/1",
                        "reg-1",
                        "2026-01-01T12:00:00Z",
                        "",
                        null);
        assertFalse(ConnectSerialPolicy.isExportablePtyConnected(true, noPort, now));
    }

    @Test
    public void connectUiEnabledAfterInstallNotBlockedByNativeInstallSession() {
        assertTrue(
                ConnectSerialPolicy.connectSerialUiEnabled(
                        RuntimeControlPolicy.InstallUiState.VALID, true, true, false));
        assertFalse(
                ConnectSerialPolicy.connectSerialUiEnabled(
                        RuntimeControlPolicy.InstallUiState.VALID, true, true, true));
    }

    @Test
    public void disconnectButtonForActiveSession() {
        ManagerStatusIndex.DeviceRow active =
                new ManagerStatusIndex.DeviceRow(
                        "/p", "pty_active", "/dev/pts/2", "r", "", "", null);
        assertTrue(ConnectSerialPolicy.showDisconnectButton(true, null, null, active));
        assertFalse(
                ConnectSerialPolicy.showConnectButton(true, null, null, active));
        assertTrue(ConnectSerialPolicy.hasActivePtySession(active));
    }

    @Test
    public void connectButtonOnlyForCandidate() {
        ManagerStatusIndex.DeviceRow candidate =
                new ManagerStatusIndex.DeviceRow(
                        "/p",
                        "candidate",
                        "",
                        "",
                        "",
                        "",
                        null);
        assertTrue(ConnectSerialPolicy.showConnectButton(true, null, null, candidate));
        assertFalse(ConnectSerialPolicy.showConnectButton(false, null, null, candidate));
        assertFalse(ConnectSerialPolicy.showConnectButton(true, "/other", null, candidate));
    }
}