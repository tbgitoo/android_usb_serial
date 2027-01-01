package com.tb.serialusbmanager.bootstrap;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class I1TermuxResponseReceiver extends BroadcastReceiver {

    private static final String TAG = "I1TermuxResponseRx";

    @Override
    public void onReceive(Context context, Intent intent) {
        I1TermuxResponseHandler.handle(intent, (requestId, ok, bootstrapVersion, errorCode) -> {
            Log.i(TAG, "bootstrap ok=" + ok + " id=" + requestId + " ver=" + bootstrapVersion
                    + " err=" + errorCode);
            I1LastEvents.recordBootstrap(requestId, ok, bootstrapVersion, errorCode);
            I1PendingRequests.complete(requestId);
            I1BootstrapNotifier.dispatch(requestId, ok, errorCode);
        });
    }
}