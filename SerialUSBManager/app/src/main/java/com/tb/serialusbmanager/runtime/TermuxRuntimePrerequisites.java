package com.tb.serialusbmanager.runtime;

import android.content.Context;
import android.content.pm.PackageManager;

import androidx.core.content.ContextCompat;

/** Whether the APK can use Termux {@code RUN_COMMAND} for the USB runtime backend. */
public final class TermuxRuntimePrerequisites {

    public static final String FDROID_PACKAGE = "org.fdroid.fdroid";
    public static final String TERMUX_PACKAGE = "com.termux";
    public static final String PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND";

    public enum BlockReason {
        FDROID_NOT_INSTALLED,
        TERMUX_NOT_INSTALLED,
        RUN_COMMAND_NOT_GRANTED,
        NONE
    }

    private TermuxRuntimePrerequisites() {
    }

    public static boolean isFdroidInstalled(Context context) {
        return isPackageInstalled(context, FDROID_PACKAGE);
    }

    public static boolean isTermuxInstalled(Context context) {
        return isPackageInstalled(context, TERMUX_PACKAGE);
    }

    private static boolean isPackageInstalled(Context context, String packageName) {
        if (context == null) {
            return false;
        }
        PackageManager pm = context.getPackageManager();
        try {
            pm.getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            // Fallback when package visibility / queries lag (should not replace manifest <queries>).
            return pm.getLaunchIntentForPackage(packageName) != null;
        }
    }

    public static boolean isRunCommandGranted(Context context) {
        if (context == null) {
            return false;
        }
        return ContextCompat.checkSelfPermission(context, PERMISSION_RUN_COMMAND)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean canUseRunCommand(Context context) {
        return isTermuxInstalled(context) && isRunCommandGranted(context);
    }

    /** First missing prerequisite: F-Droid (if Termux missing) → Termux → RUN_COMMAND. */
    public static BlockReason blockReason(Context context) {
        if (!isTermuxInstalled(context)) {
            if (!isFdroidInstalled(context)) {
                return BlockReason.FDROID_NOT_INSTALLED;
            }
            return BlockReason.TERMUX_NOT_INSTALLED;
        }
        if (!isRunCommandGranted(context)) {
            return BlockReason.RUN_COMMAND_NOT_GRANTED;
        }
        return BlockReason.NONE;
    }
}