package com.tb.serialusbmanager.ui;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.Nullable;

/**
 * Start store / F-Droid / settings in a separate task so freeform / desktop window managers do
 * not replace SerialUSBManager's window (Back stack must not hijack the USB UI).
 */
public final class ExternalAppLaunch {

    public static final String TERMUX_PACKAGE = "com.termux";

    private ExternalAppLaunch() {
    }

    /** Ordinary Termux main activity — no RUN_COMMAND, no prefilled shell input. */
    public static boolean launchTermux(Context context) {
        return launchPackage(context, TERMUX_PACKAGE);
    }

    public static boolean launchPackage(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) {
            return false;
        }
        return startView(context, intent);
    }

    public static boolean startView(Context context, Intent intent) {
        prepareExternalLaunch(context, intent);
        PackageManager pm = context.getPackageManager();
        if (intent.resolveActivity(pm) == null) {
            return false;
        }
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    public static void prepareExternalLaunch(Context context, Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        }
    }

    /** Call from {@link Activity#onResume()} after returning from F-Droid / browser. */
    public static void bringHostTaskForward(@Nullable Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        ActivityManager am = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            return;
        }
        try {
            am.moveTaskToFront(activity.getTaskId(), ActivityManager.MOVE_TASK_WITH_HOME);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // REORDER_TASKS not granted on some builds.
        }
    }
}