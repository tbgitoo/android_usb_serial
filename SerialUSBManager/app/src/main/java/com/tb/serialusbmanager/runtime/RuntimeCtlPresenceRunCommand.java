package com.tb.serialusbmanager.runtime;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;
import com.tb.serialusbmanager.transport.RequestIdValidator;

/** Filesystem check via Termux {@code bash} — does not execute {@code serialusb-runtimectl}. */
public final class RuntimeCtlPresenceRunCommand {

    private static final String TAG = "RuntimeCtlPresenceCmd";
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";

    private RuntimeCtlPresenceRunCommand() {
    }

    public static boolean dispatchProbe(Context context, String requestId) {
        if (context == null || !RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        Context app = context.getApplicationContext();
        String shell = probeShell(app.getPackageName(), requestId);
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
            Log.i(TAG, "RUN_COMMAND ctl presence probe dispatched id=" + requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "ctl presence probe failed", e);
            return false;
        }
    }

    private static String probeShell(String packageName, String requestId) {
        String ctl = I1Constants.RUNTIMECTL_PATH;
        String main = I1Constants.LIB_SERIALUSB + "/serialusb_runtimectl_main.py";
        return "CTL=\""
                + ctl
                + "\"; MAIN=\""
                + main
                + "\"; AM=\"${PREFIX:-"
                + I1Constants.TERMUX_PREFIX
                + "}/bin/am\"; "
                + "if [ -x \"$CTL\" ] && [ -f \"$MAIN\" ]; then RJ='{\"present\":true}'; "
                + "else RJ='{\"present\":false}'; fi; "
                + "exec \"$AM\" broadcast -a "
                + RuntimeConstants.ACTION_TERMUX_RESPONSE
                + " -n "
                + packageName
                + "/com.tb.serialusbmanager.runtime.RuntimeTermuxResponseReceiver"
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
                + RuntimeConstants.KIND_RUNTIME_CTL_PRESENCE
                + " --ez "
                + RuntimeConstants.EXTRA_OK
                + " true --es "
                + RuntimeConstants.EXTRA_RESULT_JSON
                + " \"$RJ\"";
    }
}