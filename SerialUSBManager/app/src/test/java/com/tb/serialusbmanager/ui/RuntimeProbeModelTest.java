package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class RuntimeProbeModelTest {

    @Test
    public void applyPartialResult_updatesManagerPing() throws Exception {
        JSONObject body =
                new JSONObject(
                        "{\"manager_ipc\":{\"ping_ok\":true},\"installation\":{\"valid\":true,"
                                + "\"manifest_present\":true}}");
        RuntimeProbeModel updated =
                RuntimeProbeModel.applyPartialResult(body, RuntimeProbeModel.empty());
        assertTrue(updated.installationValid);
        assertTrue(updated.manifestPresent);
        assertTrue(updated.managerPingOk);
    }

    @Test
    public void applyPartialResult_keepsBaseWhenNoPartialKeys() throws Exception {
        JSONObject probe =
                new JSONObject(
                        "{\"manifest_present\":true,\"availability\":{\"runtime_installation\":"
                                + "{\"valid\":true},\"manager_ipc\":{\"ping_ok\":false}}}");
        RuntimeProbeModel base = RuntimeProbeModel.parse(probe);
        RuntimeProbeModel same =
                RuntimeProbeModel.applyPartialResult(new JSONObject("{}"), base);
        assertTrue(same.installationValid);
        assertFalse(same.managerPingOk);
    }
}