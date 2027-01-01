package com.tb.serialusbmanager.p1;

import android.content.Intent;
import android.util.Log;

import org.json.JSONObject;

/** Validates P1 Termux notify broadcasts (notifications only; disk is authoritative). */
public final class P1TermuxResponseHandler {

    private static final String TAG = "P1TermuxResponse";

    public interface Callback {
        void onBootstrapResult(String requestId, boolean ok, String bootstrapVersion, String errorCode);

        void onOpRecord(String requestId, boolean ok, String opPayload, String errorCode);
    }

    private P1TermuxResponseHandler() {
    }

    public static void handle(Intent intent, Callback callback) {
        if (intent == null || callback == null) {
            return;
        }
        String requestId = intent.getStringExtra(P1Constants.EXTRA_REQUEST_ID);
        if (!P1PendingRequests.matchesPending(requestId)) {
            Log.w(TAG, "ignoring broadcast: request_id not pending");
            return;
        }
        String kind = intent.getStringExtra(P1Constants.EXTRA_KIND);
        if (P1Constants.KIND_BOOTSTRAP_RESULT.equals(kind)) {
            boolean ok =
                    com.tb.serialusbmanager.runtime.BroadcastExtras.getOk(
                            intent, P1Constants.EXTRA_OK, false);
            String version = intent.getStringExtra(P1Constants.EXTRA_BOOTSTRAP_VERSION);
            String errorCode = intent.getStringExtra(P1Constants.EXTRA_ERROR_CODE);
            if (ok && !P1Constants.EXPECTED_BOOTSTRAP_VERSION.equals(version)) {
                ok = false;
                errorCode = "bootstrap_version_mismatch";
            }
            callback.onBootstrapResult(requestId, ok, version, errorCode);
            return;
        }
        if (P1Constants.KIND_OP_RECORD.equals(kind)) {
            boolean ok =
                    com.tb.serialusbmanager.runtime.BroadcastExtras.getOk(
                            intent, P1Constants.EXTRA_OK, false);
            String payload = intent.getStringExtra(P1Constants.EXTRA_OP_PAYLOAD);
            String errorCode = intent.getStringExtra(P1Constants.EXTRA_ERROR_CODE);
            if (ok && !isValidOpPayload(payload)) {
                ok = false;
                errorCode = "invalid_op_payload";
            }
            callback.onOpRecord(requestId, ok, payload, errorCode);
        }
    }

    static boolean isValidOpPayload(String payload) {
        if (payload == null || payload.isEmpty()
                || payload.length() > P1Constants.MAX_BROADCAST_EXTRA_CHARS) {
            return false;
        }
        try {
            JSONObject o = new JSONObject(payload);
            return o.has("operation_id") && o.has("request_id") && o.has("state");
        } catch (Exception e) {
            return false;
        }
    }
}