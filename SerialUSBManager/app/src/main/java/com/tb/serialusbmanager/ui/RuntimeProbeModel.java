package com.tb.serialusbmanager.ui;

import org.json.JSONException;
import org.json.JSONObject;

/** Parses I3 probe runtime_result JSON. */
public final class RuntimeProbeModel {

    public final boolean installationValid;
    public final boolean manifestPresent;
    public final boolean managerPingOk;
    public final boolean staleSocketSuspected;
    public final String gitHead;
    public final String manifestCommit;
    public final String runtimectlVersion;

    private RuntimeProbeModel(
            boolean installationValid,
            boolean manifestPresent,
            boolean managerPingOk,
            boolean staleSocketSuspected,
            String gitHead,
            String manifestCommit,
            String runtimectlVersion) {
        this.installationValid = installationValid;
        this.manifestPresent = manifestPresent;
        this.managerPingOk = managerPingOk;
        this.staleSocketSuspected = staleSocketSuspected;
        this.gitHead = gitHead == null ? "" : gitHead;
        this.manifestCommit = manifestCommit == null ? "" : manifestCommit;
        this.runtimectlVersion = runtimectlVersion == null ? "" : runtimectlVersion;
    }

    public static RuntimeProbeModel empty() {
        return new RuntimeProbeModel(false, false, false, false, "", "", "");
    }

    public static RuntimeProbeModel applyPartialResult(JSONObject result, RuntimeProbeModel base) {
        if (result == null) {
            return base == null ? empty() : base;
        }
        RuntimeProbeModel seed = base == null ? empty() : base;
        JSONObject mgr = result.optJSONObject("manager_ipc");
        JSONObject inst = result.optJSONObject("installation");
        if (mgr == null && inst == null) {
            return seed;
        }
        boolean valid = seed.installationValid;
        boolean manifest = seed.manifestPresent;
        boolean ping = seed.managerPingOk;
        boolean stale = seed.staleSocketSuspected;
        if (inst != null) {
            valid = inst.optBoolean("valid", valid);
            manifest = inst.optBoolean("manifest_present", manifest);
        }
        if (mgr != null) {
            ping = mgr.optBoolean("ping_ok", ping);
            stale = mgr.optBoolean("stale_socket_suspected", stale);
        }
        return new RuntimeProbeModel(
                valid, manifest, ping, stale, seed.gitHead, seed.manifestCommit, seed.runtimectlVersion);
    }

    public static RuntimeProbeModel parse(JSONObject probeResult) throws JSONException {
        if (probeResult == null) {
            return empty();
        }
        String gitHead = probeResult.optString("git_head", "");
        String ctlVer = probeResult.optString("runtimectl_version", "");
        JSONObject manifest = probeResult.optJSONObject("manifest");
        String manifestCommit = manifest != null ? manifest.optString("commit", "") : "";
        JSONObject availability = probeResult.optJSONObject("availability");
        if (availability == null) {
            boolean legacyPing = probeResult.optBoolean("manager_running_reachable", false);
            return new RuntimeProbeModel(
                    false,
                    probeResult.optBoolean("manifest_present", false),
                    legacyPing,
                    false,
                    gitHead,
                    manifestCommit,
                    ctlVer);
        }
        JSONObject installation = availability.optJSONObject("runtime_installation");
        JSONObject mgr = availability.optJSONObject("manager_ipc");
        boolean valid = installation != null && installation.optBoolean("valid", false);
        boolean manifestPresent = probeResult.optBoolean("manifest_present", false);
        boolean ping = mgr != null && mgr.optBoolean("ping_ok", false);
        boolean stale = mgr != null && mgr.optBoolean("stale_socket_suspected", false);
        return new RuntimeProbeModel(
                valid, manifestPresent, ping, stale, gitHead, manifestCommit, ctlVer);
    }
}