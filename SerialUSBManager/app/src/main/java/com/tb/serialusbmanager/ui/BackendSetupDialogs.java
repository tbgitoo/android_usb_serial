package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.tb.serialusbmanager.R;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;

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

    private static int stageMessageRes(TermuxRuntimePrerequisites.BlockReason reason) {
        switch (reason) {
            case FDROID_NOT_INSTALLED:
                return R.string.backend_setup_step_fdroid;
            case TERMUX_NOT_INSTALLED:
                return R.string.backend_setup_step_termux;
            case RUN_COMMAND_NOT_GRANTED:
                return R.string.backend_setup_message_run_command;
            default:
                return R.string.backend_setup_step_termux;
        }
    }

    private static void openFdroidBootstrapWeb(Context context) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(FDROID_WEB_INSTALL));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        if (!ExternalAppLaunch.startView(context, intent)) {
            Toast.makeText(context, R.string.backend_setup_fdroid_open_failed, Toast.LENGTH_LONG).show();
            return;
        }
        toastReturnHint(context);
    }

    private static void openTermuxInFdroidApp(Context context) {
        String fdroid = TermuxRuntimePrerequisites.FDROID_PACKAGE;
        if (tryView(context, Uri.parse(TERMUX_FDROID_HTTPS), fdroid, Intent.CATEGORY_BROWSABLE)) {
            toastReturnHint(context);
            return;
        }
        if (tryView(context, Uri.parse("fdroid.app:" + TERMUX_PACKAGE), fdroid, null)) {
            toastReturnHint(context);
            return;
        }
        if (tryView(
                context,
                Uri.parse("market://details?id=" + TERMUX_PACKAGE),
                fdroid,
                null)) {
            toastReturnHint(context);
            return;
        }
        if (tryView(
                context,
                Uri.parse("https://f-droid.org/app/" + TERMUX_PACKAGE),
                fdroid,
                Intent.CATEGORY_BROWSABLE)) {
            toastReturnHint(context);
            return;
        }
        if (tryView(context, Uri.parse(TERMUX_FDROID_HTTPS), null, Intent.CATEGORY_BROWSABLE)) {
            toastReturnHint(context);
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
            return;
        }
        toastReturnHint(context);
    }

    private static void toastReturnHint(Context context) {
        Toast.makeText(context, R.string.backend_setup_return_hint, Toast.LENGTH_LONG).show();
    }
}