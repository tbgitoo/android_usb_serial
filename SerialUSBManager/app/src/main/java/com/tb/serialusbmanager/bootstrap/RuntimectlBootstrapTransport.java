package com.tb.serialusbmanager.bootstrap;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.os.Build;
import android.util.Log;

import com.tb.serialusbmanager.transport.RequestIdValidator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Production I1 transport: B1 asset staging via {@code bash -c cat; chmod; exec}
 * (same verified pattern as A10.1-P1).
 */
public final class RuntimectlBootstrapTransport {

    private static final String TAG = "I1Bootstrap";

    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";

    private RuntimectlBootstrapTransport() {
    }

  /** Verifies packaged ctl + installer assets match build-time SHA-256 records. */
    public static boolean verifyPackagedAssets(Context context) {
        try {
            byte[] ctl = readAsset(context.getAssets(), I1Constants.CTL_ASSET);
            byte[] installer = readAsset(context.getAssets(), I1Constants.BOOTSTRAP_ASSET);
            if (!I1AssetIntegrity.CTL_SHA256.equals(sha256Hex(ctl))) {
                Log.e(TAG, "ctl asset SHA-256 mismatch");
                return false;
            }
            if (!I1AssetIntegrity.BOOTSTRAP_INSTALLER_SHA256.equals(sha256Hex(installer))) {
                Log.e(TAG, "installer asset SHA-256 mismatch");
                return false;
            }
            return true;
        } catch (IOException e) {
            Log.e(TAG, "asset read failed", e);
            return false;
        }
    }

    public static boolean ensureBootstrapB1(Context context, String requestId, String operationId) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        if (!verifyPackagedAssets(context)) {
            return false;
        }
        try {
            String script = new String(readAsset(context.getAssets(), I1Constants.BOOTSTRAP_ASSET),
                    StandardCharsets.UTF_8);
            String shell = "set -e; umask 077; mkdir -p '" + I1Constants.LIB_SERIALUSB + "'; "
                    + "cat > '" + I1Constants.BOOTSTRAP_INSTALLER_PATH + "'; "
                    + "chmod 755 '" + I1Constants.BOOTSTRAP_INSTALLER_PATH + "'; "
                    + "exec '" + I1Constants.BOOTSTRAP_INSTALLER_PATH + "' '" + requestId + "' '"
                    + operationId + "'";
            dispatchBashWithStdin(context, shell, script, requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "ensure B1 failed", e);
            return false;
        }
    }

    public static boolean ensureBootstrapB2(Context context, String requestId, String operationId) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        if (!verifyPackagedAssets(context)) {
            return false;
        }
        Intent intent = baseRunCommandIntent();
        intent.putExtra(EXTRA_COMMAND_PATH, I1Constants.BOOTSTRAP_INSTALLER_PATH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {requestId, operationId});
        return startRunCommand(context, intent, requestId);
    }

    public static boolean runRuntimectlOp(Context context, String requestId, String op) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        if (!"probe".equals(op) && !"version".equals(op)) {
            Log.e(TAG, "unsupported runtimectl op: " + op);
            return false;
        }
        Intent intent = baseRunCommandIntent();
        intent.putExtra(EXTRA_COMMAND_PATH, I1Constants.RUNTIMECTL_PATH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {requestId, op});
        return startRunCommand(context, intent, null);
    }

    private static void dispatchBashWithStdin(
            Context context, String shell, String stdinBody, String requestId) {
        Intent intent = baseRunCommandIntent();
        intent.putExtra(EXTRA_COMMAND_PATH, I1Constants.TERMUX_BASH);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {"-c", shell});
        intent.putExtra(EXTRA_STDIN, stdinBody);
        startRunCommand(context, intent, requestId);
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
                I1PendingRequests.register(pendingRequestId);
            }
            Log.i(TAG, "RUN_COMMAND dispatched request_id=" + pendingRequestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "RUN_COMMAND dispatch failed", e);
            return false;
        }
    }

    private static byte[] readAsset(AssetManager assets, String name) throws IOException {
        try (InputStream in = assets.open(name)) {
            return in.readAllBytes();
        }
    }

    private static String sha256Hex(byte[] data) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(data);
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (byte b : dig) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IOException(e);
        }
    }
}