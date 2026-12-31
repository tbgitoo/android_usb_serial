package com.tb.serialusbmanager.bootstrap;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Maintainer-only I1 validation (SSH {@code am broadcast}); separate from production ENSURE. */
public final class I1MaintainerRequestReceiver extends BroadcastReceiver {

    private static final String TAG = "I1Maintainer";

    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !I1Constants.ACTION_MAINTAINER_REQUEST.equals(intent.getAction())) {
            return;
        }
        String mode = intent.getStringExtra(I1Constants.EXTRA_MODE);
        String requestId = intent.getStringExtra(I1Constants.EXTRA_REQUEST_ID);
        String operationId = intent.getStringExtra(I1Constants.EXTRA_OPERATION_ID);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.w(TAG, "ignored: invalid request_id");
            return;
        }
        final PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                I1LastEvents.clear();
                String opId = opOrDefault(operationId);
                boolean ok = false;
                if (I1Constants.MODE_ENSURE_B1.equals(mode)) {
                    ok = RuntimectlBootstrapTransport.ensureBootstrapB1(app, requestId, opId);
                } else if (I1Constants.MODE_ENSURE_B2.equals(mode)) {
                    ok = RuntimectlBootstrapTransport.ensureBootstrapB2(app, requestId, opId);
                } else if (I1Constants.MODE_CTL_PROBE.equals(mode)) {
                    ok = RuntimectlBootstrapTransport.runRuntimectlOp(app, requestId, "probe");
                } else if (I1Constants.MODE_CTL_VERSION.equals(mode)) {
                    ok = RuntimectlBootstrapTransport.runRuntimectlOp(app, requestId, "version");
                } else {
                    Log.w(TAG, "unknown mode=" + mode);
                }
                Log.i(TAG, "mode=" + mode + " dispatch ok=" + ok);
            } finally {
                pending.finish();
            }
        });
    }

    private static String opOrDefault(String operationId) {
        if (operationId == null || operationId.isEmpty()) {
            return "i1-maint-" + System.currentTimeMillis();
        }
        return operationId;
    }
}