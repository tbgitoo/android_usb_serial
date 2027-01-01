package com.tb.serialusbmanager.bootstrap;

public final class I1Constants {

    public static final String ACTION_TERMUX_RESPONSE =
            "com.tb.serialusbmanager.transport.SERIALUSB_TERMUX_RESPONSE";

    public static final String EXTRA_REQUEST_ID = "request_id";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_OK = "ok";
    public static final String EXTRA_ERROR_CODE = "error_code";
    public static final String EXTRA_BOOTSTRAP_VERSION = "bootstrap_version";

    public static final String KIND_BOOTSTRAP_RESULT = "i1_bootstrap_result";

    public static final String BOOTSTRAP_ASSET = "i1/i1-bootstrap-runtimectl.sh";
    public static final String CTL_ASSET = "i1/serialusb-runtimectl";

    public static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    public static final String LIB_SERIALUSB = TERMUX_HOME + "/.local/lib/serialusb";
    public static final String BOOTSTRAP_INSTALLER_PATH =
            LIB_SERIALUSB + "/i1-bootstrap-runtimectl.sh";
    public static final String RUNTIMECTL_PATH = LIB_SERIALUSB + "/serialusb-runtimectl";
    public static final String SERIALUSB_RECEIVER_PATH = LIB_SERIALUSB + "/serialusb-receiver";

    public static final String TERMUX_PREFIX = "/data/data/com.termux/files/usr";
    public static final String TERMUX_BASH = TERMUX_PREFIX + "/bin/bash";
    public static final String TERMUX_AM = TERMUX_PREFIX + "/bin/am";

    public static final String ACTION_ENSURE_RUNTIMECTL =
            "com.tb.serialusbmanager.bootstrap.ENSURE_RUNTIMECTL";

    public static final String ACTION_MAINTAINER_REQUEST =
            "com.tb.serialusbmanager.bootstrap.I1_MAINTAINER_REQUEST";

    public static final String EXTRA_OPERATION_ID = "operation_id";
    public static final String EXTRA_MODE = "mode";
    public static final String MODE_ENSURE_B1 = "ensure_b1";
    public static final String MODE_ENSURE_B2 = "ensure_b2";
    public static final String MODE_CTL_PROBE = "ctl_probe";
    public static final String MODE_CTL_VERSION = "ctl_version";

    private I1Constants() {
    }
}