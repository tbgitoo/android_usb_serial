package com.tb.serialusbmanager.bootstrap;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Production I1 entry: installs canonical {@code serialusb-runtimectl} via trusted APK asset.
 * Trigger: fixed action + UUID {@code request_id} only (no arbitrary shell/path inputs).
 */
public final class I1BootstrapRequestReceiver extends BroadcastReceiver {

    private static final String TAG = "I1BootstrapRx";

    public static final String EXTRA_REQUEST_ID = I1Constants.EXTRA_REQUEST_ID;
    public static final String EXTRA_OPERATION_ID = I1Constants.EXTRA_OPERATION_ID;

    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !I1Constants.ACTION_ENSURE_RUNTIMECTL.equals(intent.getAction())) {
            return;
        }
        String requestId = intent.getStringExtra(EXTRA_REQUEST_ID);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.w(TAG, "ignored: invalid request_id");
            return;
        }
        String operationId = intent.getStringExtra(EXTRA_OPERATION_ID);
        final PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                I1LastEvents.clear();
                String opId = opOrDefault(operationId);
                boolean ok = RuntimectlBootstrapTransport.ensureBootstrapB1(app, requestId, opId);
                Log.i(TAG, "ensure bootstrap ok=" + ok + " request_id=" + requestId);
            } finally {
                pending.finish();
            }
        });
    }

    private static String opOrDefault(String operationId) {
        if (operationId == null || operationId.isEmpty()) {
            return "i1-ensure-" + System.currentTimeMillis();
        }
        return operationId;
    }
}