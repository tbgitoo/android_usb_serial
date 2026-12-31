package com.tb.serialusbmanager.p1;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Maintainer-only entry point for A10.1-P1 (no GUI). Trigger from Termux SSH:
 * {@code am broadcast -n com.tb.serialusbmanager/com.tb.serialusbmanager.p1.P1MaintainerRequestReceiver ...}
 */
public final class P1MaintainerRequestReceiver extends BroadcastReceiver {

    private static final String TAG = "P1Maintainer";

    public static final String ACTION =
            "com.tb.serialusbmanager.p1.MAINTAINER_REQUEST";

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_REQUEST_ID = "request_id";
    public static final String EXTRA_OPERATION_ID = "operation_id";

    public static final String MODE_B1 = "b1";
    public static final String MODE_B2 = "b2";
    public static final String MODE_QUERY = "query";

    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) {
            return;
        }
        String mode = intent.getStringExtra(EXTRA_MODE);
        String requestId = intent.getStringExtra(EXTRA_REQUEST_ID);
        String operationId = intent.getStringExtra(EXTRA_OPERATION_ID);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.w(TAG, "ignored: invalid request_id");
            return;
        }
        final PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                P1LastEvents.clear();
                if (MODE_B1.equals(mode)) {
                    String opId = opOrDefault(operationId);
                    boolean ok = P1BootstrapTransport.runBootstrapB1(app, requestId, opId);
                    Log.i(TAG, "b1 dispatch ok=" + ok + " request_id=" + requestId);
                } else if (MODE_B2.equals(mode)) {
                    String opId = opOrDefault(operationId);
                    boolean ok = P1BootstrapTransport.runBootstrapB2(app, requestId, opId);
                    Log.i(TAG, "b2 dispatch ok=" + ok + " request_id=" + requestId);
                } else if (MODE_QUERY.equals(mode)) {
                    boolean ok = P1BootstrapTransport.runQueryOp(app, requestId);
                    Log.i(TAG, "query dispatch ok=" + ok + " request_id=" + requestId);
                } else {
                    Log.w(TAG, "ignored: unknown mode=" + mode);
                }
            } finally {
                pending.finish();
            }
        });
    }

    private static String opOrDefault(String operationId) {
        if (operationId == null || operationId.isEmpty()) {
            return "p1-maint-" + System.currentTimeMillis();
        }
        return operationId;
    }
}