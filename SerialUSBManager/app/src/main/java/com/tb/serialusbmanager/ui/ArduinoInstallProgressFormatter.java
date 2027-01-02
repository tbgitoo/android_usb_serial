package com.tb.serialusbmanager.ui;

import android.content.Context;

import androidx.annotation.Nullable;

import com.tb.serialusbmanager.R;

import org.json.JSONObject;

/** Maps {@code arduino-runtimectl-op.json} progress to tablet-readable lines. */
public final class ArduinoInstallProgressFormatter {

    private ArduinoInstallProgressFormatter() {}

    public static String format(Context context, JSONObject opRec) {
        JSONObject current = opRec.optJSONObject("current");
        if (current == null) {
            return fallback(context, opRec);
        }
        String stage = current.optString("stage", "");
        JSONObject detail = current.optJSONObject("detail");
        String line = formatStage(context, stage, detail);
        if (line == null || line.isEmpty()) {
            return fallback(context, opRec);
        }
        String state = opRec.optString("state", "");
        if ("running".equals(state) || "pending".equals(state)) {
            return line;
        }
        return line + " (" + state + ")";
    }

    private static String fallback(Context context, JSONObject opRec) {
        String op = opRec.optString("op", "arduino_install");
        String state = opRec.optString("state", "");
        return context.getString(R.string.arduino_progress_fallback, op, state);
    }

    @Nullable
    private static String formatStage(Context context, String stage, @Nullable JSONObject detail) {
        if (detail == null) {
            detail = new JSONObject();
        }
        String name = detail.optString("name", detail.optString("component", ""));
        int step = detail.optInt("step", 0);
        int total = detail.optInt("total", 0);
        String stepPrefix =
                step > 0 && total > 0
                        ? context.getString(R.string.arduino_progress_step_prefix, step, total)
                        : "";
        switch (stage) {
            case "git_download":
                {
                    String repo = detail.optString("repo", name);
                    String commit = shorten(detail.optString("commit", ""));
                    String phase = detail.optString("phase", "");
                    if ("present".equals(phase)) {
                        return stepPrefix
                                + context.getString(
                                        R.string.arduino_progress_git_present, repo, commit);
                    }
                    if ("clone".equals(phase)) {
                        return stepPrefix
                                + context.getString(
                                        R.string.arduino_progress_git_clone, repo, commit);
                    }
                    if ("fetch".equals(phase)) {
                        return stepPrefix
                                + context.getString(
                                        R.string.arduino_progress_git_fetch, repo, commit);
                    }
                    if ("checkout".equals(phase)) {
                        return stepPrefix
                                + context.getString(
                                        R.string.arduino_progress_git_checkout, repo, commit);
                    }
                    return stepPrefix
                            + context.getString(
                                    R.string.arduino_progress_git_generic, repo, commit);
                }
            case "patch_apply":
                return stepPrefix
                        + context.getString(
                                R.string.arduino_progress_patch,
                                detail.optString("patch_id", ""),
                                detail.optString("repo", name));
            case "build":
                {
                    String kind = detail.optString("kind", "");
                    String buildStage = detail.optString("stage", "");
                    if (!buildStage.isEmpty()) {
                        return stepPrefix
                                + context.getString(
                                        R.string.arduino_progress_build_stage,
                                        displayName(context, name, detail),
                                        buildStage);
                    }
                    return stepPrefix
                            + context.getString(
                                    R.string.arduino_progress_build,
                                    displayName(context, name, detail),
                                    kind.isEmpty() ? "native" : kind);
                }
            case "dfu_prepare":
                return stepPrefix
                        + context.getString(
                                R.string.arduino_progress_dfu_prepare,
                                detail.optString("repo", "dfu-discovery"));
            case "install_component":
                return stepPrefix
                        + context.getString(
                                R.string.arduino_progress_install_component,
                                displayName(context, name, detail));
            case "component_unit":
                if ("done".equals(detail.optString("phase", ""))) {
                    return stepPrefix
                            + context.getString(
                                    R.string.arduino_progress_unit_done,
                                    displayName(context, name, detail));
                }
                return stepPrefix
                        + context.getString(
                                R.string.arduino_progress_unit_start,
                                displayName(context, name, detail));
            case "pkg_install":
                {
                    String pkg = detail.optString("pkg", "");
                    String phase = detail.optString("phase", "");
                    if ("skip".equals(phase)) {
                        return context.getString(R.string.arduino_progress_pkg_skip);
                    }
                    if ("done".equals(phase)) {
                        return stepPrefix
                                + context.getString(R.string.arduino_progress_pkg_done, pkg);
                    }
                    if ("failed".equals(phase)) {
                        return stepPrefix
                                + context.getString(R.string.arduino_progress_pkg_failed, pkg);
                    }
                    return stepPrefix
                            + context.getString(R.string.arduino_progress_pkg_start, pkg);
                }
            case "backup":
                return context.getString(R.string.arduino_progress_backup);
            case "arduino_config_create":
            case "arduino_config_repair":
                return context.getString(R.string.arduino_progress_config);
            default:
                if (!stage.isEmpty()) {
                    return stepPrefix + stage;
                }
                return null;
        }
    }

    private static String displayName(Context context, String name, JSONObject detail) {
        if (name != null && !name.isEmpty()) {
            return name;
        }
        String component = detail.optString("component", "");
        if (!component.isEmpty()) {
            return component;
        }
        return context.getString(R.string.arduino_progress_unknown_component);
    }

    private static String shorten(String commit) {
        if (commit == null || commit.length() <= 12) {
            return commit == null ? "" : commit;
        }
        return commit.substring(0, 12);
    }
}