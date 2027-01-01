package com.tb.serialusbmanager.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.Nullable;

/** Receives Termux RUN_COMMAND pending-intent probe results (allow-external-apps detection). */
public class TermuxRunCommandProbeReceiver extends BroadcastReceiver {

    static final String ACTION_PROBE_RESULT =
            "com.tb.serialusbmanager.runtime.TERMUX_RUN_COMMAND_PROBE_RESULT";

    private static final String TAG = "TermuxRunCmdProbeRx";
    private static final String RESULT_BUNDLE_KEY = "result";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_PROBE_RESULT.equals(intent.getAction())) {
            return;
        }
        final PendingResult pending = goAsync();
        Bundle result = extractResultBundle(intent);
        TermuxTransportGate.onProbeResult(result);
        int errLogged = result != null ? result.getInt("err", result.getInt("exitCode", -1)) : -1;
        Log.i(TAG, "probe result err=" + errLogged + " bundle=" + (result != null));
        pending.finish();
    }

    @Nullable
    static Bundle extractResultBundle(Intent intent) {
        Bundle nested = intent.getBundleExtra(RESULT_BUNDLE_KEY);
        if (nested != null) {
            return nested;
        }
        Bundle extras = intent.getExtras();
        if (extras == null) {
            return null;
        }
        if (extras.containsKey("err")
                || extras.containsKey("errmsg")
                || extras.containsKey("exitCode")
                || extras.containsKey("stdout")) {
            return extras;
        }
        return null;
    }
}