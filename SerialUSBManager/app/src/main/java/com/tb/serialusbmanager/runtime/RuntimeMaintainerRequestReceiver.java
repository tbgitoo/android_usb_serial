package com.tb.serialusbmanager.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RuntimeMaintainerRequestReceiver extends BroadcastReceiver {

    private static final String TAG = "RuntimeMaintainer";
    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !RuntimeConstants.ACTION_MAINTAINER_REQUEST.equals(intent.getAction())) {
            return;
        }
        String mode = intent.getStringExtra(RuntimeConstants.EXTRA_MODE);
        String requestId = intent.getStringExtra(RuntimeConstants.EXTRA_REQUEST_ID);
        String operationId = intent.getStringExtra(RuntimeConstants.EXTRA_OPERATION_ID);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.w(TAG, "ignored: invalid request_id");
            return;
        }
        final PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                boolean ok = false;
                if ((RuntimeConstants.MODE_STATUS.equals(mode)
                                || RuntimeConstants.MODE_OPERATION_RECORD.equals(mode))
                        && !TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(app)) {
                    Log.i(TAG, "skip mode=" + mode + " (runtimectl not present)");
                    return;
                }
                if (RuntimeConstants.MODE_STATUS.equals(mode)) {
                    ok = RuntimeTransport.requestManagerStatus(app, requestId);
                } else if (RuntimeConstants.MODE_OPERATION_RECORD.equals(mode)) {
                    ok = RuntimeTransport.queryOperationRecord(app, requestId);
                } else if (RuntimeConstants.MODE_SIMULATE_LONG.equals(mode)) {
                    ok = RuntimeTransport.dispatchCtl(app, requestId, "i2_simulate_long", operationId, false);
                } else if (RuntimeConstants.MODE_SIMULATE_COMPLETE.equals(mode)) {
                    ok = RuntimeTransport.dispatchCtl(app, requestId, "i2_simulate_complete", operationId, false);
                } else {
                    Log.w(TAG, "unknown mode=" + mode);
                }
                Log.i(TAG, "mode=" + mode + " ok=" + ok);
            } finally {
                pending.finish();
            }
        });
    }
}