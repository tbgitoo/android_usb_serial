package com.tb.serialusbmanager.transport;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.bootstrap.I1Constants;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;

import java.nio.charset.StandardCharsets;

/**
 * Delivers JSON stdin to a fixed Termux script via {@code com.termux.RUN_COMMAND}.
 */
public final class TermuxRunCommandTransport {

    private static final String TAG = "TermuxRunCommand";

    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";

    /** Installed by I3 provision to {@code ~/.local/lib/serialusb/serialusb-receiver}. */
    public static final String RECEIVER_SCRIPT_PATH = I1Constants.SERIALUSB_RECEIVER_PATH;

    private TermuxRunCommandTransport() {
    }

  /** @return false if payload too large or service start failed */
    public static boolean sendEnvelope(Context context, String requestId, String envelopeJson) {
        if (!UsbMetadataTransportGate.mayDeliverToTermux()) {
            Log.i(TAG, "skip RUN_COMMAND: app not foreground and no native install session");
            return false;
        }
        if (!TermuxRuntimePrerequisites.maySendRunCommandToTermux(context)) {
            Log.i(TAG, "skip RUN_COMMAND: Termux RUN_COMMAND unavailable");
            return false;
        }
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.e(TAG, "refusing send: invalid request_id");
            return false;
        }
        byte[] bytes = envelopeJson.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > SerialUsbResponseEnvelope.MAX_ENVELOPE_BYTES) {
            Log.e(TAG, "refusing send: envelope exceeds size cap");
            return false;
        }
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
        intent.setAction(TERMUX_RUN_COMMAND_ACTION);
        intent.putExtra(EXTRA_COMMAND_PATH, RECEIVER_SCRIPT_PATH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {requestId});
        intent.putExtra(EXTRA_STDIN, envelopeJson);
        intent.putExtra(EXTRA_BACKGROUND, true);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            Log.i(TAG, "RunCommandService requested request_id=" + requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "RunCommandService start failed: " + e, e);
            return false;
        }
    }
}