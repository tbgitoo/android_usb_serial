package com.tb.serialusbmanager.runtime;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;
import com.tb.serialusbmanager.transport.RequestIdValidator;

/** RUN_COMMAND probe/install for Termux {@code termux-api} package (no ctl binary required). */
public final class TermuxApiPackageRunCommand {

    private static final String TAG = "TermuxApiPkgCmd";
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";

    static final long PKG_INSTALL_TIMEOUT_MS = 300_000L;

    private TermuxApiPackageRunCommand() {
    }

    public static boolean dispatchProbe(Context context, String requestId) {
        String shell = probeShell(context.getApplicationContext().getPackageName(), requestId);
        return dispatchBash(context, requestId, shell, RuntimeConstants.SHORT_OP_TIMEOUT_MS);
    }

    public static boolean dispatchInstall(Context context, String requestId) {
        String shell = installShell(context.getApplicationContext().getPackageName(), requestId);
        return dispatchBash(context, requestId, shell, PKG_INSTALL_TIMEOUT_MS);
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
            Log.i(TAG, "RUN_COMMAND termux-api pkg dispatched id=" + requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "dispatch failed", e);
            return false;
        }
    }

    private static String probeShell(String packageName, String requestId) {
        return "set -e; P=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}\"; AM=\"$P/bin/am\"; "
                + "if [ -x \"$P/bin/termux-usb\" ]; then RJ='{\"installed\":true}'; "
                + "else RJ='{\"installed\":false}'; fi; "
                + "exec \"$AM\" broadcast -a "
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
                + RuntimeConstants.KIND_TERMUX_API_PKG_STATUS
                + " --ez "
                + RuntimeConstants.EXTRA_OK
                + " true --es "
                + RuntimeConstants.EXTRA_RESULT_JSON
                + " \"$RJ\"";
    }

    private static String installShell(String packageName, String requestId) {
        return "P=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}\"; AM=\"$P/bin/am\"; "
                + "pkg install -y termux-api || true; "
                + "if [ -x \"$P/bin/termux-usb\" ]; then RJ='{\"installed\":true,\"action\":\"install\"}'; "
                + "else RJ='{\"installed\":false,\"action\":\"install\"}'; fi; "
                + "exec \"$AM\" broadcast -a "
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
                + RuntimeConstants.KIND_TERMUX_API_PKG_STATUS
                + " --ez "
                + RuntimeConstants.EXTRA_OK
                + " true --es "
                + RuntimeConstants.EXTRA_RESULT_JSON
                + " \"$RJ\"";
    }

    private static String receiverComponent(String packageName) {
        return packageName + "/com.tb.serialusbmanager.runtime.RuntimeTermuxResponseReceiver";
    }
}