package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.tb.serialusbmanager.R;
import com.tb.serialusbmanager.runtime.RuntimeConstants;
import com.tb.serialusbmanager.runtime.RuntimeLastState;
import com.tb.serialusbmanager.runtime.RuntimeTransport;
import com.tb.serialusbmanager.runtime.RuntimeUiNotifier;
import com.tb.serialusbmanager.runtime.TermuxApiPackageGate;
import com.tb.serialusbmanager.runtime.TermuxApiPackageRunCommand;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;
import com.tb.serialusbmanager.runtime.TermuxTransportGate;
import com.tb.serialusbmanager.runtime.TermuxTransportPing;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** I4: Termux runtime requests, correlation, and refresh scheduling. */
public final class RuntimeUiCoordinator
        implements RuntimeUiNotifier.Listener,
                TransportCheckRetry.Listener,
                TermuxApiPkgInstallRequest.Listener {

    private static final String TAG = "RuntimeUiCoord";
    private static final String PREFS = "serialusb_runtime_ui";
    private static final String KEY_SETUP_DEFERRED = "setup_deferred";
    private static final long PERIODIC_MS = 20_000L;
    private static final long TRANSPORT_POLL_MS = 400L;

    public interface Host {
        void onRuntimeUiUpdate(RuntimeUiState state);

        void onFirstLaunchInstallOffer();
    }

    public static final class RuntimeUiState {
        public final RuntimeProbeModel probe;
        public final ManagerStatusIndex manager;
        public final RuntimeControlPolicy.InstallUiState installUi;
        public final String transportMessage;
        public final String provisionSummary;
        public final boolean longOpInFlight;
        public final long lastStatusWallMs;
        public final boolean termuxApiPkgInstallInFlight;

        RuntimeUiState(
                RuntimeProbeModel probe,
                ManagerStatusIndex manager,
                RuntimeControlPolicy.InstallUiState installUi,
                String transportMessage,
                String provisionSummary,
                boolean longOpInFlight,
                long lastStatusWallMs,
                boolean termuxApiPkgInstallInFlight) {
            this.probe = probe;
            this.manager = manager;
            this.installUi = installUi;
            this.transportMessage = transportMessage;
            this.provisionSummary = provisionSummary;
            this.longOpInFlight = longOpInFlight;
            this.lastStatusWallMs = lastStatusWallMs;
            this.termuxApiPkgInstallInFlight = termuxApiPkgInstallInFlight;
        }
    }

    private final Context appContext;
    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private RuntimeProbeModel probeModel = RuntimeProbeModel.empty();
    private ManagerStatusIndex managerIndex = ManagerStatusIndex.empty();
    private boolean probeAnswered;
    private boolean transportDispatchOk = true;
    private String transportMessage = "";
    private String provisionSummary = "";
    private boolean longOpInFlight;
    private long lastStatusWallMs;
    private String pendingRequestKind = "";
    private boolean resumed;
    private boolean transportGateCtlInFlight;
    /** User tapped Refresh / Verify / Install — allow periodic ctl status polling. */
    private boolean backgroundCtlEnabled;
    private final Runnable periodicRefresh =
            new Runnable() {
                @Override
                public void run() {
                    if (!resumed) {
                        return;
                    }
                    if (backgroundCtlEnabled
                            && TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
                        requestStatus();
                    }
                    mainHandler.postDelayed(this, PERIODIC_MS);
                }
            };
    private final Runnable transportPoll =
            new Runnable() {
                @Override
                public void run() {
                    RuntimeLastState.Snapshot snap = RuntimeLastState.get();
                    if (snap.transportOutcome == RuntimeLastState.TransportOutcome.PENDING) {
                        mainHandler.postDelayed(this, TRANSPORT_POLL_MS);
                        return;
                    }
                    onRuntimeStateChanged(snap);
                }
            };

    public RuntimeUiCoordinator(Context context, Host host) {
        this.appContext = context.getApplicationContext();
        this.host = host;
    }

    public void onResume() {
        resumed = true;
        RuntimeUiNotifier.setListener(this);
        TransportCheckRetry.setListener(this);
        TermuxApiPkgInstallRequest.setListener(this);
        TermuxTransportGate.setStateListener(this::onTransportGateChanged);
        TermuxApiPackageGate.setStateListener(this::onApiPackageGateChanged);
        transportGateCtlInFlight = false;
        mainHandler.post(periodicRefresh);
        TermuxRuntimePrerequisites.BlockReason reason =
                TermuxRuntimePrerequisites.blockReason(appContext);
        if (reason == TermuxRuntimePrerequisites.BlockReason.FDROID_NOT_INSTALLED
                || reason == TermuxRuntimePrerequisites.BlockReason.TERMUX_NOT_INSTALLED
                || reason == TermuxRuntimePrerequisites.BlockReason.RUN_COMMAND_NOT_GRANTED) {
            TermuxTransportGate.reset();
            transportDispatchOk = false;
            transportMessage = "";
            publish();
            maybeOfferFirstLaunchSetup();
            return;
        }
        TermuxTransportGate.prepareRecheckOnResume();
        TermuxTransportGate.requestProbeIfNeeded(appContext);
        if (!TermuxRuntimePrerequisites.backendSetupComplete(appContext)) {
            transportDispatchOk = false;
            transportMessage = "";
            publish();
            if (!TermuxRuntimePrerequisites.shouldSuppressRunCommandDispatch(appContext)) {
                requestTransportGateConfirm();
            }
            requestApiPackageProbeAuto();
            return;
        }
        publish();
        maybeOfferFirstLaunchSetup();
    }

    private void onTransportGateChanged() {
        if (!resumed) {
            return;
        }
        if (TermuxTransportGate.isReady()) {
            if (TermuxRuntimePrerequisites.backendSetupComplete(appContext)) {
                publish();
                maybeOfferFirstLaunchSetup();
            } else {
                requestApiPackageProbeAuto();
                publish();
            }
            return;
        }
        if (!TermuxRuntimePrerequisites.shouldSuppressRunCommandDispatch(appContext)) {
            requestTransportGateConfirm();
        }
        publish();
    }

    private void onApiPackageGateChanged() {
        if (!resumed) {
            return;
        }
        publish();
    }

    @Override
    public void onTermuxApiPackageProbeRetryRequested() {
        TermuxApiPackageGate.prepareManualRetry();
        dispatchApiPackageProbe();
        publish();
    }

    @Override
    public void onTermuxApiPackageInstallRequested() {
        if (!TermuxRuntimePrerequisites.isTermuxApiAppInstalled(appContext)
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)
                || TermuxApiPackageGate.isInstalled()
                || TermuxApiPackageGate.isInstallInFlight()
                || TermuxApiPackageGate.isCheckInFlight()) {
            return;
        }
        TermuxApiPackageGate.markInstallStarted();
        backgroundCtlEnabled = false;
        provisionSummary = appContext.getString(R.string.backend_setup_pkg_install_progress_message);
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_TERMUX_API_PKG_STATUS;
        if (!TermuxApiPackageRunCommand.dispatchInstall(appContext, rid)) {
            TermuxApiPackageGate.markInstallFailed();
            provisionSummary = "";
            transportMessage = "Termux RUN_COMMAND unavailable";
        }
        publish();
        mainHandler.removeCallbacks(transportPoll);
        mainHandler.post(transportPoll);
    }

    private void requestApiPackageProbeAuto() {
        if (TermuxApiPackageGate.getState() == TermuxApiPackageGate.State.NOT_INSTALLED) {
            return;
        }
        dispatchApiPackageProbe();
    }

    private void dispatchApiPackageProbe() {
        if (!TermuxRuntimePrerequisites.isTermuxApiAppInstalled(appContext)
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)) {
            return;
        }
        if (TermuxApiPackageGate.isInstalled()
                || TermuxApiPackageGate.isCheckInFlight()
                || TermuxApiPackageGate.isInstallInFlight()) {
            return;
        }
        TermuxApiPackageGate.markCheckDispatched();
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_TERMUX_API_PKG_STATUS;
        if (!TermuxApiPackageRunCommand.dispatchProbe(appContext, rid)) {
            TermuxApiPackageGate.onProbeInconclusive();
        } else {
            mainHandler.removeCallbacks(transportPoll);
            mainHandler.post(transportPoll);
        }
    }

    @Override
    public void onTransportCheckRetryRequested() {
        transportGateCtlInFlight = false;
        TermuxTransportGate.requestProbeIfNeeded(appContext);
        requestTransportGateConfirm();
        publish();
    }

    public void onPause() {
        resumed = false;
        RuntimeUiNotifier.setListener(null);
        TransportCheckRetry.setListener(null);
        TermuxApiPkgInstallRequest.setListener(null);
        TermuxTransportGate.setStateListener(null);
        TermuxApiPackageGate.setStateListener(null);
        mainHandler.removeCallbacks(periodicRefresh);
        mainHandler.removeCallbacks(transportPoll);
    }

    public void refreshAll() {
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            publish();
            return;
        }
        backgroundCtlEnabled = true;
        requestProbe();
        requestStatus();
        queryOperationRecord();
    }

    public void requestProbe() {
        dispatchShort("probe", RuntimeConstants.KIND_RUNTIME_RESULT, false);
    }

    /** ctl {@code probe} when PI transport check is inconclusive (no gate required). */
    private void requestTransportGateConfirm() {
        if (TermuxTransportGate.isReady() || transportGateCtlInFlight) {
            return;
        }
        transportGateCtlInFlight = true;
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_TRANSPORT_PING;
        transportDispatchOk = TermuxTransportPing.dispatch(appContext, rid);
        if (!transportDispatchOk) {
            transportGateCtlInFlight = false;
            transportMessage = "Termux RUN_COMMAND unavailable";
            publish();
        } else {
            transportMessage = "";
            mainHandler.removeCallbacks(transportPoll);
            mainHandler.post(transportPoll);
        }
    }

    public void requestStatus() {
        dispatchShort("status", RuntimeConstants.KIND_MANAGER_STATUS);
    }

    public void requestVerify() {
        backgroundCtlEnabled = true;
        dispatchShort("verify", RuntimeConstants.KIND_RUNTIME_RESULT);
    }

    public boolean requestInstall() {
        backgroundCtlEnabled = true;
        return dispatchLong("install");
    }

    public boolean requestRepair() {
        backgroundCtlEnabled = true;
        return dispatchLong("repair");
    }

    public void requestStartManager() {
        backgroundCtlEnabled = true;
        dispatchShort("start_manager", RuntimeConstants.KIND_RUNTIME_RESULT);
    }

    public void queryOperationRecord() {
        dispatchShort("operation_record", RuntimeConstants.KIND_OPERATION_RECORD);
    }

    private void dispatchShort(String op, String expectedKind) {
        dispatchShort(op, expectedKind, false);
    }

    private void dispatchShort(String op, String expectedKind, boolean forTransportGateOnly) {
        boolean allowed =
                forTransportGateOnly
                        ? !TermuxRuntimePrerequisites.shouldSuppressRunCommandDispatch(appContext)
                        : TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext);
        if (!allowed) {
            transportDispatchOk = false;
            transportMessage = "";
            publish();
            return;
        }
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = expectedKind;
        transportDispatchOk = RuntimeTransport.dispatchShortCtl(appContext, rid, op);
        if (!transportDispatchOk) {
            if (forTransportGateOnly) {
                transportGateCtlInFlight = false;
            }
            transportMessage = "Termux RUN_COMMAND unavailable";
            publish();
        } else {
            transportMessage = "";
            mainHandler.removeCallbacks(transportPoll);
            mainHandler.post(transportPoll);
        }
    }

    private boolean dispatchLong(String op) {
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            transportDispatchOk = false;
            transportMessage = "";
            publish();
            return false;
        }
        if (longOpInFlight) {
            return false;
        }
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_RUNTIME_RESULT;
        transportDispatchOk = RuntimeTransport.dispatchLongCtl(appContext, rid, op);
        if (!transportDispatchOk) {
            transportMessage = "Termux RUN_COMMAND unavailable";
            publish();
            return false;
        }
        longOpInFlight = true;
        provisionSummary = op + " dispatched…";
        transportMessage = "";
        publish();
        return true;
    }

    @Override
    public void onRuntimeStateChanged(RuntimeLastState.Snapshot snapshot) {
        if (snapshot.transportOutcome == RuntimeLastState.TransportOutcome.TIMEOUT_UNKNOWN) {
            transportGateCtlInFlight = false;
            if (RuntimeConstants.KIND_TERMUX_API_PKG_STATUS.equals(pendingRequestKind)) {
                if (TermuxApiPackageGate.isInstallInFlight()) {
                    TermuxApiPackageGate.markInstallFailed();
                    transportMessage = appContext.getString(R.string.backend_setup_pkg_install_failed);
                } else {
                    TermuxApiPackageGate.onProbeInconclusive();
                }
                provisionSummary = "";
            }
            transportMessage = "Status request timeout (transport unknown)";
            publish();
            return;
        }
        if (snapshot.transportOutcome != RuntimeLastState.TransportOutcome.RECEIVED) {
            return;
        }
        if (RuntimeConstants.KIND_TRANSPORT_PING.equals(snapshot.kind) && snapshot.ok) {
            TermuxTransportGate.markReadyFromSuccessfulRunCommand();
            transportGateCtlInFlight = false;
            transportMessage = "";
            requestApiPackageProbeAuto();
            publish();
            return;
        }
        if (RuntimeConstants.KIND_TERMUX_API_PKG_STATUS.equals(snapshot.kind)) {
            handleApiPackageStatusSnapshot(snapshot);
            return;
        }
        if (!TermuxTransportGate.isReady() && snapshot.ok) {
            TermuxTransportGate.markReadyFromSuccessfulRunCommand();
            transportGateCtlInFlight = false;
        }
        try {
            if (RuntimeConstants.KIND_MANAGER_STATUS.equals(snapshot.kind) && snapshot.ok
                    && snapshot.resultJson != null) {
                JSONObject result = new JSONObject(snapshot.resultJson);
                managerIndex = ManagerStatusIndex.parseStatusResult(result);
                lastStatusWallMs = System.currentTimeMillis();
                transportMessage = "";
            } else if (RuntimeConstants.KIND_RUNTIME_RESULT.equals(snapshot.kind)
                    && snapshot.resultJson != null) {
                JSONObject result = new JSONObject(snapshot.resultJson);
                if (result.has("probe")) {
                    probeModel = RuntimeProbeModel.parse(result.optJSONObject("probe"));
                    probeAnswered = true;
                } else if (result.optJSONObject("availability") != null) {
                    probeModel = RuntimeProbeModel.parse(result);
                    probeAnswered = true;
                }
                if (snapshot.ok) {
                    transportMessage = "";
                    if (result.optJSONObject("availability") == null
                            && !result.has("probe")
                            && TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
                        requestProbe();
                        requestStatus();
                    }
                } else if (snapshot.errorCode != null) {
                    transportMessage = snapshot.errorCode;
                }
            } else if (RuntimeConstants.KIND_OPERATION_RECORD.equals(snapshot.kind)
                    && snapshot.resultJson != null) {
                JSONObject wrapper = new JSONObject(snapshot.resultJson);
                JSONObject opRec = wrapper.optJSONObject("op_record");
                if (opRec != null) {
                    String st = opRec.optString("state", "");
                    longOpInFlight = RuntimeControlPolicy.longOpInFlight(st);
                    provisionSummary = formatOpRecord(opRec);
                    if (("succeeded".equals(st) || "failed".equals(st))
                            && TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
                        requestProbe();
                    }
                }
            } else if (!snapshot.ok && snapshot.errorCode != null) {
                if (RuntimeConstants.KIND_MANAGER_STATUS.equals(snapshot.kind)) {
                    transportMessage = "Manager unreachable";
                    managerIndex = ManagerStatusIndex.empty();
                } else {
                    transportMessage = snapshot.errorCode;
                }
            }
        } catch (JSONException e) {
            Log.w(TAG, "parse snapshot", e);
        }
        publish();
    }

    private void handleApiPackageStatusSnapshot(RuntimeLastState.Snapshot snapshot) {
        boolean installing = TermuxApiPackageGate.isInstallInFlight();
        boolean installed = false;
        if (snapshot.ok && snapshot.resultJson != null) {
            try {
                JSONObject result = new JSONObject(snapshot.resultJson);
                installed = result.optBoolean("installed", false);
            } catch (JSONException e) {
                Log.w(TAG, "termux_api_pkg_status parse", e);
            }
        }
        if (snapshot.ok) {
            if (installing) {
                TermuxApiPackageGate.markInstallFinished(installed);
                provisionSummary = "";
                transportMessage =
                        installed
                                ? ""
                                : appContext.getString(R.string.backend_setup_pkg_install_failed);
            } else {
                TermuxApiPackageGate.onProbeResult(installed);
                transportMessage = "";
                if (!installed) {
                    provisionSummary = "";
                }
            }
        } else if (installing) {
            TermuxApiPackageGate.markInstallFailed();
            provisionSummary = "";
            transportMessage =
                    snapshot.errorCode != null
                            ? snapshot.errorCode
                            : appContext.getString(R.string.backend_setup_pkg_install_failed);
        } else {
            TermuxApiPackageGate.onProbeInconclusive();
            transportMessage = snapshot.errorCode != null ? snapshot.errorCode : "";
        }
        publish();
    }

    private static String formatOpRecord(JSONObject opRec) {
        String op = opRec.optString("op", "");
        String state = opRec.optString("state", "");
        return "Provisioning: " + op + " — " + state;
    }

    private void publish() {
        RuntimeControlPolicy.InstallUiState install =
                RuntimeControlPolicy.installState(
                        transportDispatchOk,
                        probeAnswered,
                        probeModel.installationValid,
                        probeModel.manifestPresent);
        if (!transportDispatchOk) {
            install = RuntimeControlPolicy.InstallUiState.TRANSPORT_UNAVAILABLE;
        }
        RuntimeUiState state =
                new RuntimeUiState(
                        probeModel,
                        managerIndex,
                        install,
                        transportMessage,
                        provisionSummary,
                        longOpInFlight,
                        lastStatusWallMs,
                        TermuxApiPackageGate.isInstallInFlight());
        mainHandler.post(() -> host.onRuntimeUiUpdate(state));
    }

    private void maybeOfferFirstLaunchSetup() {
        SharedPreferences p = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(KEY_SETUP_DEFERRED, false)) {
            return;
        }
        mainHandler.postDelayed(
                () -> {
                    if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
                        return;
                    }
                    if (probeAnswered
                            && !probeModel.installationValid
                            && !probeModel.manifestPresent) {
                        host.onFirstLaunchInstallOffer();
                    }
                },
                2500L);
    }

    public void markSetupDeferred() {
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SETUP_DEFERRED, true)
                .apply();
    }
}