package com.tb.serialusbmanager;

import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.tb.serialusbmanager.runtime.TermuxApiPackageGate;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;
import com.tb.serialusbmanager.ui.BackendSetupDialogs;
import com.tb.serialusbmanager.ui.ExternalAppLaunch;
import com.tb.serialusbmanager.ui.ManagerStatusIndex;
import com.tb.serialusbmanager.ui.AutomatedBackendSetupDialogs;
import com.tb.serialusbmanager.ui.RuntimeControlPolicy;
import com.tb.serialusbmanager.ui.ConnectSerialPolicy;
import com.tb.serialusbmanager.ui.ArduinoControlPolicy;
import com.tb.serialusbmanager.ui.ArduinoTryCliFormatter;
import com.tb.serialusbmanager.ui.ArduinoUiCoordinator;
import com.tb.serialusbmanager.ui.RuntimeUiCoordinator;
import com.tb.serialusbmanager.ui.SerialStatusFormatter;
import com.tb.serialusbmanager.usb.DeviceRecord;
import com.tb.serialusbmanager.usb.EndpointRecord;
import com.tb.serialusbmanager.usb.InterfaceRecord;
import com.tb.serialusbmanager.usb.UsbEnumeration;
import com.tb.serialusbmanager.usb.UsbEnumerationJson;
import com.tb.serialusbmanager.usb.UsbMetadataCollector;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends AppCompatActivity
        implements RuntimeUiCoordinator.Host, ArduinoUiCoordinator.Host {

    private TextView deviceCountView;
    private TextView errorView;
    private TextView emptyView;
    private ScrollView scrollDevices;
    private LinearLayout deviceListContainer;

    private TextView runtimeInstallView;
    private TextView runtimeManagerView;
    private TextView runtimeSummaryView;
    private TextView runtimeProvisionView;
    private TextView runtimeTransportErrorView;
    private MaterialButton buttonInstallBackend;
    private MaterialButton buttonVerify;
    private MaterialButton buttonInstall;
    private MaterialButton buttonRepair;
    private MaterialButton buttonStartManager;
    private MaterialButton buttonStopManager;

    private TextView arduinoStatusView;
    private TextView arduinoProgressView;
    private MaterialButton buttonArduinoInfo;
    private MaterialButton buttonArduinoInstall;
    private MaterialButton buttonArduinoRepair;
    private MaterialButton buttonArduinoTryCli;
    private @Nullable ArduinoUiCoordinator arduinoCoordinator;
    private @Nullable ArduinoUiCoordinator.ArduinoUiState arduinoUiState;
    private boolean arduinoSyncedAfterRuntimeValid;

    private @Nullable UsbEnumeration currentEnumeration;
    private boolean usbReceiverRegistered;
    private @Nullable RuntimeUiCoordinator runtimeCoordinator;
    private @Nullable RuntimeUiCoordinator.RuntimeUiState runtimeUiState;
    private @Nullable AlertDialog automatedBackendSetupProgressDialog;
    private boolean wasAutomatedBackendSetupInProgress;
    private @Nullable AlertDialog termuxApiPkgProgressDialog;
    private boolean wasTermuxApiPkgInstallInFlight;

    private @Nullable Set<String> lastEnumeratedUsbPaths;

    /** Per {@code usb_path}; default collapsed when absent. */
    private final Map<String, Boolean> deviceSectionExpanded = new HashMap<>();

    /** Registered in {@link #onResume()} only — attach/detach while foreground triggers §4.7 status. */
    private final BroadcastReceiver usbChangeReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null || intent.getAction() == null) {
                        return;
                    }
                    String action = intent.getAction();
                    if (!UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)
                            && !UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                        return;
                    }
                    refreshEnumeration();
                    if (runtimeCoordinator != null) {
                        runtimeCoordinator.onUsbHostBroadcast(action);
                    }
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        deviceCountView = findViewById(R.id.text_device_count);
        errorView = findViewById(R.id.text_error);
        emptyView = findViewById(R.id.text_empty);
        scrollDevices = findViewById(R.id.scroll_devices);
        deviceListContainer = findViewById(R.id.device_list_container);

        runtimeInstallView = findViewById(R.id.text_runtime_install);
        runtimeManagerView = findViewById(R.id.text_runtime_manager);
        runtimeSummaryView = findViewById(R.id.text_runtime_summary);
        runtimeProvisionView = findViewById(R.id.text_runtime_provision);
        runtimeTransportErrorView = findViewById(R.id.text_runtime_transport_error);
        buttonInstallBackend = findViewById(R.id.button_runtime_install_backend);
        buttonVerify = findViewById(R.id.button_runtime_verify);
        buttonInstall = findViewById(R.id.button_runtime_install);
        buttonRepair = findViewById(R.id.button_runtime_repair);
        buttonStartManager = findViewById(R.id.button_runtime_start_manager);
        buttonStopManager = findViewById(R.id.button_runtime_stop_manager);

        runtimeCoordinator = new RuntimeUiCoordinator(this, this);
        arduinoCoordinator = new ArduinoUiCoordinator(this, this);
        runtimeCoordinator.setArduinoDelegate(arduinoCoordinator);

        arduinoStatusView = findViewById(R.id.text_arduino_status);
        arduinoProgressView = findViewById(R.id.text_arduino_progress);
        buttonArduinoInfo = findViewById(R.id.button_arduino_info);
        buttonArduinoInstall = findViewById(R.id.button_arduino_install);
        buttonArduinoRepair = findViewById(R.id.button_arduino_repair);
        buttonArduinoTryCli = findViewById(R.id.button_arduino_try_cli);

        MaterialButton refreshButton = findViewById(R.id.button_refresh);
        refreshButton.setOnClickListener(v -> onManualRefresh());

        MaterialButton copyJsonButton = findViewById(R.id.button_copy_json);
        copyJsonButton.setOnClickListener(v -> copyJsonToClipboard());

        buttonInstallBackend.setOnClickListener(v -> onInstallBackendOrNativeToolingClicked());
        buttonVerify.setOnClickListener(v -> runtimeCoordinator.requestRuntimeInfo());
        buttonInstall.setOnClickListener(v -> offerNativeRuntimeInstallConsent());
        buttonRepair.setOnClickListener(v -> confirmRepair());
        buttonStartManager.setOnClickListener(v -> runtimeCoordinator.requestStartManager());
        buttonStopManager.setOnClickListener(v -> runtimeCoordinator.requestStopManager());

        buttonArduinoInfo.setOnClickListener(v -> arduinoCoordinator.requestInfo());
        buttonArduinoInstall.setOnClickListener(v -> confirmArduinoInstall());
        buttonArduinoRepair.setOnClickListener(v -> confirmArduinoRepair());
        buttonArduinoTryCli.setOnClickListener(v -> showTryArduinoCliDialog());

        refreshEnumeration();
    }

    private void onManualRefresh() {
        refreshEnumeration();
        runtimeCoordinator.refreshAll();
        if (arduinoCoordinator != null) {
            arduinoCoordinator.onUsbRuntimeReady();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerUsbReceiver();
        runtimeCoordinator.onResume();
        arduinoCoordinator.onResume();
        runtimeCoordinator.refreshSerialStatusOnForegroundResume();
        refreshEnumeration();
        if (runtimeUiState != null) {
            bindRuntimePanel(runtimeUiState);
        }
        if (arduinoUiState != null) {
            bindArduinoPanel(arduinoUiState);
        }
        ExternalAppLaunch.bringHostTaskForward(this);
    }

    @Override
    protected void onPause() {
        runtimeCoordinator.onPause();
        unregisterUsbReceiver();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        runtimeCoordinator.onPause();
        runtimeCoordinator.onDestroyUi();
        super.onDestroy();
    }


    public void onArduinoUiUpdate(ArduinoUiCoordinator.ArduinoUiState state) {
        arduinoUiState = state;
        bindArduinoPanel(state);
    }

    private void bindArduinoPanel(ArduinoUiCoordinator.ArduinoUiState state) {
        arduinoStatusView.setText(state.summary);
        if (state.progressLine != null && !state.progressLine.isEmpty()) {
            arduinoProgressView.setText(state.progressLine);
            arduinoProgressView.setVisibility(View.VISIBLE);
        } else {
            arduinoProgressView.setVisibility(View.GONE);
        }
        boolean busy = state.longOpInFlight;
        boolean canCtl = state.transportReady && !busy;
        boolean showInstall =
                ArduinoControlPolicy.showInstall(
                        state.transportReady,
                        state.probeAnswered,
                        state.healthy,
                        state.arduinoCliPresent,
                        state.partialInstall,
                        state.lastInstallFailed);
        boolean showInfo =
                ArduinoControlPolicy.showInfo(
                        state.transportReady,
                        state.probeAnswered,
                        state.arduinoCliPresent,
                        state.partialInstall,
                        state.lastInstallFailed,
                        state.anyComponentPresent);
        boolean showRepair =
                ArduinoControlPolicy.showUpdateOrRepair(
                        state.transportReady,
                        state.probeAnswered,
                        state.arduinoCliPresent,
                        state.partialInstall,
                        state.healthy,
                        state.lastInstallFailed,
                        state.longOpInFlight);
        boolean showTryCli =
                ArduinoControlPolicy.showTryArduinoCli(
                        state.transportReady,
                        state.probeAnswered,
                        state.healthy,
                        state.partialInstall,
                        state.lastInstallFailed,
                        state.longOpInFlight);
        buttonArduinoInstall.setVisibility(showInstall ? View.VISIBLE : View.GONE);
        buttonArduinoInfo.setVisibility(showInfo ? View.VISIBLE : View.GONE);
        buttonArduinoRepair.setVisibility(showRepair ? View.VISIBLE : View.GONE);
        buttonArduinoTryCli.setVisibility(showTryCli ? View.VISIBLE : View.GONE);
        buttonArduinoRepair.setText(R.string.action_update_repair);
        buttonArduinoInfo.setEnabled(canCtl);
        buttonArduinoInstall.setEnabled(canCtl && !state.healthy);
        buttonArduinoRepair.setEnabled(canCtl && showRepair);
        buttonArduinoTryCli.setEnabled(canCtl && showTryCli);
    }

    private void confirmArduinoInstall() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.arduino_install_consent_title)
                .setMessage(R.string.arduino_install_consent_message)
                .setPositiveButton(
                        android.R.string.ok,
                        (d, w) -> {
                            if (!arduinoCoordinator.requestInstall()) {
                                Toast.makeText(this, R.string.runtime_transport_unavailable, Toast.LENGTH_LONG)
                                        .show();
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmArduinoRepair() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.arduino_repair_consent_title)
                .setMessage(R.string.arduino_repair_consent_message)
                .setPositiveButton(
                        android.R.string.ok,
                        (d, w) -> {
                            if (!arduinoCoordinator.requestRepair()) {
                                Toast.makeText(this, R.string.runtime_transport_unavailable, Toast.LENGTH_LONG)
                                        .show();
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void onRuntimeUiUpdate(RuntimeUiCoordinator.RuntimeUiState state) {
        runtimeUiState = state;
        bindRuntimePanel(state);
        updateAutomatedBackendSetupProgress(state);
        updateTermuxApiPkgInstallProgress(state);
        refreshEnumeration();
        if (state.installUi == RuntimeControlPolicy.InstallUiState.VALID) {
            if (!arduinoSyncedAfterRuntimeValid && arduinoCoordinator != null) {
                arduinoSyncedAfterRuntimeValid = true;
                arduinoCoordinator.onUsbRuntimeReady();
            }
        } else {
            arduinoSyncedAfterRuntimeValid = false;
        }
    }

    private void showTryArduinoCliDialog() {
        boolean managerReachable =
                runtimeUiState != null && runtimeUiState.managerOperational;
        ManagerStatusIndex manager =
                runtimeUiState != null
                        ? runtimeUiState.manager
                        : ManagerStatusIndex.empty();
        Set<String> usbPaths =
                lastEnumeratedUsbPaths != null
                        ? lastEnumeratedUsbPaths
                        : Collections.emptySet();
        long nowMs = System.currentTimeMillis();
        ArduinoTryCliFormatter.SerialUsbContext situation =
                ArduinoTryCliFormatter.classify(managerReachable, manager, usbPaths, nowMs);

        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        column.setPadding(pad, pad, pad, pad);

        appendTryCliParagraph(column, getString(R.string.arduino_try_cli_intro));
        appendTryCliParagraph(
                column, ArduinoTryCliFormatter.contextMessage(this, situation));
        appendTryCliParagraph(column, getString(R.string.arduino_try_cli_cmd1_label));
        appendTryCliMonospaceCommand(column, ArduinoTryCliFormatter.CMD_VERSION);
        appendTryCliParagraph(column, getString(R.string.arduino_try_cli_cmd2_label));
        appendTryCliMonospaceCommand(column, ArduinoTryCliFormatter.CMD_BOARD_LIST);
        appendTryCliParagraph(column, getString(R.string.arduino_try_cli_cmd3_label));
        appendTryCliMonospaceCommand(column, ArduinoTryCliFormatter.CMD_HELP);

        scroll.addView(column);
        new AlertDialog.Builder(this)
                .setTitle(R.string.arduino_try_cli_title)
                .setView(scroll)
                .setPositiveButton(R.string.arduino_try_cli_close, null)
                .setNeutralButton(
                        R.string.arduino_try_cli_copy_commands,
                        (d, w) -> copyTryCliCommandsToClipboard())
                .setNegativeButton(
                        R.string.arduino_try_cli_open_termux,
                        (d, w) -> openTermuxForTryCli())
                .show();
    }

    private void appendTryCliParagraph(LinearLayout parent, CharSequence text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        int gap = (int) (8 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = gap;
        tv.setLayoutParams(lp);
        parent.addView(tv);
    }

    private void appendTryCliMonospaceCommand(LinearLayout parent, String command) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(true);
        hsv.setFillViewport(true);
        TextView tv = new TextView(this);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setText(command);
        int gap = (int) (12 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = gap;
        hsv.setLayoutParams(lp);
        hsv.addView(tv);
        parent.addView(hsv);
    }

    private void copyTryCliCommandsToClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(
                ClipData.newPlainText(
                        "arduino_cli_commands", ArduinoTryCliFormatter.clipboardCommands()));
        Toast.makeText(this, R.string.arduino_try_cli_commands_copied, Toast.LENGTH_SHORT).show();
    }

    private void openTermuxForTryCli() {
        try {
            if (!ExternalAppLaunch.launchTermux(this)) {
                Toast.makeText(this, R.string.arduino_try_cli_termux_launch_failed, Toast.LENGTH_LONG)
                        .show();
            }
        } catch (SecurityException e) {
            Toast.makeText(this, R.string.arduino_try_cli_termux_launch_failed, Toast.LENGTH_LONG)
                    .show();
        }
    }

    @Override
    public void showArduinoInfoDialog(CharSequence body) {
        ScrollView scroll = new ScrollView(this);
        TextView text = new TextView(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        text.setText(body);
        text.setTextIsSelectable(true);
        scroll.addView(text);
        new AlertDialog.Builder(this)
                .setTitle(R.string.arduino_info_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @Override
    public void showRuntimeInfoDialog(CharSequence body) {
        ScrollView scroll = new ScrollView(this);
        TextView text = new TextView(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        text.setText(body);
        text.setTextIsSelectable(true);
        scroll.addView(text);
        new AlertDialog.Builder(this)
                .setTitle(R.string.runtime_info_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @Override
    public void onFirstLaunchInstallOffer() {
        if (runtimeUiState != null && runtimeUiState.probe.installationValid) {
            return;
        }
        if (!TermuxRuntimePrerequisites.backendSetupComplete(this)) {
            BackendSetupDialogs.showInstallBackendPrerequisite(this);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.first_launch_setup_title)
                .setMessage(R.string.first_launch_setup_message)
                .setPositiveButton(
                        R.string.first_launch_install,
                        (d, w) -> AutomatedBackendSetupDialogs.show(this, true))
                .setNegativeButton(R.string.first_launch_later, (d, w) -> runtimeCoordinator.markSetupDeferred())
                .show();
    }

    private void updateAutomatedBackendSetupProgress(RuntimeUiCoordinator.RuntimeUiState state) {
        boolean inProgress = state.automatedBackendSetupInProgress;
        if (inProgress) {
            String message =
                    state.provisionSummary.isEmpty()
                            ? getString(R.string.backend_setup_automated_progress_starting)
                            : state.provisionSummary;
            if (automatedBackendSetupProgressDialog == null
                    || !automatedBackendSetupProgressDialog.isShowing()) {
                automatedBackendSetupProgressDialog =
                        new AlertDialog.Builder(this)
                                .setTitle(R.string.backend_setup_automated_progress_title)
                                .setMessage(message)
                                .setCancelable(false)
                                .create();
                automatedBackendSetupProgressDialog.show();
            } else {
                automatedBackendSetupProgressDialog.setMessage(message);
            }
        } else if (automatedBackendSetupProgressDialog != null
                && automatedBackendSetupProgressDialog.isShowing()) {
            automatedBackendSetupProgressDialog.dismiss();
            automatedBackendSetupProgressDialog = null;
        }
        if (wasAutomatedBackendSetupInProgress && !inProgress) {
            if (state.transportMessage != null && !state.transportMessage.isEmpty()) {
                Toast.makeText(this, state.transportMessage, Toast.LENGTH_LONG).show();
            } else if (!state.provisionSummary.isEmpty()
                    && state.provisionSummary.equals(
                            getString(R.string.backend_setup_automated_succeeded))) {
                Toast.makeText(this, R.string.backend_setup_automated_succeeded, Toast.LENGTH_LONG)
                        .show();
            }
        }
        wasAutomatedBackendSetupInProgress = inProgress;
    }

    private void updateTermuxApiPkgInstallProgress(RuntimeUiCoordinator.RuntimeUiState state) {
        boolean inProgress =
                state.termuxApiPkgInstallInFlight && !state.automatedBackendSetupInProgress;
        if (inProgress) {
            String message =
                    state.provisionSummary.isEmpty()
                            ? getString(R.string.backend_setup_pkg_install_progress_message)
                            : state.provisionSummary;
            if (termuxApiPkgProgressDialog == null || !termuxApiPkgProgressDialog.isShowing()) {
                termuxApiPkgProgressDialog =
                        new AlertDialog.Builder(this)
                                .setTitle(R.string.backend_setup_pkg_install_progress_title)
                                .setMessage(message)
                                .setCancelable(false)
                                .create();
                termuxApiPkgProgressDialog.show();
            } else {
                termuxApiPkgProgressDialog.setMessage(message);
            }
        } else if (termuxApiPkgProgressDialog != null && termuxApiPkgProgressDialog.isShowing()) {
            termuxApiPkgProgressDialog.dismiss();
            termuxApiPkgProgressDialog = null;
        }
        if (wasTermuxApiPkgInstallInFlight
                && !state.termuxApiPkgInstallInFlight
                && TermuxApiPackageGate.isInstalled()) {
            Toast.makeText(this, R.string.backend_setup_pkg_install_succeeded, Toast.LENGTH_LONG)
                    .show();
        }
        wasTermuxApiPkgInstallInFlight = state.termuxApiPkgInstallInFlight;
    }

    private void bindRuntimePanel(RuntimeUiCoordinator.RuntimeUiState state) {
        boolean backendPrereq = !TermuxRuntimePrerequisites.backendSetupComplete(this);

        if (backendPrereq) {
            runtimeInstallView.setText(R.string.runtime_backend_not_installed);
        } else if (state.nativeUsbInstallInProgress) {
            runtimeInstallView.setText(R.string.runtime_install_in_progress);
        } else {
            switch (state.installUi) {
                case VALID:
                    runtimeInstallView.setText(
                            state.updateAvailable
                                    ? R.string.runtime_install_update_available
                                    : R.string.runtime_install_valid);
                    break;
                case MISSING:
                    runtimeInstallView.setText(R.string.runtime_install_missing);
                    break;
                case INVALID:
                    runtimeInstallView.setText(R.string.runtime_install_invalid);
                    break;
                case TRANSPORT_UNAVAILABLE:
                    runtimeInstallView.setText(R.string.runtime_transport_unavailable);
                    break;
                default:
                    runtimeInstallView.setText(R.string.runtime_install_unknown);
                    break;
            }
        }

        if (state.installUi == RuntimeControlPolicy.InstallUiState.TRANSPORT_UNAVAILABLE) {
            runtimeManagerView.setText(R.string.runtime_manager_unknown);
        } else if (state.managerStopInProgress) {
            runtimeManagerView.setText(R.string.runtime_manager_stopping);
        } else if (state.managerStartAwaitingStatus) {
            runtimeManagerView.setText(R.string.runtime_manager_starting);
        } else if (state.managerOperational) {
            runtimeManagerView.setText(R.string.runtime_manager_up);
        } else if (state.probe.installationValid) {
            runtimeManagerView.setText(R.string.runtime_manager_stopped);
        } else {
            runtimeManagerView.setText(R.string.runtime_manager_unknown);
        }

        runtimeSummaryView.setText(
                getString(
                        R.string.runtime_summary_counts,
                        state.manager.summaryActive,
                        state.manager.summaryPending));

        runtimeProvisionView.setText(
                state.provisionSummary.isEmpty()
                        ? getString(R.string.runtime_provision_none)
                        : state.provisionSummary);

        if (backendPrereq) {
            runtimeTransportErrorView.setVisibility(View.GONE);
        } else if (state.transportMessage != null && !state.transportMessage.isEmpty()) {
            runtimeTransportErrorView.setText(state.transportMessage);
            runtimeTransportErrorView.setVisibility(View.VISIBLE);
        } else {
            runtimeTransportErrorView.setVisibility(View.GONE);
        }

        if (backendPrereq) {
            buttonInstallBackend.setVisibility(View.VISIBLE);
            if (TermuxApiPackageGate.isInstalled()) {
                buttonInstallBackend.setText(R.string.action_install_native_usb_tooling);
            } else {
                buttonInstallBackend.setText(R.string.action_install_backend);
            }
            buttonVerify.setVisibility(View.GONE);
            buttonInstall.setVisibility(View.GONE);
            buttonRepair.setVisibility(View.GONE);
            buttonStartManager.setVisibility(View.GONE);
            buttonStopManager.setVisibility(View.GONE);
        } else {
            boolean offerNativeInstall =
                    (state.installUi == RuntimeControlPolicy.InstallUiState.UNKNOWN
                                    || state.installUi == RuntimeControlPolicy.InstallUiState.MISSING)
                            && !state.updateAvailable;
            boolean showUpdateOrRepair =
                    RuntimeControlPolicy.showUpdateOrRepair(
                            state.installUi, state.updateAvailable);

            buttonInstallBackend.setVisibility(View.GONE);
            buttonVerify.setVisibility(View.VISIBLE);
            buttonVerify.setText(R.string.action_info);
            if (offerNativeInstall) {
                buttonInstall.setVisibility(View.VISIBLE);
                buttonInstall.setText(R.string.action_install_native_usb_tooling);
            } else {
                buttonInstall.setVisibility(
                        RuntimeControlPolicy.showInstall(state.installUi)
                                ? View.VISIBLE
                                : View.GONE);
                buttonInstall.setText(R.string.action_install);
            }
            buttonRepair.setVisibility(showUpdateOrRepair ? View.VISIBLE : View.GONE);
            buttonRepair.setText(
                    state.updateAvailable
                            ? R.string.action_update_repair
                            : R.string.action_repair);
            buttonStartManager.setVisibility(
                    RuntimeControlPolicy.showStartManager(state.installUi, state.managerOperational)
                            ? View.VISIBLE
                            : View.GONE);
            buttonStopManager.setVisibility(
                    RuntimeControlPolicy.showStopManager(
                                    state.installUi,
                                    state.managerOperational,
                                    state.managerStopInProgress)
                            ? View.VISIBLE
                            : View.GONE);
        }

        boolean busy =
                state.longOpInFlight
                        || state.nativeUsbInstallInProgress
                        || state.automatedBackendSetupInProgress
                        || state.managerStopInProgress;
        buttonInstall.setEnabled(!busy);
        buttonRepair.setEnabled(!busy);
        buttonInstallBackend.setEnabled(!busy);
        buttonVerify.setEnabled(!busy);
        buttonStartManager.setEnabled(!busy);
        buttonStopManager.setEnabled(!busy);
    }

    private void onInstallBackendOrNativeToolingClicked() {
        if (TermuxApiPackageGate.isInstalled()) {
            AutomatedBackendSetupDialogs.show(this, true);
            return;
        }
        TermuxRuntimePrerequisites.BlockReason reason =
                TermuxRuntimePrerequisites.blockReason(this);
        if (reason == TermuxRuntimePrerequisites.BlockReason.TERMUX_API_PKG_NOT_INSTALLED
                || reason == TermuxRuntimePrerequisites.BlockReason.TERMUX_API_PKG_INSTALLING) {
            if (reason == TermuxRuntimePrerequisites.BlockReason.TERMUX_API_PKG_INSTALLING) {
                Toast.makeText(
                                this,
                                R.string.backend_setup_pkg_install_in_progress,
                                Toast.LENGTH_SHORT)
                        .show();
                return;
            }
            BackendSetupDialogs.showTermuxApiPkgInstallConfirm(this);
            return;
        }
        BackendSetupDialogs.showInstallBackendPrerequisite(this);
    }

    private void offerNativeRuntimeInstallConsent() {
        AutomatedBackendSetupDialogs.show(this, true);
    }

    private void confirmRepair() {
        boolean update =
                runtimeUiState != null && runtimeUiState.updateAvailable;
        new AlertDialog.Builder(this)
                .setTitle(
                        update
                                ? R.string.confirm_update_repair_title
                                : R.string.confirm_repair_title)
                .setMessage(
                        update
                                ? R.string.confirm_update_repair_message
                                : R.string.confirm_repair_message)
                .setPositiveButton(R.string.confirm_proceed, (d, w) -> {
                    if (!runtimeCoordinator.requestRepair()) {
                        Toast.makeText(this, R.string.duplicate_op_toast, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.confirm_cancel, null)
                .show();
    }

    private void registerUsbReceiver() {
        if (usbReceiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        ContextCompat.registerReceiver(this, usbChangeReceiver, filter,
                ContextCompat.RECEIVER_NOT_EXPORTED);
        usbReceiverRegistered = true;
    }

    private void unregisterUsbReceiver() {
        if (!usbReceiverRegistered) {
            return;
        }
        try {
            unregisterReceiver(usbChangeReceiver);
        } catch (IllegalArgumentException ignored) {
            // Already unregistered.
        }
        usbReceiverRegistered = false;
    }

    private void refreshEnumeration() {
        errorView.setVisibility(View.GONE);
        try {
            UsbManager usbManager = (UsbManager) getSystemService(USB_SERVICE);
            currentEnumeration = UsbMetadataCollector.collect(usbManager);
            renderEnumeration(usbManager, currentEnumeration);
        } catch (Exception e) {
            currentEnumeration = null;
            deviceListContainer.removeAllViews();
            deviceCountView.setText(getString(R.string.device_count, 0));
            emptyView.setVisibility(View.GONE);
            scrollDevices.setVisibility(View.GONE);
            errorView.setText(getString(R.string.enumeration_error, e.getMessage()));
            errorView.setVisibility(View.VISIBLE);
        }
    }

    private void renderEnumeration(UsbManager usbManager, UsbEnumeration enumeration) {
        int count = enumeration.devices.size();
        deviceCountView.setText(getString(R.string.device_count, count));
        deviceListContainer.removeAllViews();

        if (count == 0) {
            emptyView.setVisibility(View.VISIBLE);
            scrollDevices.setVisibility(View.GONE);
            if (runtimeCoordinator != null
                    && lastEnumeratedUsbPaths != null
                    && !lastEnumeratedUsbPaths.isEmpty()) {
                runtimeCoordinator.onUsbEnumerationPathsChanged(Collections.emptySet());
            }
            lastEnumeratedUsbPaths = Collections.emptySet();
            return;
        }

        emptyView.setVisibility(View.GONE);
        scrollDevices.setVisibility(View.VISIBLE);

        Set<String> paths = new HashSet<>();
        for (DeviceRecord d : enumeration.devices) {
            paths.add(d.path);
        }
        if (runtimeCoordinator != null
                && (lastEnumeratedUsbPaths == null || !lastEnumeratedUsbPaths.equals(paths))) {
            runtimeCoordinator.onUsbEnumerationPathsChanged(paths);
        }
        lastEnumeratedUsbPaths = paths;
        if (runtimeCoordinator != null) {
            runtimeCoordinator.onForegroundUsbEnumeration(paths);
        }

        ManagerStatusIndex mgr =
                runtimeUiState != null ? runtimeUiState.manager : ManagerStatusIndex.empty();
        boolean mgrReachable =
                runtimeUiState != null && runtimeUiState.managerOperational;
        boolean connectSerialUiEnabled = false;
        if (runtimeUiState != null) {
            connectSerialUiEnabled =
                    ConnectSerialPolicy.connectSerialUiEnabled(
                            runtimeUiState.installUi,
                            mgrReachable,
                            TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(this),
                            runtimeUiState.longOpInFlight);
        }
        String pendingConnect =
                runtimeUiState != null ? runtimeUiState.pendingConnectUsbPath : null;
        String pendingDisconnect =
                runtimeUiState != null ? runtimeUiState.pendingDisconnectUsbPath : null;
        long now = System.currentTimeMillis();

        float density = getResources().getDisplayMetrics().density;
        int padH = (int) (16 * density);
        int padV = (int) (8 * density);
        int sectionPad = (int) (4 * density);

        for (DeviceRecord device : enumeration.devices) {
            boolean apkPerm = hasApkPermission(usbManager, device.path);
            deviceListContainer.addView(
                    buildDeviceSection(
                            device,
                            apkPerm,
                            mgr,
                            mgrReachable,
                            connectSerialUiEnabled,
                            pendingConnect,
                            pendingDisconnect,
                            now,
                            padH,
                            padV,
                            sectionPad));
        }
    }

    private static boolean hasApkPermission(UsbManager usbManager, String path) {
        for (UsbDevice dev : usbManager.getDeviceList().values()) {
            if (path.equals(dev.getDeviceName())) {
                return usbManager.hasPermission(dev);
            }
        }
        return false;
    }

    private boolean isDeviceSectionExpanded(String usbPath) {
        return Boolean.TRUE.equals(deviceSectionExpanded.get(usbPath));
    }

    private View buildDeviceSection(
            DeviceRecord device,
            boolean apkPermission,
            ManagerStatusIndex mgr,
            boolean mgrReachable,
            boolean connectSerialUiEnabled,
            @Nullable String pendingConnectUsbPath,
            @Nullable String pendingDisconnectUsbPath,
            long nowMs,
            int padH,
            int padV,
            int sectionPad) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(padH, padV, padH, padV);

        ManagerStatusIndex.DeviceRow row = mgr.rowForPath(device.path);
        boolean expanded = isDeviceSectionExpanded(device.path);
        String serialMap = SerialStatusFormatter.headerSerialPortMapping(mgrReachable, row, nowMs);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

        TextView chevron = new TextView(this);
        chevron.setPadding(0, 0, sectionPad, 0);
        chevron.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        chevron.setText(expanded ? "▼" : "▶");
        chevron.setContentDescription(
                getString(expanded ? R.string.device_section_collapse : R.string.device_section_expand));
        final String usbPath = device.path;
        View.OnClickListener toggleExpand =
                v -> {
                    deviceSectionExpanded.put(usbPath, !isDeviceSectionExpanded(usbPath));
                    refreshEnumeration();
                };
        chevron.setOnClickListener(toggleExpand);
        headerRow.addView(chevron);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleLp =
                new LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f);
        titleCol.setLayoutParams(titleLp);
        titleCol.setClickable(true);
        titleCol.setFocusable(true);
        titleCol.setOnClickListener(toggleExpand);

        TextView deviceHeading = new TextView(this);
        deviceHeading.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        deviceHeading.setText(R.string.section_device);
        titleCol.addView(deviceHeading);

        TextView heading = new TextView(this);
        heading.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        heading.setText(device.vidPidHex());
        titleCol.addView(heading);

        if (serialMap != null) {
            TextView mapped = new TextView(this);
            mapped.setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            mapped.setText(getString(R.string.device_serial_mapped, serialMap));
            titleCol.addView(mapped);
        }
        headerRow.addView(titleCol);

        LinearLayout actionCol = new LinearLayout(this);
        actionCol.setOrientation(LinearLayout.VERTICAL);

        if (ConnectSerialPolicy.showDisconnectingLabel(pendingDisconnectUsbPath, device.path)) {
            TextView disconnecting = new TextView(this);
            disconnecting.setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            disconnecting.setText(R.string.serial_disconnecting);
            actionCol.addView(disconnecting);
        } else if (ConnectSerialPolicy.showConnectingLabel(pendingConnectUsbPath, device.path)) {
            TextView connecting = new TextView(this);
            connecting.setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            connecting.setText(R.string.serial_connecting);
            actionCol.addView(connecting);
        } else {
            if (ConnectSerialPolicy.showConnectButton(
                    connectSerialUiEnabled,
                    mgrReachable,
                    pendingConnectUsbPath,
                    pendingDisconnectUsbPath,
                    row,
                    nowMs)) {
                MaterialButton connectBtn = new MaterialButton(this);
                connectBtn.setText(R.string.action_connect_serial_short);
                connectBtn.setOnClickListener(
                        v -> {
                            if (runtimeCoordinator == null) {
                                return;
                            }
                            if (!runtimeCoordinator.requestConnectSerial(usbPath)) {
                                Toast.makeText(
                                                MainActivity.this,
                                                R.string.connect_duplicate,
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        });
                actionCol.addView(connectBtn);
            }
            if (ConnectSerialPolicy.showDisconnectButton(
                    connectSerialUiEnabled,
                    pendingConnectUsbPath,
                    pendingDisconnectUsbPath,
                    row)) {
                MaterialButton disconnectBtn = new MaterialButton(this);
                disconnectBtn.setText(R.string.action_disconnect_serial);
                disconnectBtn.setOnClickListener(
                        v -> {
                            if (runtimeCoordinator == null) {
                                return;
                            }
                            if (!runtimeCoordinator.requestDisconnectSerial(usbPath)) {
                                Toast.makeText(
                                                MainActivity.this,
                                                R.string.disconnect_dispatch_failed,
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        });
                actionCol.addView(disconnectBtn);
            }
        }
        headerRow.addView(actionCol);
        block.addView(headerRow);

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setVisibility(expanded ? View.VISIBLE : View.GONE);

        addBodyLine(details, getString(R.string.label_path, device.path), sectionPad);
        addBodyLine(
                details,
                getString(
                        R.string.label_device_class,
                        device.deviceClass,
                        device.deviceSubclass,
                        device.deviceProtocol),
                sectionPad);

        TextView ifaceTitle = new TextView(this);
        ifaceTitle.setPadding(0, sectionPad * 2, 0, sectionPad);
        ifaceTitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        ifaceTitle.setText(R.string.label_interfaces);
        details.addView(ifaceTitle);

        for (InterfaceRecord iface : device.interfaces) {
            addBodyLine(
                    details,
                    getString(
                            R.string.label_interface,
                            iface.id,
                            iface.interfaceClass,
                            iface.interfaceSubclass,
                            iface.interfaceProtocol),
                    sectionPad);
            for (EndpointRecord ep : iface.endpoints) {
                addBodyLine(
                        details,
                        getString(
                                R.string.label_endpoint,
                                ep.address,
                                ep.direction,
                                ep.transferType,
                                ep.maxPacketSize,
                                ep.attributes),
                        sectionPad + sectionPad);
            }
        }

        TextView serialTitle = new TextView(this);
        serialTitle.setPadding(0, sectionPad * 3, 0, sectionPad);
        serialTitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        serialTitle.setText(R.string.section_serial_status);
        details.addView(serialTitle);

        String stateLabel = SerialStatusFormatter.managerStateLabel(mgrReachable, row);
        if (ConnectSerialPolicy.showConnectedLabel(mgrReachable, row, nowMs)) {
            stateLabel = getString(R.string.serial_connected_exportable);
        }
        addBodyLine(details, getString(R.string.serial_manager_state, stateLabel), sectionPad);
        boolean termuxAuthMayPersist =
                runtimeUiState != null
                        && runtimeUiState.termuxAuthLikelyUntilUnplug.contains(usbPath);
        addBodyLine(
                details,
                getString(
                        R.string.serial_apk_permission,
                        SerialStatusFormatter.apkUsbPermissionLine(
                                apkPermission, mgrReachable, row, termuxAuthMayPersist)),
                sectionPad);
        addBodyLine(
                details,
                getString(
                        R.string.serial_termux_auth,
                        SerialStatusFormatter.termuxAuthLine(
                                mgrReachable, row, termuxAuthMayPersist)),
                sectionPad);
        addBodyLine(
                details,
                getString(R.string.serial_pty, SerialStatusFormatter.ptyDisplay(mgrReachable, row, nowMs)),
                sectionPad);
        String reg = row != null && row.registrationId != null && !row.registrationId.isEmpty()
                ? row.registrationId
                : "—";
        addBodyLine(details, getString(R.string.serial_registration, reg), sectionPad);
        addBodyLine(
                details,
                getString(R.string.serial_bridge, SerialStatusFormatter.bridgeLine(mgrReachable, row)),
                sectionPad);
        if (row != null && row.updatedAt != null && !row.updatedAt.isEmpty()) {
            boolean stale = SerialStatusFormatter.isRowStale(row.updatedAt, nowMs);
            addBodyLine(
                    details,
                    getString(
                            R.string.serial_updated,
                            row.updatedAt,
                            stale ? getString(R.string.serial_stale_badge) : ""),
                    sectionPad);
        }
        if (row != null && row.lastError != null && !row.lastError.isEmpty()) {
            addBodyLine(details, getString(R.string.serial_error, row.lastError), sectionPad);
        }

        block.addView(details);

        View divider = new View(this);
        divider.setLayoutParams(
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (int) (1 * getResources().getDisplayMetrics().density)));
        divider.setBackgroundColor(0x33000000);
        block.addView(divider);

        return block;
    }

    private void addBodyLine(LinearLayout parent, CharSequence text, int topPad) {
        TextView line = new TextView(this);
        line.setPadding(0, topPad, 0, 0);
        line.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        line.setText(text);
        parent.addView(line);
    }

    private void copyJsonToClipboard() {
        if (currentEnumeration == null) {
            Toast.makeText(this, R.string.no_json_to_copy, Toast.LENGTH_SHORT).show();
            return;
        }
        String json = UsbEnumerationJson.toJson(currentEnumeration);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("usb_enumeration", json));
        Toast.makeText(this, R.string.json_copied, Toast.LENGTH_SHORT).show();
    }
}