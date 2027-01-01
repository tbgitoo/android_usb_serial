package com.tb.serialusbmanager.ui;

import org.json.JSONException;
import org.json.JSONObject;

/** Parses I3 probe runtime_result JSON. */
public final class RuntimeProbeModel {

    public final boolean installationValid;
    public final boolean manifestPresent;
    public final boolean managerPingOk;
    public final boolean staleSocketSuspected;

    private RuntimeProbeModel(
            boolean installationValid,
            boolean manifestPresent,
            boolean managerPingOk,
            boolean staleSocketSuspected) {
        this.installationValid = installationValid;
        this.manifestPresent = manifestPresent;
        this.managerPingOk = managerPingOk;
        this.staleSocketSuspected = staleSocketSuspected;
    }

    public static RuntimeProbeModel empty() {
        return new RuntimeProbeModel(false, false, false, false);
    }

    public static RuntimeProbeModel parse(JSONObject probeResult) throws JSONException {
        if (probeResult == null) {
            return empty();
        }
        JSONObject availability = probeResult.optJSONObject("availability");
        if (availability == null) {
            boolean legacyPing = probeResult.optBoolean("manager_running_reachable", false);
            return new RuntimeProbeModel(false, probeResult.optBoolean("manifest_present", false),
                    legacyPing, false);
        }
        JSONObject installation = availability.optJSONObject("runtime_installation");
        JSONObject mgr = availability.optJSONObject("manager_ipc");
        boolean valid = installation != null && installation.optBoolean("valid", false);
        boolean manifest = probeResult.optBoolean("manifest_present", false);
        boolean ping = mgr != null && mgr.optBoolean("ping_ok", false);
        boolean stale = mgr != null && mgr.optBoolean("stale_socket_suspected", false);
        return new RuntimeProbeModel(valid, manifest, ping, stale);
    }
}