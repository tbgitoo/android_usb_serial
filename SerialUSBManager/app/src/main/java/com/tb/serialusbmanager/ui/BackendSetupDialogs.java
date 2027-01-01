package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.tb.serialusbmanager.R;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;
import com.tb.serialusbmanager.runtime.TermuxTransportGate;

/** Prerequisite UX before runtime ctl / provisioning can run. */
public final class BackendSetupDialogs {

    private static final String TERMUX_PACKAGE = TermuxRuntimePrerequisites.TERMUX_PACKAGE;

    private static final String TERMUX_FDROID_HTTPS =
            "https://f-droid.org/packages/" + TERMUX_PACKAGE + "/";

    private static final String FDROID_WEB_INSTALL = "https://f-droid.org/";

    private BackendSetupDialogs() {
    }

    public static void showInstallBackendPrerequisite(Context context) {
        if (context == null) {
            return;
        }
        TermuxRuntimePrerequisites.BlockReason reason =
                TermuxRuntimePrerequisites.blockReason(context);
        String body =
                context.getString(R.string.backend_setup_intro_optional)
                        + "\n\n"
                        + context.getString(stageMessageRes(reason));
        int actionRes;
        Runnable action;
        switch (reason) {
            case FDROID_NOT_INSTALLED:
                actionRes = R.string.backend_setup_install_fdroid;
                action = () -> openFdroidBootstrapWeb(context);
                break;
            case TERMUX_NOT_INSTALLED:
                actionRes = R.string.backend_setup_install_termux_fdroid;
                action = () -> openTermuxInFdroidApp(context);
                break;
            case RUN_COMMAND_NOT_GRANTED:
                actionRes = R.string.backend_setup_open_app_settings;
                action = () -> openThisAppSettings(context);
                break;
            case TERMUX_ALLOW_EXTERNAL_APPS_DISABLED:
                actionRes = R.string.backend_setup_open_termux;
                action = () -> openTermuxApp(context);
                break;
            case TERMUX_TRANSPORT_CHECKING:
                actionRes = R.string.backend_setup_retry_termux_check;
                action = () -> {
                    TermuxTransportGate.prepareRecheckOnResume();
                    TermuxTransportGate.requestProbeIfNeeded(context.getApplicationContext());
                    TransportCheckRetry.notifyRetryRequested();
                };
                break;
            case TERMUX_API_NOT_INSTALLED:
                actionRes = R.string.backend_setup_install_termux_api_fdroid;
                action = () -> openTermuxApiInFdroidApp(context);
                break;
            case TERMUX_API_PKG_CHECKING:
                actionRes = R.string.backend_setup_retry_termux_api_pkg_check;
                action = () -> TermuxApiPkgInstallRequest.notifyProbeRetryRequested();
                break;
            case TERMUX_API_PKG_NOT_INSTALLED:
                actionRes = R.string.backend_setup_install_termux_api_pkg;
                action = () -> showTermuxApiPkgInstallConfirm(context);
                break;
            case TERMUX_API_PKG_INSTALLING:
                Toast.makeText(
                                context,
                                R.string.backend_setup_pkg_install_in_progress,
                                Toast.LENGTH_SHORT)
                        .show();
                return;
            case TERMUX_BUILD_DEPS_CHECKING:
                actionRes = R.string.backend_setup_retry_build_deps_check;
                action = () -> TermuxBuildDepsInstallRequest.notifyProbeRetryRequested();
                break;
            case TERMUX_BUILD_DEPS_NOT_INSTALLED:
                actionRes = R.string.action_install_native_usb_tooling;
                action = () -> AutomatedBackendSetupDialogs.show(context, true);
                break;
            case TERMUX_BUILD_DEPS_INSTALLING:
                Toast.makeText(
                                context,
                                R.string.backend_setup_build_deps_install_in_progress,
                                Toast.LENGTH_SHORT)
                        .show();
                return;
            case NONE:
            default:
                return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.backend_setup_title)
                .setMessage(body)
                .setPositiveButton(actionRes, (d, w) -> action.run())
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    /** Consent for Termux {@code pkg install termux-api} only (basic backend infrastructure). */
    public static void showTermuxApiPkgInstallConfirm(Context context) {
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.backend_setup_pkg_install_confirm_title)
                .setMessage(R.string.backend_setup_pkg_install_confirm_message)
                .setPositiveButton(
                        R.string.confirm_proceed,
                        (d, w) -> TermuxApiPkgInstallRequest.notifyInstallRequested())
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private static int stageMessageRes(TermuxRuntimePrerequisites.BlockReason reason) {
        switch (reason) {
            case FDROID_NOT_INSTALLED:
                return R.string.backend_setup_step_fdroid;
            case TERMUX_NOT_INSTALLED:
                return R.string.backend_setup_step_termux;
            case RUN_COMMAND_NOT_GRANTED:
                return R.string.backend_setup_message_run_command;
            case TERMUX_ALLOW_EXTERNAL_APPS_DISABLED:
                return R.string.backend_setup_step_allow_external_apps;
            case TERMUX_TRANSPORT_CHECKING:
                return R.string.backend_setup_step_transport_checking;
            case TERMUX_API_NOT_INSTALLED:
                return R.string.backend_setup_step_termux_api;
            case TERMUX_API_PKG_CHECKING:
                return R.string.backend_setup_step_termux_api_pkg_checking;
            case TERMUX_API_PKG_NOT_INSTALLED:
                return R.string.backend_setup_step_termux_api_pkg;
            case TERMUX_API_PKG_INSTALLING:
                return R.string.backend_setup_step_termux_api_pkg_installing;
            case TERMUX_BUILD_DEPS_CHECKING:
                return R.string.backend_setup_step_build_deps_checking;
            case TERMUX_BUILD_DEPS_NOT_INSTALLED:
                return R.string.backend_setup_step_build_deps;
            case TERMUX_BUILD_DEPS_INSTALLING:
                return R.string.backend_setup_build_deps_install_progress_message;
            default:
                return R.string.backend_setup_step_termux;
        }
    }

    private static void openTermuxApp(Context context) {
        Intent launch =
                context.getPackageManager()
                        .getLaunchIntentForPackage(TermuxRuntimePrerequisites.TERMUX_PACKAGE);
        if (launch != null) {
            ExternalAppLaunch.startView(context, launch);
        }
    }

    private static void openFdroidBootstrapWeb(Context context) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(FDROID_WEB_INSTALL));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        if (!ExternalAppLaunch.startView(context, intent)) {
            Toast.makeText(context, R.string.backend_setup_fdroid_open_failed, Toast.LENGTH_LONG).show();
            return;
        }
        toastSeparateWindowHint(context);
    }

    private static void openTermuxApiInFdroidApp(Context context) {
        String api = TermuxRuntimePrerequisites.TERMUX_API_PACKAGE;
        String https = TermuxRuntimePrerequisites.TERMUX_API_FDROID_HTTPS;
        String fdroid = TermuxRuntimePrerequisites.FDROID_PACKAGE;
        if (tryView(context, Uri.parse(https), fdroid, Intent.CATEGORY_BROWSABLE)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(context, Uri.parse("fdroid.app:" + api), fdroid, null)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(context, Uri.parse("market://details?id=" + api), fdroid, null)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(
                context, Uri.parse("https://f-droid.org/app/" + api), fdroid, Intent.CATEGORY_BROWSABLE)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(context, Uri.parse(https), null, Intent.CATEGORY_BROWSABLE)) {
            toastSeparateWindowHint(context);
            return;
        }
        Toast.makeText(context, R.string.backend_setup_fdroid_open_failed, Toast.LENGTH_LONG).show();
    }

    private static void openTermuxInFdroidApp(Context context) {
        String fdroid = TermuxRuntimePrerequisites.FDROID_PACKAGE;
        if (tryView(context, Uri.parse(TERMUX_FDROID_HTTPS), fdroid, Intent.CATEGORY_BROWSABLE)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(context, Uri.parse("fdroid.app:" + TERMUX_PACKAGE), fdroid, null)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(
                context,
                Uri.parse("market://details?id=" + TERMUX_PACKAGE),
                fdroid,
                null)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(
                context,
                Uri.parse("https://f-droid.org/app/" + TERMUX_PACKAGE),
                fdroid,
                Intent.CATEGORY_BROWSABLE)) {
            toastSeparateWindowHint(context);
            return;
        }
        if (tryView(context, Uri.parse(TERMUX_FDROID_HTTPS), null, Intent.CATEGORY_BROWSABLE)) {
            toastSeparateWindowHint(context);
            return;
        }
        Toast.makeText(context, R.string.backend_setup_fdroid_open_failed, Toast.LENGTH_LONG).show();
    }

    private static boolean tryView(
            Context context, Uri uri, String packageName, String category) {
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        if (category != null) {
            intent.addCategory(category);
        }
        if (packageName != null) {
            intent.setPackage(packageName);
        }
        return ExternalAppLaunch.startView(context, intent);
    }

    private static void openThisAppSettings(Context context) {
        Intent intent =
                new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.getPackageName()));
        if (!ExternalAppLaunch.startView(context, intent)) {
            Toast.makeText(context, R.string.backend_setup_fdroid_open_failed, Toast.LENGTH_LONG)
                    .show();
        }
    }

    private static void toastSeparateWindowHint(Context context) {
        Toast.makeText(context, R.string.backend_setup_return_hint, Toast.LENGTH_LONG).show();
    }

}