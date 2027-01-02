package com.tb.serialusbmanager.ui;

import android.content.Context;

import com.tb.serialusbmanager.R;

import org.json.JSONArray;
import org.json.JSONObject;

/** Per-component Arduino I6 status for the Info dialog. */
public final class ArduinoInfoFormatter {

    private static final String[] COMPONENT_IDS = {
        "arduino_cli",
        "serial_monitor",
        "serial_discovery",
        "mdns_discovery",
        "dfu_discovery",
        "ctags"
    };

    private ArduinoInfoFormatter() {}

    public static String format(Context context, JSONObject probe) {
        if (probe == null) {
            return context.getString(R.string.arduino_info_no_probe);
        }
        StringBuilder sb = new StringBuilder();
        boolean healthy = probe.optBoolean("healthy", false);
        boolean partial = probe.optBoolean("partial_installation", false);
        if (healthy) {
            sb.append(context.getString(R.string.arduino_info_overall_valid)).append("\n\n");
        } else if (partial) {
            sb.append(context.getString(R.string.arduino_info_overall_partial)).append("\n\n");
        } else {
            sb.append(context.getString(R.string.arduino_info_overall_missing)).append("\n\n");
        }
        sb.append(context.getString(R.string.arduino_info_components_header)).append("\n");
        JSONObject installed = probe.optJSONObject("installed");
        for (String id : COMPONENT_IDS) {
            String label = componentLabel(id);
            JSONObject row = installed != null ? installed.optJSONObject(id) : null;
            sb.append("• ").append(label).append(": ").append(componentStatus(context, row)).append("\n");
        }
        JSONObject cfg = probe.optJSONObject("arduino_cli_config");
        if (cfg != null) {
            sb.append("\n");
            sb.append(context.getString(R.string.arduino_info_config_line))
                    .append(
                            cfg.optBoolean("present", false)
                                    ? context.getString(R.string.arduino_info_yes)
                                    : context.getString(R.string.arduino_info_no));
            if (cfg.optBoolean("present", false)) {
                String data = cfg.optString("directories_data", "");
                if (!data.isEmpty()) {
                    sb.append("\n  directories.data: ").append(data);
                }
            }
        }
        sb.append("\n\n");
        sb.append(
                context.getString(
                        R.string.arduino_info_manifest_line,
                        probe.optBoolean("manifest_present", false)
                                ? context.getString(R.string.arduino_info_yes)
                                : context.getString(R.string.arduino_info_no)));
        JSONArray errors = probe.optJSONArray("errors");
        if (errors != null && errors.length() > 0) {
            sb.append("\n\n").append(context.getString(R.string.arduino_info_errors_header)).append("\n");
            for (int i = 0; i < errors.length(); i++) {
                sb.append("• ").append(errors.optString(i, "")).append("\n");
            }
        }
        String ctl = probe.optString("arduino_ctl_version", "");
        if (!ctl.isEmpty()) {
            sb.append("\n").append(context.getString(R.string.arduino_info_ctl_version, ctl));
        }
        return sb.toString().trim();
    }

    private static String componentLabel(String id) {
        switch (id) {
            case "arduino_cli":
                return "arduino-cli";
            case "serial_monitor":
                return "serial-monitor";
            case "serial_discovery":
                return "serial-discovery";
            case "mdns_discovery":
                return "mdns-discovery";
            case "dfu_discovery":
                return "dfu-discovery";
            case "ctags":
                return "ctags";
            default:
                return id;
        }
    }

    private static String componentStatus(Context context, JSONObject row) {
        if (row == null || !row.optBoolean("present", false)) {
            return context.getString(R.string.arduino_info_component_not_installed);
        }
        String version = row.optString("version", "").trim();
        String versionSuffix = version.isEmpty() ? "" : " (" + version + ")";
        if (!row.optBoolean("executable", false)) {
            return context.getString(R.string.arduino_info_component_not_executable) + versionSuffix;
        }
        return context.getString(R.string.arduino_info_component_installed) + versionSuffix;
    }

    static boolean anyComponentPresent(JSONObject probe) {
        if (probe == null) {
            return false;
        }
        JSONObject installed = probe.optJSONObject("installed");
        if (installed == null) {
            return false;
        }
        for (String id : COMPONENT_IDS) {
            JSONObject row = installed.optJSONObject(id);
            if (row != null && row.optBoolean("present", false)) {
                return true;
            }
        }
        return false;
    }
}