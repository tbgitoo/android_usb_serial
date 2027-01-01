package com.tb.serialusbmanager.runtime;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import org.json.JSONException;
import org.json.JSONObject;

/** I2 unified Termux → APK broadcast payload (extras-based). */
public final class RuntimeTermuxResponseEnvelope {

    private RuntimeTermuxResponseEnvelope() {
    }

    public static Parsed parse(
            String protocolVersion,
            String requestId,
            String kind,
            boolean ok,
            String resultJson,
            String errorCode,
            String errorMessage) throws JSONException {
        if (!RuntimeConstants.PROTOCOL_VERSION.equals(protocolVersion)) {
            throw new JSONException("unsupported protocol_version");
        }
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            throw new JSONException("invalid request_id");
        }
        if (!isKnownKind(kind)) {
            throw new JSONException("unknown kind");
        }
        if (ok) {
            if (resultJson == null || resultJson.isEmpty()) {
                throw new JSONException("missing result_json");
            }
            if (resultJson.length() > RuntimeConstants.MAX_RESULT_JSON_CHARS) {
                throw new JSONException("oversized result_json");
            }
            JSONObject result = new JSONObject(resultJson);
            return Parsed.ok(requestId, kind, result);
        }
        if (errorCode == null || errorCode.isEmpty()) {
            throw new JSONException("missing error_code");
        }
        return Parsed.err(requestId, kind, errorCode, errorMessage == null ? "" : errorMessage);
    }

    public static boolean isKnownKind(String kind) {
        return RuntimeConstants.KIND_MANAGER_STATUS.equals(kind)
                || RuntimeConstants.KIND_RUNTIME_RESULT.equals(kind)
                || RuntimeConstants.KIND_OPERATION_RECORD.equals(kind)
                || RuntimeConstants.KIND_TRANSPORT_PING.equals(kind)
                || RuntimeConstants.KIND_TERMUX_API_PKG_STATUS.equals(kind)
                || RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS.equals(kind)
                || RuntimeConstants.KIND_RUNTIME_CTL_PRESENCE.equals(kind)
                || RuntimeConstants.KIND_CONNECT_SERIAL.equals(kind)
                || RuntimeConstants.KIND_DISCONNECT_SERIAL.equals(kind);
    }

    public static final class Parsed {
        public final String requestId;
        public final String kind;
        public final boolean ok;
        public final JSONObject result;
        public final String errorCode;
        public final String errorMessage;

        private Parsed(
                String requestId,
                String kind,
                boolean ok,
                JSONObject result,
                String errorCode,
                String errorMessage) {
            this.requestId = requestId;
            this.kind = kind;
            this.ok = ok;
            this.result = result;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }

        static Parsed ok(String requestId, String kind, JSONObject result) {
            return new Parsed(requestId, kind, true, result, null, null);
        }

        static Parsed err(String requestId, String kind, String errorCode, String errorMessage) {
            return new Parsed(requestId, kind, false, null, errorCode, errorMessage);
        }
    }
}