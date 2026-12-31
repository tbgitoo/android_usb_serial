package com.tb.serialusbmanager.p1;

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
 * B1: RUN_COMMAND bash -c: stdin = asset body staged with {@code cat} then {@code exec} fixed path
 * (not {@code bash -s}, which deadlocks under Termux RUN_COMMAND).
 */
public final class P1BootstrapTransport {

    private static final String TAG = "P1Bootstrap";

    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND";
    private static final String EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN";
    private static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";

    /** Staging target for B1 asset delivery (same dir as B2 runner). */
    private static final String B1_STAGE_RUNNER_PATH =
            "/data/data/com.termux/files/home/.local/lib/serialusb/p1-bootstrap-runner.sh";

    private P1BootstrapTransport() {
    }

    public static String loadBootstrapScriptSha256(AssetManager assets) throws IOException {
        byte[] bytes = readAsset(assets, P1Constants.BOOTSTRAP_ASSET);
        return sha256Hex(bytes);
    }

    public static boolean runBootstrapB1(Context context, String requestId, String operationId) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.e(TAG, "invalid request_id");
            return false;
        }
        try {
            String script = readAssetString(context.getAssets(), P1Constants.BOOTSTRAP_ASSET);
            String shell = "set -e; umask 077; mkdir -p "
                    + "/data/data/com.termux/files/home/.local/lib/serialusb; "
                    + "cat > '" + B1_STAGE_RUNNER_PATH + "'; "
                    + "chmod 755 '" + B1_STAGE_RUNNER_PATH + "'; "
                    + "exec '" + B1_STAGE_RUNNER_PATH + "' '" + requestId + "' '" + operationId + "'";
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
            intent.setAction(TERMUX_RUN_COMMAND_ACTION);
            intent.putExtra(EXTRA_COMMAND_PATH, P1Constants.TERMUX_BASH);
            intent.putExtra(EXTRA_ARGUMENTS, new String[] {"-c", shell});
            intent.putExtra(EXTRA_STDIN, script);
            intent.putExtra(EXTRA_BACKGROUND, true);
            intent.putExtra(EXTRA_WORKDIR, "/data/data/com.termux/files/home");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            P1PendingRequests.register(requestId);
            Log.i(TAG, "B1 bootstrap dispatched request_id=" + requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "B1 dispatch failed", e);
            return false;
        }
    }

    /**
     * B2: RUN_COMMAND to fixed installed script path (harness installs under ~/.local/lib/serialusb/).
     */
    public static boolean runBootstrapB2(Context context, String requestId, String operationId) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        String path = "/data/data/com.termux/files/home/.local/lib/serialusb/p1-bootstrap-runner.sh";
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
        intent.setAction(TERMUX_RUN_COMMAND_ACTION);
        intent.putExtra(EXTRA_COMMAND_PATH, path);
        intent.putExtra(EXTRA_ARGUMENTS, new String[] {requestId, operationId});
        intent.putExtra(EXTRA_BACKGROUND, true);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            P1PendingRequests.register(requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "B2 dispatch failed", e);
            return false;
        }
    }

    public static boolean runQueryOp(Context context, String requestId) {
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        try {
            String script = readAssetString(context.getAssets(), P1Constants.QUERY_ASSET);
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(TERMUX_PKG, TERMUX_RUN_COMMAND_SERVICE));
            intent.setAction(TERMUX_RUN_COMMAND_ACTION);
            intent.putExtra(EXTRA_COMMAND_PATH, P1Constants.TERMUX_BASH);
            intent.putExtra(EXTRA_ARGUMENTS, new String[] {"-s", requestId});
            intent.putExtra(EXTRA_STDIN, script);
            intent.putExtra(EXTRA_BACKGROUND, true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            P1PendingRequests.register(requestId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "query dispatch failed", e);
            return false;
        }
    }

    private static String readAssetString(AssetManager assets, String name) throws IOException {
        return new String(readAsset(assets, name), StandardCharsets.UTF_8);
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