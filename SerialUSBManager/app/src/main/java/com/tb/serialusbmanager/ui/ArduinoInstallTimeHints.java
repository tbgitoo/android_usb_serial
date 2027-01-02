package com.tb.serialusbmanager.ui;

import android.content.Context;

import androidx.annotation.Nullable;

import com.tb.serialusbmanager.R;

import org.json.JSONObject;

/** Reference-tablet duration hints for I6 install progress (order-of-magnitude). */
final class ArduinoInstallTimeHints {

    private ArduinoInstallTimeHints() {}

    static String appendExpectedDuration(
            Context context, String stage, @Nullable JSONObject detail, String line) {
        if (line == null || line.isEmpty()) {
            return line;
        }
        Integer minutes = estimateMinutes(stage, detail);
        if (minutes == null) {
            return line;
        }
        return line + context.getString(R.string.arduino_progress_eta_minutes, minutes);
    }

    @Nullable
    private static Integer estimateMinutes(String stage, @Nullable JSONObject detail) {
        if (detail == null) {
            return null;
        }
        String phase = detail.optString("phase", "");
        switch (stage) {
            case "pkg_install":
                if (!"start".equals(phase)) {
                    return null;
                }
                return pkgMinutes(detail.optString("pkg", ""));
            case "component_unit":
                if ("done".equals(phase)) {
                    return null;
                }
                return componentMinutes(detail);
            case "git_download":
                if ("present".equals(phase)) {
                    return null;
                }
                return componentMinutes(detail);
            case "build":
            case "patch_apply":
            case "install_component":
            case "dfu_prepare":
                return componentMinutes(detail);
            default:
                return null;
        }
    }

    @Nullable
    private static Integer pkgMinutes(String pkg) {
        if ("golang".equals(pkg) || "autoconf".equals(pkg) || "automake".equals(pkg)) {
            return 1;
        }
        return null;
    }

    private static int componentMinutes(JSONObject detail) {
        String id = detail.optString("component", "");
        String name = detail.optString("name", "");
        if ("arduino_cli".equals(id) || "arduino-cli".equals(name)) {
            return 5;
        }
        if (!id.isEmpty() || !name.isEmpty()) {
            return 1;
        }
        return 1;
    }
}