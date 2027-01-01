package com.tb.serialusbmanager.ui;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Maps manager GET_STATUS / LIST_PORTS by usb_path (I2 bundle). */
public final class ManagerStatusIndex {

    public static final class PortInfo {
        public final int bridgePid;
        public final String ptyPath;

        PortInfo(int bridgePid, String ptyPath) {
            this.bridgePid = bridgePid;
            this.ptyPath = ptyPath;
        }
    }

    public static final class DeviceRow {
        public final String usbPath;
        public final String state;
        public final String ptyPath;
        public final String registrationId;
        public final String updatedAt;
        public final String lastError;
        public final PortInfo portInfo;

        DeviceRow(
                String usbPath,
                String state,
                String ptyPath,
                String registrationId,
                String updatedAt,
                String lastError,
                PortInfo portInfo) {
            this.usbPath = usbPath;
            this.state = state;
            this.ptyPath = ptyPath;
            this.registrationId = registrationId;
            this.updatedAt = updatedAt;
            this.lastError = lastError;
            this.portInfo = portInfo;
        }
    }

    public final boolean managerReachable;
    public final int summaryActive;
    public final int summaryPending;
    public final Map<String, DeviceRow> byPath;

    private ManagerStatusIndex(
            boolean managerReachable, int active, int pending, Map<String, DeviceRow> byPath) {
        this.managerReachable = managerReachable;
        this.summaryActive = active;
        this.summaryPending = pending;
        this.byPath = byPath;
    }

    public static ManagerStatusIndex empty() {
        return new ManagerStatusIndex(false, 0, 0, new HashMap<>());
    }

    public static ManagerStatusIndex parseStatusResult(JSONObject statusResult) throws JSONException {
        if (statusResult == null) {
            return empty();
        }
        JSONObject manager = statusResult.optJSONObject("manager");
        if (manager == null) {
            return empty();
        }
        JSONObject ping = manager.optJSONObject("ping");
        boolean reachable = ping != null && ping.optBoolean("ok", false);
        Map<String, PortInfo> ports = parsePorts(manager.optJSONObject("list_ports"));
        Map<String, DeviceRow> rows = new HashMap<>();
        JSONObject gs = manager.optJSONObject("get_status");
        int active = 0;
        int pending = 0;
        if (gs != null && gs.optBoolean("ok", false)) {
            JSONObject result = gs.optJSONObject("result");
            if (result != null) {
                JSONObject summary = result.optJSONObject("summary");
                if (summary != null) {
                    active = summary.optInt("active", 0);
                    pending = summary.optInt("pending", 0);
                }
                JSONArray devices = result.optJSONArray("devices");
                if (devices != null) {
                    for (int i = 0; i < devices.length(); i++) {
                        JSONObject d = devices.getJSONObject(i);
                        String path = d.optString("usb_path", "");
                        if (path.isEmpty()) {
                            continue;
                        }
                        String state = d.optString("state", "");
                        PortInfo pi = "pty_active".equals(state) ? ports.get(path) : null;
                        rows.put(
                                path,
                                new DeviceRow(
                                        path,
                                        state,
                                        d.optString("pty_path", ""),
                                        d.optString("registration_id", ""),
                                        d.optString("updated_at", ""),
                                        d.optString("last_error", ""),
                                        pi));
                    }
                }
            }
        }
        return new ManagerStatusIndex(reachable, active, pending, rows);
    }

    private static Map<String, PortInfo> parsePorts(JSONObject listPorts) throws JSONException {
        Map<String, PortInfo> out = new HashMap<>();
        if (listPorts == null || !listPorts.optBoolean("ok", false)) {
            return out;
        }
        JSONObject result = listPorts.optJSONObject("result");
        if (result == null) {
            return out;
        }
        JSONArray ports = result.optJSONArray("ports");
        if (ports == null) {
            return out;
        }
        for (int i = 0; i < ports.length(); i++) {
            JSONObject p = ports.getJSONObject(i);
            String path = p.optString("usb_path", "");
            if (!path.isEmpty()) {
                out.put(path, new PortInfo(p.optInt("bridge_pid", 0), p.optString("pty_path", "")));
            }
        }
        return out;
    }

    public DeviceRow rowForPath(String apkPath) {
        return byPath.get(apkPath);
    }

    /** Drop cached rows for devices no longer in the APK USB enumeration (unplug). */
    public ManagerStatusIndex retainOnlyUsbPaths(java.util.Set<String> usbPaths) {
        if (usbPaths == null || usbPaths.isEmpty()) {
            return new ManagerStatusIndex(managerReachable, 0, 0, new HashMap<>());
        }
        Map<String, DeviceRow> kept = new HashMap<>();
        for (String path : usbPaths) {
            DeviceRow row = byPath.get(path);
            if (row != null) {
                kept.put(path, row);
            }
        }
        return new ManagerStatusIndex(managerReachable, summaryActive, summaryPending, kept);
    }
}