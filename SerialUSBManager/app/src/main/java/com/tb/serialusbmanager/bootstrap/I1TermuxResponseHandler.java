package com.tb.serialusbmanager.bootstrap;

import android.content.Intent;
import android.util.Log;

import com.tb.serialusbmanager.runtime.BroadcastExtras;

public final class I1TermuxResponseHandler {

    private static final String TAG = "I1TermuxResponse";

    public interface Callback {
        void onBootstrapResult(String requestId, boolean ok, String bootstrapVersion, String errorCode);
    }

    private I1TermuxResponseHandler() {
    }

    public static void handle(Intent intent, Callback callback) {
        if (intent == null || callback == null) {
            return;
        }
        String requestId = intent.getStringExtra(I1Constants.EXTRA_REQUEST_ID);
        if (!I1PendingRequests.matchesPending(requestId)) {
            return;
        }
        String kind = intent.getStringExtra(I1Constants.EXTRA_KIND);
        if (!I1Constants.KIND_BOOTSTRAP_RESULT.equals(kind)) {
            return;
        }
        Log.i(TAG, "i1_bootstrap_result request_id=" + requestId);
        boolean ok = BroadcastExtras.getOk(intent, I1Constants.EXTRA_OK, false);
        String version = intent.getStringExtra(I1Constants.EXTRA_BOOTSTRAP_VERSION);
        String errorCode = intent.getStringExtra(I1Constants.EXTRA_ERROR_CODE);
        if (ok && !isAcceptedBootstrapVersion(version)) {
            ok = false;
            errorCode = "bootstrap_version_mismatch";
        }
        callback.onBootstrapResult(requestId, ok, version, errorCode);
    }

    static boolean isAcceptedBootstrapVersion(String version) {
        return I1AssetIntegrity.BOOTSTRAP_VERSION.equals(version);
    }
}