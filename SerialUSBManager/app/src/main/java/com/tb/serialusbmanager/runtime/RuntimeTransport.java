package com.tb.serialusbmanager.runtime;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;
import com.tb.serialusbmanager.transport.RequestIdValidator;

public final class RuntimeTransport {

    private static final String TAG = "RuntimeTransport";

    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";

    private RuntimeTransport() {
    }

    public static boolean requestManagerStatus(Context context, String requestId) {
        return dispatchCtl(context, requestId, "status", null, true);
    }

    public static boolean queryOperationRecord(Context context, String requestId) {
        return dispatchCtl(context, requestId, "operation_record", null, true);
    }

    public static boolean dispatchCtl(
            Context context, String requestId, String op, String operationId, boolean trackShortOp) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        if (!isAllowedOp(op)) {
            Log.e(TAG, "disallowed op: " + op);
            return false;
        }
        if (!RuntimeCtlPresenceGate.isPresent()) {
            Log.i(TAG, "skip ctl dispatch op=" + op + " (runtimectl not present on disk)");
            return false;
        }
        String[] args = operationId == null || operationId.isEmpty()
                ? new String[] {requestId, op}
                : new String[] {requestId, op, operationId};
        Intent intent = baseRunCommandIntent();
        intent.putExtra(EXTRA_COMMAND_PATH, RuntimeConstants.RUNTIMECTL_PATH);
        intent.putExtra(EXTRA_ARGUMENTS, args);
        return startRunCommand(context, intent, trackShortOp ? requestId : null);
    }

    static boolean isAllowedOp(String op) {
        return "status".equals(op)
                || "operation_record".equals(op)
                || "connect_serial".equals(op)
                || "disconnect_serial".equals(op)
                || "probe".equals(op)
                || "verify".equals(op)
                || "install".equals(op)
                || "repair".equals(op)
                || "start_manager".equals(op)
                || "stop_manager".equals(op)
                || "version".equals(op)
                || "i2_simulate_long".equals(op)
                || "i2_simulate_complete".equals(op)
                || "arduino_probe".equals(op)
                || "arduino_verify".equals(op)
                || "arduino_install".equals(op)
                || "arduino_repair".equals(op)
                || "arduino_operation_record".equals(op);
    }

    public static boolean dispatchArduinoShort(Context context, String requestId, String op) {
        return dispatchCtl(context, requestId, op, null, true);
    }

    public static boolean dispatchArduinoLong(Context context, String requestId, String op) {
        return dispatchCtl(context, requestId, op, null, false);
    }

    public static boolean queryArduinoOperationRecord(Context context, String requestId) {
        return dispatchCtl(context, requestId, "arduino_operation_record", null, true);
    }

    /** I5: targeted LIST_PORTS provision via ctl ({@code usb_path} as operation arg). */
    public static boolean dispatchConnectSerial(Context context, String requestId, String usbPath) {
        if (usbPath == null || usbPath.isEmpty()) {
            return false;
        }
        return dispatchCtl(context, requestId, "connect_serial", usbPath, true);
    }

    public static boolean dispatchDisconnectSerial(Context context, String requestId, String usbPath) {
        if (usbPath == null || usbPath.isEmpty()) {
            return false;
        }
        return dispatchCtl(context, requestId, "disconnect_serial", usbPath, true);
    }

    public static boolean dispatchLongCtl(Context context, String requestId, String op) {
        return dispatchCtl(context, requestId, op, null, false);
    }

    public static boolean dispatchShortCtl(Context context, String requestId, String op) {
        return dispatchCtl(context, requestId, op, null, true);
    }

    private static Intent baseRunCommandIntent() {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
        intent.setAction(TERMUX_RUN_COMMAND_ACTION);
        intent.putExtra(EXTRA_BACKGROUND, true);
        intent.putExtra(EXTRA_WORKDIR, I1Constants.TERMUX_HOME);
        return intent;
    }

    private static boolean startRunCommand(Context context, Intent intent, String pendingRequestId) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            if (pendingRequestId != null) {
                RuntimePendingRequests.registerShortOp(pendingRequestId);
                RuntimeLastState.markPending(pendingRequestId);
            }
            Log.i(
                    TAG,
                    pendingRequestId != null
                            ? ("RUN_COMMAND ctl pending=" + pendingRequestId)
                            : "RUN_COMMAND ctl dispatched (long op, no short-timeout track)");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "RUN_COMMAND failed", e);
            return false;
        }
    }
}