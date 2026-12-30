package com.tb.serialusbmanager.transport;

import com.tb.serialusbmanager.usb.UsbEnumeration;
import com.tb.serialusbmanager.usb.UsbEnumerationJson;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Internal Termux RUN_COMMAND payload (not printed on {@code serialusb-list} stdout).
 */
public final class SerialUsbResponseEnvelope {

    public static final int MAX_ENVELOPE_BYTES = 256 * 1024;

    private SerialUsbResponseEnvelope() {
    }

    public static String successJson(String requestId, UsbEnumeration enumeration) throws JSONException {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            throw new IllegalArgumentException("invalid request_id");
        }
        JSONObject root = new JSONObject();
        root.put("request_id", requestId);
        root.put("ok", true);
        root.put("metadata", UsbEnumerationJson.toJsonObject(enumeration));
        return root.toString();
    }

    public static String errorJson(String requestId, String code, String message) throws JSONException {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            throw new IllegalArgumentException("invalid request_id");
        }
        JSONObject root = new JSONObject();
        root.put("request_id", requestId);
        root.put("ok", false);
        JSONObject error = new JSONObject();
        error.put("code", code);
        error.put("message", message);
        root.put("error", error);
        return root.toString();
    }

    public static Parsed parse(String json) throws JSONException {
        if (json == null || json.isEmpty()) {
            throw new JSONException("empty envelope");
        }
        if (json.length() > MAX_ENVELOPE_BYTES) {
            throw new JSONException("oversized envelope");
        }
        JSONObject root = new JSONObject(json);
        String requestId = root.optString("request_id", null);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            throw new JSONException("invalid request_id in envelope");
        }
        if (!root.has("ok") || root.isNull("ok")) {
            throw new JSONException("missing ok");
        }
        boolean ok = root.getBoolean("ok");
        if (ok) {
            if (!root.has("metadata") || root.isNull("metadata")) {
                throw new JSONException("missing metadata");
            }
            JSONObject metadata = root.getJSONObject("metadata");
            int schemaVersion = metadata.optInt("schema_version", -1);
            if (schemaVersion != UsbEnumeration.SCHEMA_VERSION) {
                throw new JSONException("unsupported schema_version");
            }
            if (!metadata.has("devices")) {
                throw new JSONException("missing devices");
            }
            return Parsed.success(requestId, metadata);
        }
        if (!root.has("error") || root.isNull("error")) {
            throw new JSONException("missing error");
        }
        JSONObject error = root.getJSONObject("error");
        return Parsed.failure(requestId, error.optString("code", "unknown"), error.optString("message", ""));
    }

    public static final class Parsed {
        public final String requestId;
        public final boolean ok;
        public final JSONObject metadata;
        public final String errorCode;
        public final String errorMessage;

        private Parsed(String requestId, boolean ok, JSONObject metadata, String errorCode,
                String errorMessage) {
            this.requestId = requestId;
            this.ok = ok;
            this.metadata = metadata;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }

        static Parsed success(String requestId, JSONObject metadata) {
            return new Parsed(requestId, true, metadata, null, null);
        }

        static Parsed failure(String requestId, String errorCode, String errorMessage) {
            return new Parsed(requestId, false, null, errorCode, errorMessage);
        }
    }
}