package com.tb.serialusbmanager.runtime;

public final class RuntimeConstants {

    public static final String PROTOCOL_VERSION = "1";

    public static final String ACTION_TERMUX_RESPONSE =
            "com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE";

    public static final String EXTRA_PROTOCOL_VERSION = "protocol_version";
    public static final String EXTRA_REQUEST_ID = "request_id";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_OK = "ok";
    public static final String EXTRA_RESULT_JSON = "result_json";
    public static final String EXTRA_ERROR_CODE = "error_code";
    public static final String EXTRA_ERROR_MESSAGE = "error_message";

    public static final String KIND_MANAGER_STATUS = "manager_status";
    public static final String KIND_RUNTIME_RESULT = "runtime_result";
    public static final String KIND_OPERATION_RECORD = "operation_record";
    /** Termux → APK after {@code bash} {@code am broadcast} transport gate check (no ctl required). */
    public static final String KIND_TRANSPORT_PING = "transport_ping";
    public static final String KIND_TERMUX_API_PKG_STATUS = "termux_api_pkg_status";
    public static final String KIND_TERMUX_BUILD_DEPS_STATUS = "termux_build_deps_status";
    /** Termux → APK: {@code test -x} canonical runtimectl + main py (no ctl execution). */
    public static final String KIND_RUNTIME_CTL_PRESENCE = "runtime_ctl_presence";
    /** I5: ctl {@code connect_serial} acceptance (not PTY connected). */
    public static final String KIND_CONNECT_SERIAL = "connect_serial";
    /** I5: ctl {@code disconnect_serial} — stop bridge and free USB for path. */
    public static final String KIND_DISCONNECT_SERIAL = "disconnect_serial";

    public static final String ACTION_REQUEST_MANAGER_STATUS =
            "com.tb.serialusbmanager.runtime.REQUEST_MANAGER_STATUS";
    public static final String ACTION_QUERY_OPERATION_RECORD =
            "com.tb.serialusbmanager.runtime.QUERY_OPERATION_RECORD";
    public static final String ACTION_REQUEST_PROBE =
            "com.tb.serialusbmanager.runtime.REQUEST_PROBE";
    public static final String ACTION_REQUEST_VERIFY =
            "com.tb.serialusbmanager.runtime.REQUEST_VERIFY";
    public static final String ACTION_REQUEST_INSTALL =
            "com.tb.serialusbmanager.runtime.REQUEST_INSTALL";
    public static final String ACTION_REQUEST_REPAIR =
            "com.tb.serialusbmanager.runtime.REQUEST_REPAIR";
    public static final String ACTION_REQUEST_START_MANAGER =
            "com.tb.serialusbmanager.runtime.REQUEST_START_MANAGER";
    public static final String ACTION_MAINTAINER_REQUEST =
            "com.tb.serialusbmanager.runtime.RUNTIME_MAINTAINER_REQUEST";

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_OPERATION_ID = "operation_id";

    public static final String MODE_STATUS = "status";
    public static final String MODE_OPERATION_RECORD = "operation_record";
    public static final String MODE_SIMULATE_LONG = "i2_simulate_long";
    public static final String MODE_SIMULATE_COMPLETE = "i2_simulate_complete";

    public static final String RUNTIMECTL_PATH =
            "/data/data/com.termux/files/home/.local/lib/serialusb/serialusb-runtimectl";

    public static final long SHORT_OP_TIMEOUT_MS = 10_000L;

    public static final int MAX_RESULT_JSON_CHARS = 240 * 1024;

    private RuntimeConstants() {
    }
}