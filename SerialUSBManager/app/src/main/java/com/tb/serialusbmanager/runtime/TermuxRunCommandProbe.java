package com.tb.serialusbmanager.runtime;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;

/** Lightweight RUN_COMMAND with pending intent — detects {@code allow-external-apps} without ctl. */
public final class TermuxRunCommandProbe {

    private static final String TAG = "TermuxRunCommandProbe";
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";
    private static final String EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT";
    private static final int PROBE_PENDING_INTENT_REQUEST_CODE = 0x5301;

    private TermuxRunCommandProbe() {
    }

    public static void dispatch(Context context) {
        Context app = context.getApplicationContext();
        Intent callback =
                new Intent(app, TermuxRunCommandProbeReceiver.class)
                        .setAction(TermuxRunCommandProbeReceiver.ACTION_PROBE_RESULT);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        PendingIntent pending =
                PendingIntent.getBroadcast(
                        app, PROBE_PENDING_INTENT_REQUEST_CODE, callback, flags);

        Intent intent = new Intent();
        intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
        intent.setAction(TERMUX_RUN_COMMAND_ACTION);
        intent.putExtra(EXTRA_COMMAND_PATH, I1Constants.TERMUX_BASH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {"-c", "exit 0"});
        intent.putExtra(EXTRA_BACKGROUND, true);
        intent.putExtra(EXTRA_WORKDIR, I1Constants.TERMUX_HOME);
        intent.putExtra(EXTRA_PENDING_INTENT, pending);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent);
            } else {
                app.startService(intent);
            }
            Log.i(TAG, "RUN_COMMAND transport probe dispatched");
        } catch (Exception e) {
            Log.w(TAG, "RUN_COMMAND transport probe failed", e);
            TermuxTransportGate.onProbeResult(bundleErrmsg(e.getMessage()));
        }
    }

    private static android.os.Bundle bundleErrmsg(String msg) {
        android.os.Bundle b = new android.os.Bundle();
        b.putInt("err", 1);
        b.putString("errmsg", msg == null ? "" : msg);
        return b;
    }
}