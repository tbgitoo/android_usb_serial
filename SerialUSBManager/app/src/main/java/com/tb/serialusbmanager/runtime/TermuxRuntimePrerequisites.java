package com.tb.serialusbmanager.runtime;

import android.content.Context;
import android.content.pm.PackageManager;

import androidx.core.content.ContextCompat;

/** Whether the APK can use Termux {@code RUN_COMMAND} for the USB runtime backend. */
public final class TermuxRuntimePrerequisites {

    public static final String FDROID_PACKAGE = "org.fdroid.fdroid";
    public static final String TERMUX_PACKAGE = "com.termux";
    public static final String TERMUX_API_PACKAGE = "com.termux.api";
    public static final String TERMUX_API_FDROID_HTTPS =
            "https://f-droid.org/packages/" + TERMUX_API_PACKAGE + "/";
    public static final String PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND";

    public enum BlockReason {
        FDROID_NOT_INSTALLED,
        TERMUX_NOT_INSTALLED,
        RUN_COMMAND_NOT_GRANTED,
        TERMUX_TRANSPORT_CHECKING,
        TERMUX_ALLOW_EXTERNAL_APPS_DISABLED,
        TERMUX_API_NOT_INSTALLED,
        TERMUX_API_PKG_CHECKING,
        TERMUX_API_PKG_NOT_INSTALLED,
        TERMUX_API_PKG_INSTALLING,
        TERMUX_BUILD_DEPS_CHECKING,
        TERMUX_BUILD_DEPS_NOT_INSTALLED,
        TERMUX_BUILD_DEPS_INSTALLING,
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

    public static boolean isTermuxApiAppInstalled(Context context) {
        return isPackageInstalled(context, TERMUX_API_PACKAGE);
    }

    /** All staged Install-backend prerequisites satisfied (independent of native runtime install). */
    public static boolean backendSetupComplete(Context context) {
        return blockReason(context) == BlockReason.NONE;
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
            return pm.getLaunchIntentForPackage(packageName) != null;
        }
    }

    public static boolean isRunCommandPermissionGranted(Context context) {
        if (context == null) {
            return false;
        }
        return ContextCompat.checkSelfPermission(context, PERMISSION_RUN_COMMAND)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Termux installed and APK {@code RUN_COMMAND} granted (transport gate may still be open). */
    public static boolean maySendRunCommandToTermux(Context context) {
        return isTermuxInstalled(context) && isRunCommandPermissionGranted(context);
    }

    /**
     * Avoid ctl dispatch only when the PI probe already proved {@code allow-external-apps} is off
     * (stops Termux policy error spam).
     */
    public static boolean shouldSuppressRunCommandDispatch(Context context) {
        return !maySendRunCommandToTermux(context)
                || TermuxTransportGate.isAllowExternalAppsIssue();
    }

    /** APK permission + Termux accepts external RUN_COMMAND ( {@code allow-external-apps} ). */
    public static boolean canUseRunCommand(Context context) {
        return maySendRunCommandToTermux(context) && TermuxTransportGate.isReady();
    }

    /** Backend ready for RUN_COMMAND automation (pkg probes, I1 bootstrap, ctl presence check). */
    public static boolean mayDispatchRuntimeCtl(Context context) {
        return canUseRunCommand(context) && backendSetupComplete(context);
    }

    /** Safe to execute {@code serialusb-runtimectl} on disk (probe/status/verify/long ops after bootstrap). */
    public static boolean mayInvokeInstalledRuntimeCtl(Context context) {
        return mayDispatchRuntimeCtl(context) && RuntimeCtlPresenceGate.isPresent();
    }

    /**
     * First missing prerequisite: F-Droid (if Termux missing) → Termux → APK permission → Termux
     * transport gate → Termux:API companion app.
     */
    public static BlockReason blockReason(Context context) {
        if (!isTermuxInstalled(context)) {
            if (!isFdroidInstalled(context)) {
                return BlockReason.FDROID_NOT_INSTALLED;
            }
            return BlockReason.TERMUX_NOT_INSTALLED;
        }
        if (!isRunCommandPermissionGranted(context)) {
            return BlockReason.RUN_COMMAND_NOT_GRANTED;
        }
        TermuxTransportGate.State gate = TermuxTransportGate.getState();
        if (gate == TermuxTransportGate.State.ALLOW_EXTERNAL_APPS_DISABLED) {
            return BlockReason.TERMUX_ALLOW_EXTERNAL_APPS_DISABLED;
        }
        if (!TermuxTransportGate.isReady()) {
            return BlockReason.TERMUX_TRANSPORT_CHECKING;
        }
        if (!isTermuxApiAppInstalled(context)) {
            TermuxApiPackageGate.reset();
            TermuxBuildDepsGate.reset();
            return BlockReason.TERMUX_API_NOT_INSTALLED;
        }
        if (TermuxApiPackageGate.isInstallInFlight()) {
            return BlockReason.TERMUX_API_PKG_INSTALLING;
        }
        if (!TermuxApiPackageGate.isInstalled()) {
            if (TermuxApiPackageGate.getState() == TermuxApiPackageGate.State.NOT_INSTALLED) {
                return BlockReason.TERMUX_API_PKG_NOT_INSTALLED;
            }
            return BlockReason.TERMUX_API_PKG_CHECKING;
        }
        if (TermuxBuildDepsGate.isInstallInFlight()) {
            return BlockReason.TERMUX_BUILD_DEPS_INSTALLING;
        }
        if (!TermuxBuildDepsGate.isInstalled()) {
            if (TermuxBuildDepsGate.getState() == TermuxBuildDepsGate.State.NOT_INSTALLED) {
                return BlockReason.TERMUX_BUILD_DEPS_NOT_INSTALLED;
            }
            return BlockReason.TERMUX_BUILD_DEPS_CHECKING;
        }
        return BlockReason.NONE;
    }
}