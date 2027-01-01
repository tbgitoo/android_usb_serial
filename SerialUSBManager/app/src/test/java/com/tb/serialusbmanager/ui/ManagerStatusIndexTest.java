package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class ManagerStatusIndexTest {

    @Test
    public void parsesGetStatusBundle() throws Exception {
        String json =
                "{"
                        + "\"manager\":{"
                        + "\"ping\":{\"ok\":true},"
                        + "\"get_status\":{\"ok\":true,\"result\":{"
                        + "\"devices\":[{\"usb_path\":\"/dev/bus/usb/001/002\",\"state\":\"candidate\","
                        + "\"pty_path\":\"\",\"registration_id\":\"\",\"updated_at\":\"2026-01-01T00:00:00Z\","
                        + "\"last_error\":\"\"}],"
                        + "\"summary\":{\"active\":1,\"pending\":0}"
                        + "}},"
                        + "\"list_ports\":{\"ok\":true,\"result\":{\"ports\":[]}}"
                        + "}"
                        + "}";
        ManagerStatusIndex idx = ManagerStatusIndex.parseStatusResult(new JSONObject(json));
        assertTrue(idx.managerReachable);
        assertEquals(1, idx.summaryActive);
        ManagerStatusIndex.DeviceRow row = idx.rowForPath("/dev/bus/usb/001/002");
        assertNotNull(row);
        assertEquals("candidate", row.state);
    }
}