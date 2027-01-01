package com.tb.serialusbmanager.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.tb.serialusbmanager.R;
import com.tb.serialusbmanager.runtime.TermuxApiPackageGate;
import com.tb.serialusbmanager.runtime.TermuxBuildDepsGate;

/** One Proceed dialog for Termux packages + optional native {@code android_usb_serial} install. */
public final class AutomatedBackendSetupDialogs {

    private AutomatedBackendSetupDialogs() {
    }

    /**
     * Native USB tooling consent — only after Termux {@code termux-api} is installed.
     * Basic infrastructure ({@code termux-api}) uses {@link BackendSetupDialogs#showTermuxApiPkgInstallConfirm}.
     */
    public static void show(@NonNull Context context, boolean includeNativeUsbManagerInstall) {
        if (!TermuxApiPackageGate.isInstalled()) {
            BackendSetupDialogs.showTermuxApiPkgInstallConfirm(context);
            return;
        }
        boolean buildDepsReady = TermuxBuildDepsGate.isInstalled();

        int titleRes;
        int messageRes;
        if (buildDepsReady && includeNativeUsbManagerInstall) {
            titleRes = R.string.backend_setup_automated_consent_title_native_stack_only;
            messageRes = R.string.backend_setup_automated_consent_message_native_stack_only;
        } else if (includeNativeUsbManagerInstall) {
            titleRes = R.string.backend_setup_automated_consent_title_native_tooling;
            messageRes = R.string.backend_setup_automated_consent_message_native_tooling;
        } else {
            titleRes = R.string.backend_setup_automated_consent_title_native_tooling;
            messageRes = R.string.backend_setup_automated_consent_message_build_deps_only;
        }

        new AlertDialog.Builder(context)
                .setTitle(titleRes)
                .setMessage(messageRes)
                .setPositiveButton(
                        R.string.confirm_proceed,
                        (d, w) ->
                                AutomatedBackendSetupRequest.notifyProceed(
                                        includeNativeUsbManagerInstall))
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }
}