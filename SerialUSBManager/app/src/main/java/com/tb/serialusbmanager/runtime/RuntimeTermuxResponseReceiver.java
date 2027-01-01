package com.tb.serialusbmanager.runtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class RuntimeTermuxResponseReceiver extends BroadcastReceiver {

    private static final String TAG = "RuntimeTermuxResponseRx";

    @Override
    public void onReceive(Context context, Intent intent) {
        RuntimeTermuxResponseHandler.handle(intent, parsed -> {
            Log.i(TAG, "kind=" + parsed.kind + " ok=" + parsed.ok + " id=" + parsed.requestId);
            RuntimeLastState.recordResponse(
                    parsed.requestId,
                    parsed.kind,
                    parsed.ok,
                    parsed.result,
                    parsed.errorCode);
            RuntimePendingRequests.complete(parsed.requestId);
            RuntimeUiNotifier.dispatchSnapshot();
        });
    }
}