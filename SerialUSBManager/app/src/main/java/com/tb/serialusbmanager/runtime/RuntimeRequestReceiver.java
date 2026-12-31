package com.tb.serialusbmanager.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Production I2: manager status + operation-record query (fixed actions only). */
public final class RuntimeRequestReceiver extends BroadcastReceiver {

    private static final String TAG = "RuntimeRequestRx";
    private static final ExecutorService WORKER = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final String EXTRA_REQUEST_ID = RuntimeConstants.EXTRA_REQUEST_ID;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String requestId = intent.getStringExtra(EXTRA_REQUEST_ID);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.w(TAG, "ignored: invalid request_id");
            return;
        }
        final String action = intent.getAction();
        final PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                RuntimeLastState.clear();
                boolean ok;
                if (RuntimeConstants.ACTION_REQUEST_MANAGER_STATUS.equals(action)) {
                    ok = RuntimeTransport.requestManagerStatus(app, requestId);
                } else if (RuntimeConstants.ACTION_QUERY_OPERATION_RECORD.equals(action)) {
                    ok = RuntimeTransport.queryOperationRecord(app, requestId);
                } else {
                    Log.w(TAG, "unknown action");
                    return;
                }
                Log.i(TAG, action + " dispatch ok=" + ok);
                if (ok) {
                    scheduleShortTimeoutWatch(requestId);
                }
            } finally {
                pending.finish();
            }
        });
    }

    private static void scheduleShortTimeoutWatch(String requestId) {
        MAIN.postDelayed(() -> {
            if (RuntimePendingRequests.matchesPending(requestId)) {
                Log.i(TAG, "short op timeout (unknown until query) id=" + requestId);
                RuntimeLastState.markTimeoutUnknown(requestId);
                RuntimePendingRequests.complete(requestId);
            }
        }, RuntimeConstants.SHORT_OP_TIMEOUT_MS);
    }
}