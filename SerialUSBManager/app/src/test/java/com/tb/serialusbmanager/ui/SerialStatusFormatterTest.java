package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SerialStatusFormatterTest {

    @Test
    public void apkPermissionReflectsTermuxWhenPtyActive() {
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/2",
                        "reg",
                        "2026-01-01T12:00:00Z",
                        "",
                        null);
        assertEquals(
                "Termux authorized (until unplug)",
                SerialStatusFormatter.apkUsbPermissionLine(false, true, row));
        assertEquals(
                "granted (APK)",
                SerialStatusFormatter.apkUsbPermissionLine(true, true, row));
    }

    @Test
    public void ptyHiddenWhenNotPtyActive() {
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "candidate",
                        "/dev/pts/4",
                        "",
                        "2026-01-01T00:00:00Z",
                        "",
                        null);
        assertEquals("—", SerialStatusFormatter.ptyDisplay(true, row, System.currentTimeMillis()));
    }

    @Test
    public void ptyShownWhenActiveAndFresh() {
        String now = "2026-01-01T12:00:00Z";
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/4",
                        "reg-1",
                        now,
                        "",
                        new ManagerStatusIndex.PortInfo(42, "/dev/pts/4"));
        long nowMs = java.time.Instant.parse(now).toEpochMilli();
        assertEquals("/dev/pts/4", SerialStatusFormatter.ptyDisplay(true, row, nowMs));
    }

    @Test
    public void stalePtyActiveStillShowsPathFromPortInfo() {
        String old = "2026-01-01T00:00:00Z";
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "",
                        "reg-1",
                        old,
                        "",
                        new ManagerStatusIndex.PortInfo(42, "/dev/pts/2"));
        long nowMs = java.time.Instant.parse("2026-01-01T12:00:00Z").toEpochMilli();
        assertEquals("/dev/pts/2", SerialStatusFormatter.ptyDisplay(true, row, nowMs));
        assertTrue(SerialStatusFormatter.isRowStale(old, nowMs));
    }

    @Test
    public void stalePtyActiveStillShowsPathFromGetStatus() {
        String old = "2026-01-01T00:00:00Z";
        ManagerStatusIndex.DeviceRow row =
                new ManagerStatusIndex.DeviceRow(
                        "/dev/bus/usb/001/002",
                        "pty_active",
                        "/dev/pts/4",
                        "",
                        old,
                        "",
                        null);
        long nowMs = java.time.Instant.parse("2026-01-01T12:00:00Z").toEpochMilli();
        assertEquals("/dev/pts/4", SerialStatusFormatter.ptyDisplay(true, row, nowMs));
        assertTrue(SerialStatusFormatter.isRowStale(old, nowMs));
    }
}