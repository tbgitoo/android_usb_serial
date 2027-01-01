package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Packaged {@code i1/runtime_source_pin.json} baked into the APK at build time. */
public final class ApkRuntimeSourcePin {

    private static final String TAG = "ApkRuntimeSourcePin";
    private static final String ASSET = "i1/runtime_source_pin.json";

    private ApkRuntimeSourcePin() {
    }

    public static String getCommit(Context context) {
        if (context == null) {
            return "";
        }
        try (InputStream in = context.getAssets().open(ASSET);
                BufferedReader r =
                        new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line);
            }
            JSONObject doc = new JSONObject(sb.toString());
            return doc.optString("commit", "").trim();
        } catch (Exception e) {
            Log.w(TAG, "read pin asset", e);
            return "";
        }
    }

    public static String shortRef(String fullCommit) {
        if (fullCommit == null || fullCommit.isEmpty()) {
            return "—";
        }
        if (fullCommit.length() <= 12) {
            return fullCommit;
        }
        return fullCommit.substring(0, 7);
    }

    public static boolean driftFromDeployed(String apkPinCommit, String deployedGitHead) {
        if (apkPinCommit == null
                || apkPinCommit.isEmpty()
                || deployedGitHead == null
                || deployedGitHead.isEmpty()) {
            return false;
        }
        return !apkPinCommit.equalsIgnoreCase(deployedGitHead);
    }
}