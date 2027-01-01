package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.content.pm.PackageManager;

import com.tb.serialusbmanager.runtime.TermuxApiPackageGate;
import com.tb.serialusbmanager.runtime.TermuxBuildDepsGate;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Human-readable runtime / backend versions for the Info dialog. */
public final class RuntimeInfoFormatter {

    private RuntimeInfoFormatter() {
    }

    public static String format(
            Context context,
            String lastProbeJson,
            RuntimeProbeModel probe,
            String apkPinCommit) {
        StringBuilder sb = new StringBuilder();
        sb.append(section("APK (packaged pin)"));
        sb.append(line("Commit", ApkRuntimeSourcePin.shortRef(apkPinCommit)));
        if (apkPinCommit != null && !apkPinCommit.isEmpty()) {
            sb.append(line("Commit (full)", apkPinCommit));
        }

        sb.append(section("Android apps"));
        sb.append(
                line(
                        "Termux",
                        packageLabel(context, TermuxRuntimePrerequisites.TERMUX_PACKAGE)));
        sb.append(
                line(
                        "Termux:API",
                        packageLabel(context, TermuxRuntimePrerequisites.TERMUX_API_PACKAGE)));
        sb.append(line("termux-api (pkg)", termuxApiPkgLine(context)));

        sb.append(section("Termux build toolchain"));
        sb.append(line("git, make, clang, …", buildDepsLine()));

        sb.append(section("android_usb_serial (on device)"));
        if (probe != null) {
            sb.append(line("Installation valid", probe.installationValid ? "yes" : "no"));
            sb.append(line("Manifest present", probe.manifestPresent ? "yes" : "no"));
            sb.append(line("Git HEAD", displayRef(probe.gitHead)));
            sb.append(line("Manifest commit", displayRef(probe.manifestCommit)));
            sb.append(line("runtimectl", probe.runtimectlVersion.isEmpty() ? "—" : probe.runtimectlVersion));
            sb.append(line("Manager PING", probe.managerPingOk ? "OK" : "down"));
            if (ApkRuntimeSourcePin.driftFromDeployed(apkPinCommit, probe.gitHead)) {
                sb.append("\nUpdate available: device checkout differs from APK pin.\n");
            }
        }

        appendProbeDetail(sb, lastProbeJson);
        return sb.toString().trim();
    }

    private static String termuxApiPkgLine(Context context) {
        if (!TermuxRuntimePrerequisites.isTermuxApiAppInstalled(context)) {
            return "app not installed";
        }
        if (TermuxApiPackageGate.isInstalled()) {
            return "app + termux-api package OK";
        }
        return "app installed; termux-api package missing";
    }

    private static String buildDepsLine() {
        if (TermuxBuildDepsGate.isInstalled()) {
            return String.join(", ", TermuxBuildDepsGate.REQUIRED_PKG_NAMES) + " — OK";
        }
        if (TermuxBuildDepsGate.isInstallInFlight()) {
            return "installing…";
        }
        return "missing or not verified";
    }

    private static void appendProbeDetail(StringBuilder sb, String lastProbeJson) {
        if (lastProbeJson == null || lastProbeJson.isEmpty()) {
            sb.append(section("Probe detail"));
            sb.append("No probe JSON yet — tap Info again after Refresh.\n");
            return;
        }
        try {
            JSONObject root = new JSONObject(lastProbeJson);
            JSONObject probe = root.optJSONObject("probe");
            if (probe == null && root.has("availability")) {
                probe = root;
            }
            if (probe == null) {
                return;
            }
            JSONArray errors = null;
            JSONObject avail = probe.optJSONObject("availability");
            if (avail != null) {
                JSONObject inst = avail.optJSONObject("runtime_installation");
                if (inst != null) {
                    errors = inst.optJSONArray("errors");
                }
            }
            if (errors != null && errors.length() > 0) {
                sb.append(section("Installation notes"));
                for (int i = 0; i < errors.length(); i++) {
                    sb.append("• ").append(errors.optString(i)).append('\n');
                }
            }
            JSONObject installed = probe.optJSONObject("installed");
            if (installed != null) {
                sb.append(section("Installed components"));
                JSONArray names = installed.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String id = names.optString(i);
                        JSONObject c = installed.optJSONObject(id);
                        if (c == null) {
                            continue;
                        }
                        boolean present = c.optBoolean("present", false);
                        String sha = c.optString("sha256", "");
                        String shortSha =
                                sha.length() >= 8 ? sha.substring(0, 8) + "…" : sha;
                        sb.append(
                                String.format(
                                        Locale.US,
                                        "• %s: %s sha %s\n",
                                        id,
                                        present ? "present" : "missing",
                                        shortSha));
                    }
                }
            }
        } catch (Exception ignored) {
            sb.append(section("Probe detail (raw)"));
            sb.append(lastProbeJson).append('\n');
        }
    }

    private static String packageLabel(Context context, String packageName) {
        PackageManager pm = context.getPackageManager();
        try {
            String ver = pm.getPackageInfo(packageName, 0).versionName;
            return ver != null ? ver : packageName;
        } catch (PackageManager.NameNotFoundException e) {
            return "not installed";
        }
    }

    private static String displayRef(String ref) {
        if (ref == null || ref.isEmpty()) {
            return "—";
        }
        return ApkRuntimeSourcePin.shortRef(ref) + " (" + ref + ")";
    }

    private static String section(String title) {
        return "\n" + title + "\n";
    }

    private static String line(String label, String value) {
        return label + ": " + value + "\n";
    }
}