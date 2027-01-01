package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;

import org.junit.Test;

public class ConnectSerialPolicyTest {

    @Test
    public void exportableRequiresPortInfo() {
        long now = System.currentTimeMillis();
        String fresh = Instant.now().toString();
        ManagerStatusIndex.PortInfo pi =
                new ManagerStatusIndex.PortInfo(42, "/dev/pts/1");
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/1",
                        "reg-1",
                        fresh,
                        "",
                        pi);
        assertTrue(ConnectSerialPolicy.isExportablePtyConnected(true, row, now));
        ManagerStatusIndex.DeviceRow noPort =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/1",
                        "reg-1",
                        fresh,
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
    public void notConnectedAfterUsbUnpluggedMarker() {
        long now = System.currentTimeMillis();
        ManagerStatusIndex.PortInfo pi =
                new ManagerStatusIndex.PortInfo(1, "/dev/pts/1");
        ManagerStatusIndex.DeviceRow staleActive =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/1",
                        "reg-1",
                        Instant.now().toString(),
                        "usb_unplugged",
                        pi);
        assertFalse(ConnectSerialPolicy.isExportablePtyConnected(true, staleActive, now));
        assertFalse(ConnectSerialPolicy.hasActivePtySession(staleActive));
    }

    @Test
    public void disconnectButtonForActiveSession() {
        ManagerStatusIndex.DeviceRow active =
                new ManagerStatusIndex.DeviceRow(
                        "/p", "pty_active", "/dev/pts/2", "r", "", "", null);
        assertTrue(ConnectSerialPolicy.showDisconnectButton(true, null, null, active));
        long now = System.currentTimeMillis();
        assertFalse(
                ConnectSerialPolicy.showConnectButton(true, true, null, null, active, now));
        assertTrue(ConnectSerialPolicy.hasActivePtySession(active));
    }

    @Test
    public void connectButtonForRetryEligibleStates() {
        ManagerStatusIndex.DeviceRow candidate =
                new ManagerStatusIndex.DeviceRow(
                        "/p", "candidate", "", "", "", "", null);
        long now = System.currentTimeMillis();
        assertTrue(ConnectSerialPolicy.showConnectButton(true, true, null, null, candidate, now));
        assertFalse(ConnectSerialPolicy.showConnectButton(false, true, null, null, candidate, now));
        assertFalse(ConnectSerialPolicy.showConnectButton(true, true, "/other", null, candidate, now));

        ManagerStatusIndex.DeviceRow denied =
                new ManagerStatusIndex.DeviceRow(
                        "/p", "authorization_denied", "", "", "", "authorization_timeout", null);
        assertTrue(ConnectSerialPolicy.mayInitiateConnect(denied));
        assertTrue(ConnectSerialPolicy.showConnectButton(true, true, null, null, denied, now));

        ManagerStatusIndex.DeviceRow failed =
                new ManagerStatusIndex.DeviceRow(
                        "/p", "failed", "", "", "", "launcher_exit_1", null);
        assertTrue(ConnectSerialPolicy.showConnectButton(true, true, null, null, failed, now));
        assertTrue(ConnectSerialPolicy.isConnectPollTerminal(failed));
    }

    @Test
    public void noDisconnectWhileConnectPending() {
        ManagerStatusIndex.DeviceRow pending =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002", "authorization_pending", "", "", "", "", null);
        assertFalse(
                ConnectSerialPolicy.showDisconnectButton(
                        true, "/dev/bus/usb/001/002", null, pending));
        assertTrue(ConnectSerialPolicy.showConnectingLabel("/dev/bus/usb/001/002", pending.usbPath));
    }
}