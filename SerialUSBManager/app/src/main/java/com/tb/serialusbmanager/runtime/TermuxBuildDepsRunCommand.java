package com.tb.serialusbmanager.runtime;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;
import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.util.Locale;

/** RUN_COMMAND probe/install for native build Termux packages (no ctl binary required). */
public final class TermuxBuildDepsRunCommand {

    private static final String TAG = "TermuxBuildDepsCmd";
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";

    static final long PKG_INSTALL_TIMEOUT_MS = 600_000L;

    private TermuxBuildDepsRunCommand() {
    }

    public static boolean dispatchProbe(Context context, String requestId) {
        String shell = probeShell(context.getApplicationContext().getPackageName(), requestId);
        return dispatchBash(context, requestId, shell, RuntimeConstants.SHORT_OP_TIMEOUT_MS);
    }

    /** Installs all required packages in one Termux session (no per-package APK updates). */
    public static boolean dispatchInstall(Context context, String requestId) {
        String shell = installShell(context.getApplicationContext().getPackageName(), requestId);
        return dispatchBash(context, requestId, shell, PKG_INSTALL_TIMEOUT_MS);
    }

    /** Installs a single {@link TermuxBuildDepsGate#REQUIRED_PKG_NAMES} entry and reports {@code install_one}. */
    public static boolean dispatchInstallOne(Context context, String requestId, String pkgName) {
        if (!isAllowedPkgName(pkgName)) {
            return false;
        }
        String shell =
                installOneShell(
                        context.getApplicationContext().getPackageName(), requestId, pkgName);
        return dispatchBash(context, requestId, shell, PKG_INSTALL_TIMEOUT_MS);
    }

    private static boolean isAllowedPkgName(String pkgName) {
        if (pkgName == null || pkgName.isEmpty()) {
            return false;
        }
        for (String allowed : TermuxBuildDepsGate.REQUIRED_PKG_NAMES) {
            if (allowed.equals(pkgName)) {
                return true;
            }
        }
        return false;
    }

    private static boolean dispatchBash(
            Context context, String requestId, String shell, long timeoutMs) {
        if (context == null || !RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        Context app = context.getApplicationContext();
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
        intent.setAction(TERMUX_RUN_COMMAND_ACTION);
        intent.putExtra(EXTRA_COMMAND_PATH, I1Constants.TERMUX_BASH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {"-c", shell});
        intent.putExtra(EXTRA_BACKGROUND, true);
        intent.putExtra(EXTRA_WORKDIR, I1Constants.TERMUX_HOME);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent);
            } else {
                app.startService(intent);
            }
            RuntimePendingRequests.registerOp(requestId, timeoutMs);
            RuntimeLastState.markPending(requestId);
            Log.i(TAG, "RUN_COMMAND build-deps dispatched id=" + requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "dispatch failed", e);
            return false;
        }
    }

    private static String probeBody() {
        return "P=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}\"; "
                + "PATH=\"$P/bin:$PATH\"; "
                + "MISSING=\"\"; "
                + "need() { command -v \"$1\" >/dev/null 2>&1 || MISSING=\"$MISSING $2\"; }; "
                + "need git git; need make make; need clang clang; need clang++ clang; "
                + "need pkg-config pkg-config; "
                + "pkg-config --exists libusb-1.0 2>/dev/null || MISSING=\"$MISSING libusb\"; "
                + "if [ -z \"${MISSING# }\" ]; then RJ='{\"installed\":true,\"action\":\"probe\"}'; "
                + "else RJ=\"{\\\"installed\\\":false,\\\"action\\\":\\\"probe\\\","
                + "\\\"missing\\\":\\\"${MISSING# }\\\"}\"; fi";
    }

    private static String probeShell(String packageName, String requestId) {
        return probeBody() + "; " + broadcastTail(packageName, requestId);
    }

    private static String installOneShell(String packageName, String requestId, String pkg) {
        return "P=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}\"; PATH=\"$P/bin:$PATH\"; "
                + "PKG="
                + pkg
                + "; "
                + "pkg install -y \"$PKG\" || true; "
                + "OK=false; "
                + "case \"$PKG\" in "
                + "git) command -v git >/dev/null 2>&1 && OK=true;; "
                + "make) command -v make >/dev/null 2>&1 && OK=true;; "
                + "clang) command -v clang >/dev/null 2>&1 && command -v clang++ >/dev/null 2>&1 "
                + "&& OK=true;; "
                + "pkg-config) command -v pkg-config >/dev/null 2>&1 && OK=true;; "
                + "libusb) pkg-config --exists libusb-1.0 2>/dev/null && OK=true;; "
                + "esac; "
                + "if [ \"$OK\" = true ]; then "
                + "RJ=\"{\\\"action\\\":\\\"install_one\\\",\\\"pkg\\\":\\\"$PKG\\\","
                + "\\\"installed\\\":true}\"; "
                + "else "
                + "RJ=\"{\\\"action\\\":\\\"install_one\\\",\\\"pkg\\\":\\\"$PKG\\\","
                + "\\\"installed\\\":false}\"; fi; "
                + broadcastTail(packageName, requestId);
    }

    private static String installShell(String packageName, String requestId) {
        String pkgs = String.join(" ", TermuxBuildDepsGate.REQUIRED_PKG_NAMES);
        return "P=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}\"; PATH=\"$P/bin:$PATH\"; "
                + "pkg install -y "
                + pkgs
                + " || true; "
                + "MISSING=\"\"; "
                + "need() { command -v \"$1\" >/dev/null 2>&1 || MISSING=\"$MISSING $2\"; }; "
                + "need git git; need make make; need clang clang; need clang++ clang; "
                + "need pkg-config pkg-config; "
                + "pkg-config --exists libusb-1.0 2>/dev/null || MISSING=\"$MISSING libusb\"; "
                + "if [ -z \"${MISSING# }\" ]; then RJ='{\"installed\":true,\"action\":\"install\"}'; "
                + "else RJ=\"{\\\"installed\\\":false,\\\"action\\\":\\\"install\\\","
                + "\\\"missing\\\":\\\"${MISSING# }\\\"}\"; fi; "
                + broadcastTail(packageName, requestId);
    }

    private static String broadcastTail(String packageName, String requestId) {
        return "AM=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}/bin/am\"; exec \"$AM\" broadcast -a "
                + RuntimeConstants.ACTION_TERMUX_RESPONSE
                + " -n "
                + receiverComponent(packageName)
                + " --es "
                + RuntimeConstants.EXTRA_PROTOCOL_VERSION
                + " "
                + RuntimeConstants.PROTOCOL_VERSION
                + " --es "
                + RuntimeConstants.EXTRA_REQUEST_ID
                + " "
                + requestId
                + " --es "
                + RuntimeConstants.EXTRA_KIND
                + " "
                + RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS
                + " --ez "
                + RuntimeConstants.EXTRA_OK
                + " true --es "
                + RuntimeConstants.EXTRA_RESULT_JSON
                + " \"$RJ\"";
    }

    private static String receiverComponent(String packageName) {
        return String.format(
                Locale.US,
                "%s/com.tb.serialusbmanager.runtime.RuntimeTermuxResponseReceiver",
                packageName);
    }
}