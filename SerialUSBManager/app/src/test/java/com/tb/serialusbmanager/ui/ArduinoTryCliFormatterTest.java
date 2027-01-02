package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.Set;

import org.json.JSONObject;
import org.junit.Test;

public class ArduinoTryCliFormatterTest {

    private static final String USB = "/dev/bus/usb/001/002";

    @Test
    public void clipboardHasThreeSeparatedCommands() {
        String clip = ArduinoTryCliFormatter.clipboardCommands();
        assertTrue(ArduinoTryCliFormatter.clipboardContainsThreeCommands(clip));
        String[] parts = clip.split("\n\n");
        assertEquals(3, parts.length);
        assertEquals(ArduinoTryCliFormatter.CMD_VERSION, parts[0]);
        assertEquals(ArduinoTryCliFormatter.CMD_BOARD_LIST, parts[1]);
        assertEquals(ArduinoTryCliFormatter.CMD_HELP, parts[2]);
        assertTrue(ArduinoTryCliFormatter.CMD_BOARD_LIST.contains("\\"));
        assertTrue(ArduinoTryCliFormatter.CMD_BOARD_LIST.contains("--config-file"));
    }

    @Test
    public void classifyManagerUnreachable() {
        long now = System.currentTimeMillis();
        assertEquals(
                ArduinoTryCliFormatter.SerialUsbContext.MANAGER_UNREACHABLE,
                ArduinoTryCliFormatter.classify(
                        false, ManagerStatusIndex.empty(), Set.of(USB), now));
    }

    @Test
    public void classifyNoUsb() {
        long now = System.currentTimeMillis();
        assertEquals(
                ArduinoTryCliFormatter.SerialUsbContext.NO_USB_DEVICE,
                ArduinoTryCliFormatter.classify(
                        true, ManagerStatusIndex.empty(), Collections.emptySet(), now));
    }

    @Test
    public void classifyCandidateNotConnected() throws Exception {
        long now = System.currentTimeMillis();
        ManagerStatusIndex idx = parseManager(statusJsonCandidate());
        assertEquals(
                ArduinoTryCliFormatter.SerialUsbContext.USB_ATTACHED_NOT_SERIAL,
                ArduinoTryCliFormatter.classify(true, idx, Set.of(USB), now));
    }

    @Test
    public void classifyExportablePty() throws Exception {
        long now = System.currentTimeMillis();
        ManagerStatusIndex idx = parseManager(statusJsonPtyActiveWithPort());
        assertEquals(
                ArduinoTryCliFormatter.SerialUsbContext.EXPORTABLE_PTY_ACTIVE,
                ArduinoTryCliFormatter.classify(true, idx, Set.of(USB), now));
    }

    @Test
    public void classifyPtyActiveWithoutPortInfoNotConnected() throws Exception {
        long now = System.currentTimeMillis();
        ManagerStatusIndex idx = parseManager(statusJsonPtyActiveNoListPorts());
        assertEquals(
                ArduinoTryCliFormatter.SerialUsbContext.USB_ATTACHED_NOT_SERIAL,
                ArduinoTryCliFormatter.classify(true, idx, Set.of(USB), now));
    }

    private static ManagerStatusIndex parseManager(String json) throws Exception {
        return ManagerStatusIndex.parseStatusResult(new JSONObject(json));
    }

    private static String statusJsonCandidate() {
        return "{"
                + "\"manager\":{"
                + "\"ping\":{\"ok\":true},"
                + "\"get_status\":{\"ok\":true,\"result\":{"
                + "\"devices\":[{\"usb_path\":\""
                + USB
                + "\",\"state\":\"candidate\","
                + "\"pty_path\":\"\",\"registration_id\":\"\","
                + "\"updated_at\":\"2026-01-01T00:00:00Z\",\"last_error\":\"\"}],"
                + "\"summary\":{\"active\":0,\"pending\":1}"
                + "}},"
                + "\"list_ports\":{\"ok\":true,\"result\":{\"ports\":[]}}"
                + "}"
                + "}";
    }

    private static String statusJsonPtyActiveWithPort() {
        return "{"
                + "\"manager\":{"
                + "\"ping\":{\"ok\":true},"
                + "\"get_status\":{\"ok\":true,\"result\":{"
                + "\"devices\":[{\"usb_path\":\""
                + USB
                + "\",\"state\":\"pty_active\","
                + "\"pty_path\":\"/dev/pts/2\",\"registration_id\":\"r1\","
                + "\"updated_at\":\""
                + java.time.Instant.now()
                + "\",\"last_error\":\"\"}],"
                + "\"summary\":{\"active\":1,\"pending\":0}"
                + "}},"
                + "\"list_ports\":{\"ok\":true,\"result\":{\"ports\":["
                + "{\"usb_path\":\""
                + USB
                + "\",\"pty_path\":\"/dev/pts/2\",\"bridge_pid\":7}"
                + "]}}"
                + "}"
                + "}";
    }

    private static String statusJsonPtyActiveNoListPorts() {
        return "{"
                + "\"manager\":{"
                + "\"ping\":{\"ok\":true},"
                + "\"get_status\":{\"ok\":true,\"result\":{"
                + "\"devices\":[{\"usb_path\":\""
                + USB
                + "\",\"state\":\"pty_active\","
                + "\"pty_path\":\"/dev/pts/2\",\"registration_id\":\"r1\","
                + "\"updated_at\":\""
                + java.time.Instant.now()
                + "\",\"last_error\":\"\"}],"
                + "\"summary\":{\"active\":1,\"pending\":0}"
                + "}},"
                + "\"list_ports\":{\"ok\":true,\"result\":{\"ports\":[]}}"
                + "}"
                + "}";
    }

    @Test
    public void commandsAlwaysPresentInConstants() {
        assertTrue(ArduinoTryCliFormatter.CMD_VERSION.contains("version"));
        assertTrue(ArduinoTryCliFormatter.CMD_BOARD_LIST.contains("board list"));
        assertTrue(ArduinoTryCliFormatter.CMD_HELP.contains("help"));
        assertFalse(ArduinoTryCliFormatter.CMD_VERSION.contains("RUN_COMMAND"));
    }
}