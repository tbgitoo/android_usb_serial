package com.tb.serialusbmanager.experiment;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/**
 * A4-T proof of concept: start Termux {@code RunCommandService} with a fixed script + JSON stdin.
 */
public final class A4tRunCommandDeliveryProbe {

    private static final String TAG = "A4tRunCommandProbe";

    static final String ACTION_DELIVERY_PROBE =
            "com.tb.serialusbmanager.experiment.RUN_COMMAND_DELIVERY_PROBE";

    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";

    /** Fixed observer script deployed under Termux {@code $HOME} (not configurable via Intent). */
    static final String RECEIVER_SCRIPT_PATH =
            "/data/data/com.termux/files/home/a4t-runcommand-receiver.sh";

    static final String FIXED_REQUEST_ID = "probe001";
    static final String FIXED_JSON_PAYLOAD = "{\"test\":\"hello\"}";

    private A4tRunCommandDeliveryProbe() {
    }

    static void sendFixedDeliveryProbe(Context context) {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
        intent.setAction(TERMUX_RUN_COMMAND_ACTION);
        intent.putExtra(EXTRA_COMMAND_PATH, RECEIVER_SCRIPT_PATH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {FIXED_REQUEST_ID});
        intent.putExtra(EXTRA_STDIN, FIXED_JSON_PAYLOAD);
        intent.putExtra(EXTRA_BACKGROUND, true);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            Log.i(TAG, "start RunCommandService requested path=" + RECEIVER_SCRIPT_PATH);
        } catch (Exception e) {
            Log.e(TAG, "start RunCommandService failed: " + e, e);
        }
    }
}