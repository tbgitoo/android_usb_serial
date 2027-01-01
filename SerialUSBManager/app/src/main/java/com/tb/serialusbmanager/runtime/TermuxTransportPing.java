package com.tb.serialusbmanager.runtime;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;
import com.tb.serialusbmanager.transport.RequestIdValidator;

/**
 * Confirms RUN_COMMAND using stock Termux {@code bash} + {@code am broadcast} — does not require
 * {@code serialusb-runtimectl} on disk (avoids Termux “regular file” errors during Install backend).
 */
public final class TermuxTransportPing {

    private static final String TAG = "TermuxTransportPing";
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";
    private static final String TERMUX_AM =
            "/data/data/com.termux/files/usr/bin/bin/am";

    private TermuxTransportPing() {
    }

    public static boolean dispatch(Context context, String requestId) {
        if (context == null || !RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        Context app = context.getApplicationContext();
        String shell = buildBroadcastShell(app.getPackageName(), requestId);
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
            RuntimePendingRequests.registerShortOp(requestId);
            RuntimeLastState.markPending(requestId);
            Log.i(TAG, "RUN_COMMAND transport ping dispatched id=" + requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "transport ping failed", e);
            return false;
        }
    }

    private static String buildBroadcastShell(String packageName, String requestId) {
        String receiver =
                packageName
                        + "/com.tb.serialusbmanager.runtime.RuntimeTermuxResponseReceiver";
        return "exec '"
                + TERMUX_AM
                + "' broadcast -a "
                + RuntimeConstants.ACTION_TERMUX_RESPONSE
                + " -n "
                + receiver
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
                + RuntimeConstants.KIND_TRANSPORT_PING
                + " --ez "
                + RuntimeConstants.EXTRA_OK
                + " true --es "
                + RuntimeConstants.EXTRA_RESULT_JSON
                + " '{}'";
    }
}