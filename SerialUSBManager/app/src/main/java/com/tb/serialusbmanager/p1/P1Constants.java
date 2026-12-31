package com.tb.serialusbmanager.p1;

public final class P1Constants {

    public static final String ACTION_TERMUX_RESPONSE =
            "com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE";

    public static final String EXTRA_REQUEST_ID = "request_id";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_OK = "ok";
    public static final String EXTRA_ERROR = "error";
    public static final String EXTRA_ERROR_CODE = "error_code";
    public static final String EXTRA_BOOTSTRAP_VERSION = "bootstrap_version";
    public static final String EXTRA_OP_PAYLOAD = "op_payload";

    public static final String KIND_BOOTSTRAP_RESULT = "bootstrap_result";
    public static final String KIND_OP_RECORD = "op_record";

    public static final String BOOTSTRAP_ASSET = "p1/p1-bootstrap-runner.sh";
    public static final String QUERY_ASSET = "p1/p1-query-op.sh";
    public static final String EXPECTED_BOOTSTRAP_VERSION = "p1-0.1.0";

    public static final String TERMUX_BASH =
            "/data/data/com.termux/files/usr/bin/bash";

    public static final int MAX_BROADCAST_EXTRA_CHARS = 16 * 1024;

    private P1Constants() {
    }
}