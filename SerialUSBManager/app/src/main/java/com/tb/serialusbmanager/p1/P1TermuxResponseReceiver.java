package com.tb.serialusbmanager.p1;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class P1TermuxResponseReceiver extends BroadcastReceiver {

    private static final String TAG = "P1TermuxResponseRx";

    @Override
    public void onReceive(Context context, Intent intent) {
        P1TermuxResponseHandler.handle(intent, new P1TermuxResponseHandler.Callback() {
            @Override
            public void onBootstrapResult(String requestId, boolean ok, String bootstrapVersion,
                    String errorCode) {
                Log.i(TAG, "bootstrap_result request_id=" + requestId + " ok=" + ok
                        + " version=" + bootstrapVersion + " error=" + errorCode);
                P1LastEvents.recordBootstrap(requestId, ok, bootstrapVersion, errorCode);
                P1PendingRequests.complete(requestId);
            }

            @Override
            public void onOpRecord(String requestId, boolean ok, String opPayload, String errorCode) {
                Log.i(TAG, "op_record request_id=" + requestId + " ok=" + ok + " error=" + errorCode);
                P1LastEvents.recordOpRecord(requestId, ok, opPayload, errorCode);
                P1PendingRequests.complete(requestId);
            }
        });
    }
}