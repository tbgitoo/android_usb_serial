package com.tb.serialusbmanager.runtime;

import android.content.Intent;
import android.util.Log;

import org.json.JSONException;

public final class RuntimeTermuxResponseHandler {

    private static final String TAG = "RuntimeTermuxResponse";

    public interface Callback {
        void onParsed(RuntimeTermuxResponseEnvelope.Parsed parsed);
    }

    private RuntimeTermuxResponseHandler() {
    }

    public static void handle(Intent intent, Callback callback) {
        if (intent == null || callback == null) {
            return;
        }
        String requestId = intent.getStringExtra(RuntimeConstants.EXTRA_REQUEST_ID);
        if (!RuntimePendingRequests.matchesPending(requestId)) {
            Log.w(TAG, "ignore broadcast: request_id not pending");
            return;
        }
        try {
            RuntimeTermuxResponseEnvelope.Parsed parsed = RuntimeTermuxResponseEnvelope.parse(
                    intent.getStringExtra(RuntimeConstants.EXTRA_PROTOCOL_VERSION),
                    requestId,
                    intent.getStringExtra(RuntimeConstants.EXTRA_KIND),
                    BroadcastExtras.getOk(intent, RuntimeConstants.EXTRA_OK, false),
                    intent.getStringExtra(RuntimeConstants.EXTRA_RESULT_JSON),
                    intent.getStringExtra(RuntimeConstants.EXTRA_ERROR_CODE),
                    intent.getStringExtra(RuntimeConstants.EXTRA_ERROR_MESSAGE));
            callback.onParsed(parsed);
        } catch (JSONException e) {
            Log.w(TAG, "invalid broadcast payload", e);
        }
    }
}