package com.tb.serialusbmanager.experiment;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A4-T proof of concept: receive Termux broadcast, deliver fixed JSON via Termux RUN_COMMAND.
 */
public final class A4tOrderedBroadcastProbeReceiver extends BroadcastReceiver {

    private static final String TAG = "A4tRunCommandRecv";

    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i(TAG, "onReceive uid=" + android.os.Process.myUid() + " pkg="
                + context.getPackageName());
        if (intent == null
                || !A4tRunCommandDeliveryProbe.ACTION_DELIVERY_PROBE.equals(intent.getAction())) {
            Log.w(TAG, "ignored intent action");
            return;
        }
        final PendingResult pending = goAsync();
        Context appContext = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                A4tRunCommandDeliveryProbe.sendFixedDeliveryProbe(appContext);
                Log.i(TAG, "RUN_COMMAND delivery dispatched");
            } finally {
                pending.finish();
            }
        });
    }
}