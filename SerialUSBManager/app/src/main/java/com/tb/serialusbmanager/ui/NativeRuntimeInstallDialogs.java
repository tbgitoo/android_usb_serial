package com.tb.serialusbmanager.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.tb.serialusbmanager.R;

/** User consent before ctl {@code install} provisions the native USB stack in Termux. */
public final class NativeRuntimeInstallDialogs {

    public interface Host {
        void onNativeRuntimeInstallProceed();
    }

    private NativeRuntimeInstallDialogs() {
    }

    public static void showConsent(@NonNull Context context, @NonNull Host host) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.native_install_consent_title)
                .setMessage(R.string.native_install_consent_message)
                .setPositiveButton(
                        R.string.confirm_proceed,
                        (d, w) -> host.onNativeRuntimeInstallProceed())
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }
}