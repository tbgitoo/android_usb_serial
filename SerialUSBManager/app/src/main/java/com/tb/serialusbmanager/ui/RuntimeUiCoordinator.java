package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.tb.serialusbmanager.R;
import com.tb.serialusbmanager.bootstrap.I1BootstrapNotifier;
import com.tb.serialusbmanager.bootstrap.I1LastEvents;
import com.tb.serialusbmanager.bootstrap.I1PendingRequests;
import com.tb.serialusbmanager.bootstrap.RuntimectlBootstrapTransport;
import com.tb.serialusbmanager.runtime.RuntimeConstants;
import com.tb.serialusbmanager.runtime.RuntimeCtlPresenceGate;
import com.tb.serialusbmanager.runtime.RuntimeCtlPresenceRunCommand;
import com.tb.serialusbmanager.transport.UsbMetadataTransportGate;
import com.tb.serialusbmanager.runtime.RuntimeLastState;
import com.tb.serialusbmanager.runtime.RuntimeTransport;
import com.tb.serialusbmanager.runtime.RuntimeUiNotifier;
import com.tb.serialusbmanager.runtime.TermuxApiPackageGate;
import com.tb.serialusbmanager.runtime.TermuxApiPackageRunCommand;
import com.tb.serialusbmanager.runtime.TermuxBuildDepsGate;
import com.tb.serialusbmanager.runtime.TermuxBuildDepsRunCommand;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;
import com.tb.serialusbmanager.runtime.TermuxTransportGate;
import com.tb.serialusbmanager.runtime.TermuxTransportPing;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** I4: Termux runtime requests, correlation, and refresh scheduling. */
public final class RuntimeUiCoordinator
        implements RuntimeUiNotifier.Listener,
                TransportCheckRetry.Listener,
                TermuxApiPkgInstallRequest.Listener,
                TermuxBuildDepsInstallRequest.Listener,
                AutomatedBackendSetupRequest.Listener,
                I1BootstrapNotifier.Listener {

    private static final String TAG = "RuntimeUiCoord";
    private static final String PREFS = "serialusb_runtime_ui";
    private static final String KEY_SETUP_DEFERRED = "setup_deferred";
    private static final String KEY_PENDING_BOOTSTRAP_RID = "pending_bootstrap_request_id";
    private static final String KEY_PENDING_LONG_OP = "pending_long_op";
    private static final long TRANSPORT_POLL_MS = 400L;
    private static final long BOOTSTRAP_TIMEOUT_MS = 90_000L;
    private static final long LONG_OP_POLL_MS = 4_000L;
    /** Coalesce attach/detach into one ctl {@code status} (§4.7 / I5-8). */
    private static final long USB_STATUS_DEBOUNCE_MS = 400L;
    private static final long CONNECT_STATUS_POLL_MS = 600L;
    private static final int CONNECT_STATUS_POLL_MAX = 200;
    private static final long DISCONNECT_STATUS_POLL_MS = 400L;
    private static final int DISCONNECT_STATUS_POLL_MAX = 40;

    public interface Host {
        void onRuntimeUiUpdate(RuntimeUiState state);

        void onFirstLaunchInstallOffer();

        void showRuntimeInfoDialog(CharSequence body);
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
        public final boolean nativeUsbInstallInProgress;
        public final boolean termuxBuildDepsInstallInFlight;
        public final boolean automatedBackendSetupInProgress;
        public final boolean updateAvailable;
        /** usb_path with user-initiated connect in progress (I5). */
        public final @Nullable String pendingConnectUsbPath;
        public final @Nullable String pendingDisconnectUsbPath;
        /** I5: Connect button + ctl {@code connect_serial} when install valid and manager status is live. */
        public final boolean connectSerialUiEnabled;
        /**
         * {@code usb_path} values that reached Termux USB auth this cable attach (hint until unplug).
         */
        public final Set<String> termuxAuthLikelyUntilUnplug;
        /** Latest ctl {@code status} + probe: stale PING after failed status must not read as up. */
        public final boolean managerOperational;
        /** After {@code start_manager} until {@code status} confirms or fails. */
        public final boolean managerStartAwaitingStatus;
        /** After user {@code stop_manager} until ctl result arrives. */
        public final boolean managerStopInProgress;

        RuntimeUiState(
                RuntimeProbeModel probe,
                ManagerStatusIndex manager,
                RuntimeControlPolicy.InstallUiState installUi,
                String transportMessage,
                String provisionSummary,
                boolean longOpInFlight,
                long lastStatusWallMs,
                boolean termuxApiPkgInstallInFlight,
                boolean nativeUsbInstallInProgress,
                boolean termuxBuildDepsInstallInFlight,
                boolean automatedBackendSetupInProgress,
                boolean updateAvailable,
                @Nullable String pendingConnectUsbPath,
                @Nullable String pendingDisconnectUsbPath,
                boolean connectSerialUiEnabled,
                Set<String> termuxAuthLikelyUntilUnplug,
                boolean managerOperational,
                boolean managerStartAwaitingStatus,
                boolean managerStopInProgress) {
            this.probe = probe;
            this.manager = manager;
            this.installUi = installUi;
            this.transportMessage = transportMessage;
            this.provisionSummary = provisionSummary;
            this.longOpInFlight = longOpInFlight;
            this.lastStatusWallMs = lastStatusWallMs;
            this.termuxApiPkgInstallInFlight = termuxApiPkgInstallInFlight;
            this.nativeUsbInstallInProgress = nativeUsbInstallInProgress;
            this.termuxBuildDepsInstallInFlight = termuxBuildDepsInstallInFlight;
            this.automatedBackendSetupInProgress = automatedBackendSetupInProgress;
            this.updateAvailable = updateAvailable;
            this.pendingConnectUsbPath = pendingConnectUsbPath;
            this.pendingDisconnectUsbPath = pendingDisconnectUsbPath;
            this.connectSerialUiEnabled = connectSerialUiEnabled;
            this.termuxAuthLikelyUntilUnplug = termuxAuthLikelyUntilUnplug;
            this.managerOperational = managerOperational;
            this.managerStartAwaitingStatus = managerStartAwaitingStatus;
            this.managerStopInProgress = managerStopInProgress;
        }
    }

    private final Context appContext;
    private final Host host;
  /** Only this coordinator may schedule ctl/UI work (prevents orphaned runnables after rotation). */
    private static volatile @Nullable RuntimeUiCoordinator foregroundCoordinator;

    private @Nullable ArduinoUiCoordinator arduinoDelegate;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private RuntimeProbeModel probeModel = RuntimeProbeModel.empty();
    private ManagerStatusIndex managerIndex = ManagerStatusIndex.empty();
    private boolean probeAnswered;
    private boolean transportDispatchOk = true;
    private String transportMessage = "";
    private String provisionSummary = "";
    private boolean longOpInFlight;
    private long lastStatusWallMs;
    /** Set when the latest {@code manager_status} ctl op failed (PING in probe may be stale). */
    private boolean lastManagerStatusFailed;
    private boolean managerStatusCtlInFlight;
    /** One {@code start_manager} dispatch from USB attach until all devices unplugged. */
    private boolean autoStartManagerForUsbSession;
    private boolean pendingStartManagerDispatch;
    private boolean pendingStopManagerDispatch;
    private Set<String> lastForegroundUsbPaths = Collections.emptySet();
    private boolean managerStartAwaitingStatus;
    private boolean managerStopInProgress;
    private String pendingRequestKind = "";
    private boolean resumed;
    private boolean transportGateCtlInFlight;
    /** One ctl {@code probe} per process when backend is ready (not periodic status). */
    private boolean initialProbeDispatched;
    private boolean pendingInfoDialog;
    private String lastProbeJson = "";
    private @Nullable String pendingLongOpOp;
    private @Nullable String pendingBootstrapRequestId;
    private boolean nativeInstallUiActive;
    private boolean automatedSetupActive;
    private boolean automatedSetupIncludeNative;
    private final ArrayList<String> buildDepsPendingPkgs = new ArrayList<>();
    private int buildDepsInstallTotal;
    private @Nullable String pendingConnectUsbPath;
    private boolean connectProvisionObservedInFlight;
    private long pendingConnectStartedMs;
    private int connectStatusPollCount;
    private static final long CONNECT_STUCK_CANDIDATE_MS = 5000L;
    private @Nullable String pendingDisconnectUsbPath;
    private int disconnectStatusPollCount;
    /** True until Termux acks {@code connect_serial} LIST_PORTS (avoid parallel {@code status} drain). */
    private boolean connectSerialAwaitingAck;
    /** Termux USB grant may survive user Disconnect until physical unplug (APK hint only). */
    private final HashSet<String> termuxAuthLikelyUntilUnplug = new HashSet<>();
    private final Runnable connectStatusPoll =
            new Runnable() {
                @Override
                public void run() {
                    if (!ownsForegroundUi()
                            || pendingConnectUsbPath == null
                            || connectSerialAwaitingAck) {
                        return;
                    }
                    connectStatusPollCount++;
                    if (connectStatusPollCount > CONNECT_STATUS_POLL_MAX) {
                        clearPendingConnect();
                        publish();
                        return;
                    }
                    requestStatus();
                    if (ownsForegroundUi() && pendingConnectUsbPath != null) {
                        mainHandler.postDelayed(this, CONNECT_STATUS_POLL_MS);
                    }
                }
            };
    private final Runnable disconnectStatusPoll =
            new Runnable() {
                @Override
                public void run() {
                    if (!ownsForegroundUi() || pendingDisconnectUsbPath == null) {
                        return;
                    }
                    disconnectStatusPollCount++;
                    if (disconnectStatusPollCount > DISCONNECT_STATUS_POLL_MAX) {
                        clearPendingDisconnect();
                        publish();
                        return;
                    }
                    requestStatus();
                    if (ownsForegroundUi() && pendingDisconnectUsbPath != null) {
                        mainHandler.postDelayed(this, DISCONNECT_STATUS_POLL_MS);
                    }
                }
            };
    private final Runnable longOpPoll =
            new Runnable() {
                @Override
                public void run() {
                    if (!ownsForegroundUi() || !longOpInFlight) {
                        return;
                    }
                    queryOperationRecord();
                    if (ownsForegroundUi() && longOpInFlight) {
                        mainHandler.postDelayed(this, LONG_OP_POLL_MS);
                    }
                }
            };
    private final Runnable bootstrapTimeoutWatch =
            new Runnable() {
                @Override
                public void run() {
                    if (pendingBootstrapRequestId == null) {
                        return;
                    }
                    pendingBootstrapRequestId = null;
                    pendingLongOpOp = null;
                    if (automatedSetupActive) {
                        finishAutomatedSetupFailure(
                                appContext.getString(R.string.native_install_bootstrap_timeout));
                    } else {
                        abortNativeInstallUi(
                                appContext.getString(R.string.native_install_bootstrap_timeout));
                    }
                }
            };
    private final Runnable usbStatusDebounce =
            new Runnable() {
                @Override
                public void run() {
                    dispatchManagerStatusIfRuntimeReady();
                }
            };
    private final Runnable transportPoll =
            new Runnable() {
                @Override
                public void run() {
                    if (!ownsForegroundUi() && !nativeInstallUiActive()) {
                        return;
                    }
                    RuntimeLastState.Snapshot snap = RuntimeLastState.get();
                    if (snap.transportOutcome == RuntimeLastState.TransportOutcome.PENDING) {
                        if (ownsForegroundUi() || nativeInstallUiActive()) {
                            mainHandler.postDelayed(this, TRANSPORT_POLL_MS);
                        }
                        return;
                    }
                    onRuntimeStateChanged(snap);
                }
            };

    public RuntimeUiCoordinator(Context context, Host host) {
        this.appContext = context.getApplicationContext();
        this.host = host;
        RuntimeCtlPresenceGate.attach(this.appContext);
    }

    public void setArduinoDelegate(@Nullable ArduinoUiCoordinator delegate) {
        this.arduinoDelegate = delegate;
    }

    private boolean ownsForegroundUi() {
        return resumed && foregroundCoordinator == this;
    }

    private void cancelAllMainHandlerWork() {
        mainHandler.removeCallbacks(transportPoll);
        mainHandler.removeCallbacks(longOpPoll);
        mainHandler.removeCallbacks(bootstrapTimeoutWatch);
        mainHandler.removeCallbacks(usbStatusDebounce);
        mainHandler.removeCallbacks(connectStatusPoll);
        mainHandler.removeCallbacks(disconnectStatusPoll);
    }

    private void clearPendingConnect() {
        connectSerialAwaitingAck = false;
        pendingConnectUsbPath = null;
        connectProvisionObservedInFlight = false;
        pendingConnectStartedMs = 0L;
        connectStatusPollCount = 0;
        mainHandler.removeCallbacks(connectStatusPoll);
    }

    private void clearPendingDisconnect() {
        pendingDisconnectUsbPath = null;
        disconnectStatusPollCount = 0;
        mainHandler.removeCallbacks(disconnectStatusPoll);
    }

    private void updateTermuxAuthRetentionHints() {
        if (!managerIndex.managerReachable) {
            return;
        }
        for (ManagerStatusIndex.DeviceRow row : managerIndex.byPath.values()) {
            String state = row.state;
            if ("authorization_pending".equals(state)
                    || "bridge_starting".equals(state)
                    || "pty_active".equals(state)) {
                termuxAuthLikelyUntilUnplug.add(row.usbPath);
            } else if ("authorization_denied".equals(state)) {
                termuxAuthLikelyUntilUnplug.remove(row.usbPath);
            }
        }
    }

    private void evaluateConnectProgress() {
        if (pendingConnectUsbPath == null) {
            return;
        }
        if (!connectSerialAwaitingAck && !managerIndex.managerReachable) {
            clearPendingConnect();
            transportMessage = "Manager unreachable during connect";
            return;
        }
        long now = System.currentTimeMillis();
        ManagerStatusIndex.DeviceRow row = managerIndex.rowForPath(pendingConnectUsbPath);
        if (ConnectSerialPolicy.isExportablePtyConnected(
                managerIndex.managerReachable, row, now)) {
            clearPendingConnect();
            return;
        }
        if (ConnectSerialPolicy.hasActivePtySession(row)) {
            clearPendingConnect();
            return;
        }
        if (ConnectSerialPolicy.isConnectPollTerminal(row)) {
            clearPendingConnect();
            return;
        }
        if (ConnectSerialPolicy.isConnectProvisionInFlight(row)) {
            connectProvisionObservedInFlight = true;
            return;
        }
        if (connectProvisionObservedInFlight
                && row != null
                && "candidate".equals(row.state)) {
            clearPendingConnect();
            return;
        }
        if (!connectProvisionObservedInFlight
                && pendingConnectStartedMs > 0
                && now - pendingConnectStartedMs >= CONNECT_STUCK_CANDIDATE_MS
                && ConnectSerialPolicy.mayInitiateConnect(row)) {
            clearPendingConnect();
        }
    }

    private void evaluateDisconnectProgress() {
        if (pendingDisconnectUsbPath == null) {
            return;
        }
        ManagerStatusIndex.DeviceRow row = managerIndex.rowForPath(pendingDisconnectUsbPath);
        if (row == null) {
            clearPendingDisconnect();
            return;
        }
        if ("candidate".equals(row.state)) {
            clearPendingDisconnect();
            return;
        }
        if (!"pty_active".equals(row.state)
                && !"bridge_starting".equals(row.state)
                && !"authorization_pending".equals(row.state)) {
            clearPendingDisconnect();
        }
    }

    private void scheduleDisconnectStatusPoll() {
        if (pendingDisconnectUsbPath == null || !ownsForegroundUi()) {
            return;
        }
        mainHandler.removeCallbacks(disconnectStatusPoll);
        mainHandler.postDelayed(disconnectStatusPoll, DISCONNECT_STATUS_POLL_MS);
    }

    private void scheduleConnectStatusPoll() {
        if (pendingConnectUsbPath == null || !ownsForegroundUi()) {
            return;
        }
        mainHandler.removeCallbacks(connectStatusPoll);
        mainHandler.postDelayed(connectStatusPoll, CONNECT_STATUS_POLL_MS);
    }

    /**
     * I5: user-initiated targeted provision for one {@code candidate} {@code usb_path}.
     *
     * @return false if dispatch rejected (duplicate, policy, or transport).
     */
    public boolean requestConnectSerial(String usbPath) {
        if (usbPath == null || !usbPath.startsWith("/dev/bus/usb/")) {
            return false;
        }
        if (pendingConnectUsbPath != null || pendingDisconnectUsbPath != null) {
            return false;
        }
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            transportMessage = appContext.getString(R.string.runtime_ctl_missing_on_device);
            publish();
            return false;
        }
        ManagerStatusIndex.DeviceRow row = managerIndex.rowForPath(usbPath);
        if (row == null
                || !ConnectSerialPolicy.mayInitiateConnect(row)
                || !managerIndex.managerReachable) {
            return false;
        }
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_CONNECT_SERIAL;
        pendingConnectUsbPath = usbPath;
        connectProvisionObservedInFlight = false;
        pendingConnectStartedMs = System.currentTimeMillis();
        connectStatusPollCount = 0;
        connectSerialAwaitingAck = true;
        transportDispatchOk = RuntimeTransport.dispatchConnectSerial(appContext, rid, usbPath);
        if (!transportDispatchOk) {
            clearPendingConnect();
            transportMessage = appContext.getString(R.string.connect_dispatch_failed);
            publish();
            return false;
        }
        transportMessage = "";
        mainHandler.removeCallbacks(transportPoll);
        mainHandler.post(transportPoll);
        publish();
        return true;
    }

    /**
     * I5: stop bridge / launcher for {@code usb_path} ({@code DISCONNECT_SERIAL}).
     *
     * @return false if dispatch rejected.
     */
    public boolean requestDisconnectSerial(String usbPath) {
        if (usbPath == null || !usbPath.startsWith("/dev/bus/usb/")) {
            return false;
        }
        if (pendingDisconnectUsbPath != null) {
            return false;
        }
        if (pendingConnectUsbPath != null && !usbPath.equals(pendingConnectUsbPath)) {
            return false;
        }
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            transportMessage = appContext.getString(R.string.runtime_ctl_missing_on_device);
            publish();
            return false;
        }
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_DISCONNECT_SERIAL;
        if (usbPath.equals(pendingConnectUsbPath)) {
            clearPendingConnect();
        }
        pendingDisconnectUsbPath = usbPath;
        disconnectStatusPollCount = 0;
        if (!RuntimeTransport.dispatchDisconnectSerial(appContext, rid, usbPath)) {
            clearPendingDisconnect();
            transportMessage = appContext.getString(R.string.disconnect_dispatch_failed);
            publish();
            return false;
        }
        transportMessage = "";
        scheduleDisconnectStatusPoll();
        requestStatus();
        mainHandler.removeCallbacks(transportPoll);
        mainHandler.post(transportPoll);
        publish();
        return true;
    }

    public void onResume() {
        resumed = true;
        foregroundCoordinator = this;
        UsbMetadataTransportGate.setForegroundActive(true);
        UsbMetadataTransportGate.setNativeInstallSessionActive(nativeInstallUiActive());
        RuntimeUiNotifier.setListener(this);
        if (pendingConnectUsbPath != null && TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            requestStatus();
            scheduleConnectStatusPoll();
        }
        if (pendingDisconnectUsbPath != null && TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            requestStatus();
            scheduleDisconnectStatusPoll();
        }
        I1BootstrapNotifier.setListener(this);
        TransportCheckRetry.setListener(this);
        TermuxApiPkgInstallRequest.setListener(this);
        TermuxBuildDepsInstallRequest.setListener(this);
        AutomatedBackendSetupRequest.setListener(this);
        TermuxTransportGate.setStateListener(this::onTransportGateChanged);
        TermuxApiPackageGate.setStateListener(this::onApiPackageGateChanged);
        TermuxBuildDepsGate.setStateListener(this::onBuildDepsGateChanged);
        RuntimeCtlPresenceGate.setStateListener(this::onRuntimeCtlPresenceGateChanged);
        transportGateCtlInFlight = false;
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
            transportMessage = "";
            publish();
            if (!TermuxRuntimePrerequisites.shouldSuppressRunCommandDispatch(appContext)) {
                requestTransportGateConfirm();
            }
            requestApiPackageProbeAuto();
            requestBuildDepsProbeAuto();
            return;
        }
        reconcileAfterBackendSetupComplete();
        reconcileNativeInstallAfterResume();
        requestManagerStatusWhenInstallReady();
        publish();
        maybeOfferFirstLaunchSetup();
    }

    private void reconcileAfterBackendSetupComplete() {
        transportMessage = "";
        if (TermuxRuntimePrerequisites.maySendRunCommandToTermux(appContext)
                && TermuxTransportGate.isReady()) {
            transportDispatchOk = true;
        }
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            return;
        }
        if (!RuntimeCtlPresenceGate.isPresent()
                && !RuntimeCtlPresenceGate.isCheckInFlight()) {
            dispatchRuntimeCtlPresenceProbe();
        } else {
            scheduleInitialProbeOnceIfNeeded();
        }
    }

    private void scheduleInitialProbeOnceIfNeeded() {
        if (probeAnswered || initialProbeDispatched) {
            return;
        }
        if (!ownsForegroundUi() && !nativeInstallUiActive() && !automatedSetupActive) {
            return;
        }
        if (!TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext)) {
            return;
        }
        initialProbeDispatched = true;
        mainHandler.post(this::requestProbe);
    }

    private void onRuntimeCtlPresenceGateChanged() {
        if (!resumed) {
            return;
        }
        if (RuntimeCtlPresenceGate.isAbsent()) {
            noteRuntimeAbsentOnDevice();
        } else if (RuntimeCtlPresenceGate.isPresent()) {
            scheduleInitialProbeOnceIfNeeded();
            maybeAutoStartManagerOnUsbAttach();
        }
        publish();
    }

    private void noteRuntimeAbsentOnDevice() {
        probeAnswered = true;
        probeModel = RuntimeProbeModel.empty();
        transportMessage = "";
    }

    private void requestRuntimeCtlPresenceProbeAuto() {
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            return;
        }
        if (RuntimeCtlPresenceGate.isPresent()
                || RuntimeCtlPresenceGate.isCheckInFlight()) {
            return;
        }
        dispatchRuntimeCtlPresenceProbe();
    }

    private void dispatchRuntimeCtlPresenceProbe() {
        if (!ownsForegroundUi() && !nativeInstallUiActive() && !automatedSetupActive) {
            return;
        }
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            return;
        }
        RuntimeCtlPresenceGate.markCheckDispatched();
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_RUNTIME_CTL_PRESENCE;
        if (!RuntimeCtlPresenceRunCommand.dispatchProbe(appContext, rid)) {
            RuntimeCtlPresenceGate.onProbeInconclusive();
        } else {
            mainHandler.removeCallbacks(transportPoll);
            mainHandler.post(transportPoll);
        }
    }

    private void onTransportGateChanged() {
        if (!resumed) {
            return;
        }
        if (TermuxTransportGate.isReady()) {
            transportDispatchOk = true;
            transportMessage = "";
            if (TermuxRuntimePrerequisites.backendSetupComplete(appContext)) {
                reconcileAfterBackendSetupComplete();
                publish();
                maybeOfferFirstLaunchSetup();
            } else {
                requestApiPackageProbeAuto();
                requestBuildDepsProbeAuto();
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
        if (TermuxApiPackageGate.isInstalled()) {
            requestBuildDepsProbeAuto();
        }
        if (TermuxRuntimePrerequisites.backendSetupComplete(appContext)) {
            reconcileAfterBackendSetupComplete();
        }
        publish();
    }

    private void onBuildDepsGateChanged() {
        if (!resumed) {
            return;
        }
        if (TermuxRuntimePrerequisites.backendSetupComplete(appContext)) {
            reconcileAfterBackendSetupComplete();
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
        if (automatedSetupActive
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)
                || TermuxApiPackageGate.isInstalled()
                || TermuxApiPackageGate.isInstallInFlight()
                || TermuxApiPackageGate.isCheckInFlight()) {
            return;
        }
        provisionSummary =
                appContext.getString(R.string.backend_setup_pkg_install_progress_message);
        transportMessage = "";
        dispatchApiPackageInstallInternal();
    }

    private void dispatchApiPackageInstallInternal() {
        if (!TermuxRuntimePrerequisites.isTermuxApiAppInstalled(appContext)
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)
                || TermuxApiPackageGate.isInstalled()
                || TermuxApiPackageGate.isInstallInFlight()
                || TermuxApiPackageGate.isCheckInFlight()) {
            return;
        }
        TermuxApiPackageGate.markInstallStarted();
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_TERMUX_API_PKG_STATUS;
        if (!TermuxApiPackageRunCommand.dispatchInstall(appContext, rid)) {
            TermuxApiPackageGate.markInstallFailed();
            if (automatedSetupActive) {
                finishAutomatedSetupFailure("Termux RUN_COMMAND unavailable");
            } else {
                provisionSummary = "";
                transportMessage = "Termux RUN_COMMAND unavailable";
                publish();
            }
            return;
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
    public void onTermuxBuildDepsProbeRetryRequested() {
        TermuxBuildDepsGate.prepareManualRetry();
        dispatchBuildDepsProbe();
        publish();
    }

    @Override
    public void onTermuxBuildDepsInstallRequested() {
        startAutomatedBackendSetup(true);
    }

    private void dispatchBuildDepsInstallInternal() {
        if (!TermuxApiPackageGate.isInstalled()
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)
                || TermuxBuildDepsGate.isInstalled()
                || TermuxBuildDepsGate.isInstallInFlight()
                || TermuxBuildDepsGate.isCheckInFlight()) {
            return;
        }
        buildDepsPendingPkgs.clear();
        buildDepsPendingPkgs.addAll(Arrays.asList(TermuxBuildDepsGate.REQUIRED_PKG_NAMES));
        buildDepsInstallTotal = buildDepsPendingPkgs.size();
        TermuxBuildDepsGate.markInstallStarted();
        dispatchNextBuildDepsPackage();
    }

    private void clearBuildDepsInstallSequence() {
        buildDepsPendingPkgs.clear();
        buildDepsInstallTotal = 0;
    }

    private void setBuildDepsPackageProgress(String pkgName, int indexOneBased) {
        int total =
                buildDepsInstallTotal > 0
                        ? buildDepsInstallTotal
                        : TermuxBuildDepsGate.REQUIRED_PKG_NAMES.length;
        int templateRes = buildDepsPackageProgressStringRes(pkgName);
        provisionSummary = appContext.getString(templateRes, pkgName, indexOneBased, total);
        publish();
    }

    private static int buildDepsPackageProgressStringRes(String pkgName) {
        if ("git".equals(pkgName) || "make".equals(pkgName)) {
            return R.string.backend_setup_progress_step_build_pkg_fast;
        }
        if ("clang".equals(pkgName) || "libusb".equals(pkgName)) {
            return R.string.backend_setup_progress_step_build_pkg_medium;
        }
        if ("pkg-config".equals(pkgName)) {
            return R.string.backend_setup_progress_step_build_pkg_slow;
        }
        return R.string.backend_setup_progress_step_build_pkg_medium;
    }

    private void dispatchNextBuildDepsPackage() {
        if (!TermuxBuildDepsGate.isInstallInFlight()) {
            clearBuildDepsInstallSequence();
            return;
        }
        if (buildDepsPendingPkgs.isEmpty()) {
            setBuildDepsVerifyProgress();
            String rid = UUID.randomUUID().toString();
            pendingRequestKind = RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS;
            if (!TermuxBuildDepsRunCommand.dispatchProbe(appContext, rid)) {
                TermuxBuildDepsGate.markInstallFailed();
                clearBuildDepsInstallSequence();
                if (automatedSetupActive) {
                    finishAutomatedSetupFailure("Termux RUN_COMMAND unavailable");
                } else {
                    provisionSummary = "";
                    transportMessage = "Termux RUN_COMMAND unavailable";
                    publish();
                }
            } else {
                mainHandler.removeCallbacks(transportPoll);
                mainHandler.post(transportPoll);
            }
            return;
        }
        String pkg = buildDepsPendingPkgs.remove(0);
        int index =
                buildDepsInstallTotal - buildDepsPendingPkgs.size();
        setBuildDepsPackageProgress(pkg, index);
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS;
        if (!TermuxBuildDepsRunCommand.dispatchInstallOne(appContext, rid, pkg)) {
            TermuxBuildDepsGate.markInstallFailed();
            clearBuildDepsInstallSequence();
            if (automatedSetupActive) {
                finishAutomatedSetupFailure("Termux RUN_COMMAND unavailable");
            } else {
                provisionSummary = "";
                transportMessage = "Termux RUN_COMMAND unavailable";
                publish();
            }
            return;
        }
        mainHandler.removeCallbacks(transportPoll);
        mainHandler.post(transportPoll);
    }

    private void setBuildDepsVerifyProgress() {
        provisionSummary = appContext.getString(R.string.backend_setup_progress_step_build_deps_verify);
        publish();
    }

    private void requestBuildDepsProbeAuto() {
        if (!TermuxApiPackageGate.isInstalled()) {
            return;
        }
        if (TermuxBuildDepsGate.getState() == TermuxBuildDepsGate.State.NOT_INSTALLED) {
            return;
        }
        dispatchBuildDepsProbe();
    }

    private void dispatchBuildDepsProbe() {
        if (!TermuxApiPackageGate.isInstalled()
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)) {
            return;
        }
        if (TermuxBuildDepsGate.isInstalled()
                || TermuxBuildDepsGate.isCheckInFlight()
                || TermuxBuildDepsGate.isInstallInFlight()) {
            return;
        }
        TermuxBuildDepsGate.markCheckDispatched();
        String rid = UUID.randomUUID().toString();
        pendingRequestKind = RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS;
        if (!TermuxBuildDepsRunCommand.dispatchProbe(appContext, rid)) {
            TermuxBuildDepsGate.onProbeInconclusive();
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

    public void onDestroyUi() {
        RuntimeUiNotifier.setListener(null);
    }

    /** Task switch back to app: SERIAL STATUS may be &gt;45s old; fetch immediately. */
    public void refreshSerialStatusOnForegroundResume() {
        if (!probeAnswered || !probeModel.installationValid) {
            return;
        }
        mainHandler.post(
                () -> {
                    if (ownsForegroundUi()) {
                        dispatchManagerStatusIfRuntimeReady();
                    }
                });
    }

    public void onPause() {
        resumed = false;
        UsbMetadataTransportGate.setForegroundActive(false);
        UsbMetadataTransportGate.setNativeInstallSessionActive(nativeInstallUiActive());
        if (foregroundCoordinator == this) {
            foregroundCoordinator = null;
        }
        cancelAllMainHandlerWork();
        // Keep RuntimeUiNotifier while paused so in-flight ctl {@code status} still updates cache.
        I1BootstrapNotifier.setListener(null);
        TransportCheckRetry.setListener(null);
        TermuxApiPkgInstallRequest.setListener(null);
        TermuxBuildDepsInstallRequest.setListener(null);
        AutomatedBackendSetupRequest.setListener(null);
        TermuxTransportGate.setStateListener(null);
        TermuxApiPackageGate.setStateListener(null);
        TermuxBuildDepsGate.setStateListener(null);
        RuntimeCtlPresenceGate.setStateListener(null);
    }

    public void refreshAll() {
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            publish();
            return;
        }
        if (!RuntimeCtlPresenceGate.isPresent()) {
            if (RuntimeCtlPresenceGate.isAbsent()) {
                noteRuntimeAbsentOnDevice();
                publish();
                return;
            }
            requestRuntimeCtlPresenceProbeAuto();
            publish();
            return;
        }
        if (!probeAnswered || !probeModel.installationValid) {
            requestProbe();
        } else {
            requestStatus();
            if (longOpInFlight) {
                queryOperationRecord();
            }
        }
        publish();
    }

    public void requestProbe() {
        if (!TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext)) {
            if (RuntimeCtlPresenceGate.isAbsent()) {
                noteRuntimeAbsentOnDevice();
                publish();
            } else if (!RuntimeCtlPresenceGate.isCheckInFlight()) {
                requestRuntimeCtlPresenceProbeAuto();
            }
            return;
        }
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
        if (!ownsForegroundUi()) {
            return;
        }
        if (managerStatusCtlInFlight) {
            return;
        }
        managerStatusCtlInFlight = true;
        dispatchShort("status", RuntimeConstants.KIND_MANAGER_STATUS);
    }

    /**
     * USB topology change while activity is resumed: refresh SERIAL STATUS from manager (§4.7).
     * Debounced; no-op during backend setup or before install probe reports valid.
     */
    public void scheduleStatusOnForegroundUsbEvent() {
        if (!ownsForegroundUi()) {
            return;
        }
        mainHandler.removeCallbacks(usbStatusDebounce);
        mainHandler.postDelayed(usbStatusDebounce, USB_STATUS_DEBOUNCE_MS);
    }

    /**
     * USB ATTACHED/DETACHED when enumeration path set may be unchanged (I5-8 replug). Single
     * debounced {@code status} — no burst polling (contended with connect / killed manager).
     */
    public void onUsbHostBroadcast(@Nullable String action) {
        if (!ownsForegroundUi()) {
            return;
        }
        if (connectSerialAwaitingAck
                || pendingConnectUsbPath != null
                || pendingDisconnectUsbPath != null) {
            return;
        }
        scheduleStatusOnForegroundUsbEvent();
    }

    /** USB enumeration changed: prune stale manager rows, then one debounced {@code status}. */
    public void onUsbEnumerationPathsChanged(Set<String> usbPaths) {
        if (!ownsForegroundUi()) {
            return;
        }
        if (usbPaths == null || usbPaths.isEmpty()) {
            lastForegroundUsbPaths = Collections.emptySet();
            autoStartManagerForUsbSession = false;
            clearPendingConnect();
            clearPendingDisconnect();
            termuxAuthLikelyUntilUnplug.clear();
            managerIndex = managerIndex.retainOnlyUsbPaths(Collections.emptySet());
            publish();
            scheduleStatusOnForegroundUsbEvent();
            return;
        }
        lastForegroundUsbPaths = Collections.unmodifiableSet(new HashSet<>(usbPaths));
        termuxAuthLikelyUntilUnplug.retainAll(usbPaths);
        managerIndex = managerIndex.retainOnlyUsbPaths(usbPaths);
        if (pendingConnectUsbPath != null && !usbPaths.contains(pendingConnectUsbPath)) {
            clearPendingConnect();
        }
        if (pendingDisconnectUsbPath != null && !usbPaths.contains(pendingDisconnectUsbPath)) {
            clearPendingDisconnect();
        }
        maybeAutoStartManagerOnUsbAttach();
        publish();
        scheduleStatusOnForegroundUsbEvent();
    }

    /**
     * I5 UX: when a device is present and install is valid, start the manager once per attach
     * session so the user can tap Connect without a manual Start manager step.
     */
    private void maybeAutoStartManagerOnUsbAttach() {
        if (lastForegroundUsbPaths.isEmpty()) {
            return;
        }
        if (autoStartManagerForUsbSession || pendingStartManagerDispatch) {
            return;
        }
        if (!probeAnswered || !probeModel.installationValid) {
            return;
        }
        if (managerOperational()) {
            return;
        }
        if (longOpInFlight || nativeInstallUiActive() || automatedSetupActive) {
            return;
        }
        if (connectSerialAwaitingAck
                || pendingConnectUsbPath != null
                || pendingDisconnectUsbPath != null) {
            return;
        }
        if (!TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext)) {
            return;
        }
        if (!RuntimeCtlPresenceGate.isPresent()) {
            return;
        }
        autoStartManagerForUsbSession = true;
        requestStartManager(true);
    }

    /**
     * Called from {@link com.tb.serialusbmanager.MainActivity} after USB enumeration (paths may be
     * known before {@link #onUsbEnumerationPathsChanged} fires on path-set deltas).
     */
    public void onForegroundUsbEnumeration(Set<String> usbPaths) {
        if (!ownsForegroundUi()) {
            return;
        }
        if (usbPaths == null || usbPaths.isEmpty()) {
            lastForegroundUsbPaths = Collections.emptySet();
            autoStartManagerForUsbSession = false;
            return;
        }
        lastForegroundUsbPaths = Collections.unmodifiableSet(new HashSet<>(usbPaths));
        maybeAutoStartManagerOnUsbAttach();
    }

    public void requestStartManager() {
        requestStartManager(false);
    }

    public void requestStopManager() {
        if (!TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext)) {
            transportMessage = appContext.getString(R.string.runtime_ctl_missing_on_device);
            publish();
            return;
        }
        pendingStopManagerDispatch = true;
        managerStopInProgress = true;
        transportMessage = "";
        provisionSummary = appContext.getString(R.string.runtime_stop_manager_in_progress);
        publish();
        dispatchShort("stop_manager", RuntimeConstants.KIND_RUNTIME_RESULT);
        if (!transportDispatchOk) {
            pendingStopManagerDispatch = false;
            managerStopInProgress = false;
            provisionSummary = "";
            transportMessage = "Termux RUN_COMMAND unavailable";
            publish();
        }
    }

    /** Same ctl refresh policy as {@link #refreshAll()} without operation-record query. */
    private void dispatchManagerStatusIfRuntimeReady() {
        if (!ownsForegroundUi() && !nativeInstallUiActive() && !automatedSetupActive) {
            return;
        }
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            return;
        }
        if (!RuntimeCtlPresenceGate.isPresent()) {
            if (RuntimeCtlPresenceGate.isAbsent()) {
                return;
            }
            requestRuntimeCtlPresenceProbeAuto();
            return;
        }
        if (!probeAnswered || !probeModel.installationValid) {
            requestProbe();
            return;
        }
        if (connectSerialAwaitingAck) {
            return;
        }
        if (pendingConnectUsbPath != null || pendingDisconnectUsbPath != null) {
            return;
        }
        requestStatus();
    }

    /**
     * Probe updates the RUNTIME banner only; per-device SERIAL STATUS needs GET_STATUS. Keep them
     * aligned whenever probe succeeds (resume, post-install, Info prelude) without dropping manual
     * Refresh → {@link #refreshAll()} which still issues status directly when install is valid.
     */
    private void requestManagerStatusAfterProbeIfNeeded() {
        if (lastManagerStatusFailed
                || pendingStartManagerDispatch
                || managerStartAwaitingStatus) {
            return;
        }
        requestManagerStatusWhenInstallReady();
    }

    /** Foreground + valid install: refresh per-device SERIAL STATUS (resume, probe chain, USB debounce). */
    private void requestManagerStatusWhenInstallReady() {
        if (!ownsForegroundUi() && !nativeInstallUiActive() && !automatedSetupActive) {
            return;
        }
        if (!probeAnswered || !probeModel.installationValid) {
            return;
        }
        dispatchManagerStatusIfRuntimeReady();
    }

    public void requestVerify() {
        dispatchShort("verify", RuntimeConstants.KIND_RUNTIME_RESULT);
    }

    public boolean requestInstall() {
        if (automatedSetupActive) {
            return false;
        }
        return beginNativeLongOp("install");
    }

    @Override
    public void onAutomatedBackendSetupProceed(boolean includeNativeInstall) {
        startAutomatedBackendSetup(includeNativeInstall);
    }

    public void startAutomatedBackendSetup(boolean includeNativeInstall) {
        if (automatedSetupActive
                || !TermuxRuntimePrerequisites.canUseRunCommand(appContext)
                || !TermuxRuntimePrerequisites.isTermuxApiAppInstalled(appContext)
                || !TermuxApiPackageGate.isInstalled()) {
            return;
        }
        automatedSetupActive = true;
        automatedSetupIncludeNative = includeNativeInstall;
        transportMessage = "";
        provisionSummary = appContext.getString(R.string.backend_setup_automated_progress_starting);
        publish();
        advanceAutomatedSetup();
    }

    private void setAutomatedProgress(int messageResId) {
        provisionSummary = appContext.getString(messageResId);
        publish();
    }

    private void advanceAutomatedSetup() {
        if (!automatedSetupActive || !resumed) {
            return;
        }
        if (!TermuxBuildDepsGate.isInstalled()) {
            if (TermuxBuildDepsGate.isInstallInFlight() || TermuxBuildDepsGate.isCheckInFlight()) {
                return;
            }
            dispatchBuildDepsInstallInternal();
            return;
        }
        if (automatedSetupIncludeNative
                && (!probeAnswered || !probeModel.installationValid)) {
            if (pendingBootstrapRequestId != null || longOpInFlight || pendingLongOpOp != null) {
                return;
            }
            setAutomatedProgress(R.string.backend_setup_progress_step_native_ctl);
            if (!beginNativeLongOp("install")) {
                finishAutomatedSetupFailure(transportMessage);
            }
            return;
        }
        finishAutomatedSetupSuccess();
    }

    private void finishAutomatedSetupSuccess() {
        if (!automatedSetupActive) {
            return;
        }
        automatedSetupActive = false;
        automatedSetupIncludeNative = false;
        transportMessage = "";
        provisionSummary = appContext.getString(R.string.backend_setup_automated_succeeded);
        publish();
    }

    private void finishAutomatedSetupFailure(@Nullable String errorMessage) {
        automatedSetupActive = false;
        automatedSetupIncludeNative = false;
        abortNativeInstallUi(null);
        provisionSummary = "";
        if (errorMessage != null && !errorMessage.isEmpty()) {
            transportMessage = errorMessage;
        } else {
            transportMessage = appContext.getString(R.string.backend_setup_automated_failed);
        }
        publish();
    }

    public boolean requestRepair() {
        return beginNativeLongOp("repair");
    }

    @Override
    public void onBootstrapFinished(String requestId, boolean ok, @Nullable String errorCode) {
        if (pendingBootstrapRequestId == null
                || !pendingBootstrapRequestId.equalsIgnoreCase(requestId)) {
            return;
        }
        mainHandler.removeCallbacks(bootstrapTimeoutWatch);
        pendingBootstrapRequestId = null;
        if (!ok) {
            String msg =
                    errorCode != null && !errorCode.isEmpty()
                            ? errorCode
                            : appContext.getString(R.string.native_install_bootstrap_failed);
            abortNativeInstallUi(msg);
            return;
        }
        RuntimeCtlPresenceGate.markPresent();
        String op = pendingLongOpOp;
        pendingLongOpOp = null;
        if (op == null) {
            abortNativeInstallUi(null);
            return;
        }
        if (automatedSetupActive) {
            setAutomatedProgress(R.string.backend_setup_progress_step_native_install);
        } else {
            provisionSummary =
                    appContext.getString(R.string.native_install_progress_running, displayOpLabel(op));
            publish();
        }
        clearNativeInstallSessionPrefs();
        if (!dispatchLongInternal(op)) {
            if (automatedSetupActive) {
                finishAutomatedSetupFailure(transportMessage);
            } else {
                abortNativeInstallUi(transportMessage);
            }
        }
    }

    private boolean beginNativeLongOp(String op) {
        if (longOpInFlight
                || pendingLongOpOp != null
                || pendingBootstrapRequestId != null
                || nativeInstallUiActive) {
            return false;
        }
        if (!TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
            transportMessage = appContext.getString(R.string.runtime_backend_not_installed);
            publish();
            return false;
        }
        pendingLongOpOp = op;
        nativeInstallUiActive = true;
        UsbMetadataTransportGate.setNativeInstallSessionActive(true);
        transportMessage = "";
        provisionSummary = appContext.getString(R.string.native_install_progress_staging_ctl);
        publish();

        String rid = UUID.randomUUID().toString();
        pendingBootstrapRequestId = rid;
        mainHandler.removeCallbacks(bootstrapTimeoutWatch);
        mainHandler.postDelayed(bootstrapTimeoutWatch, BOOTSTRAP_TIMEOUT_MS);
        persistNativeInstallSession();
        if (!RuntimectlBootstrapTransport.ensureBootstrapB1(appContext, rid, "gui-" + op)) {
            abortNativeInstallUi(
                    appContext.getString(R.string.native_install_bootstrap_dispatch_failed));
            return false;
        }
        return true;
    }

    private void persistNativeInstallSession() {
        appContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PENDING_BOOTSTRAP_RID, pendingBootstrapRequestId)
                .putString(KEY_PENDING_LONG_OP, pendingLongOpOp)
                .apply();
    }

    private void clearNativeInstallSessionPrefs() {
        appContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PENDING_BOOTSTRAP_RID)
                .remove(KEY_PENDING_LONG_OP)
                .apply();
    }

    private void restoreNativeInstallSessionFromPrefs() {
        if (pendingBootstrapRequestId != null) {
            return;
        }
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String rid = prefs.getString(KEY_PENDING_BOOTSTRAP_RID, null);
        String op = prefs.getString(KEY_PENDING_LONG_OP, null);
        if (rid == null || op == null || rid.isEmpty() || op.isEmpty()) {
            return;
        }
        pendingBootstrapRequestId = rid;
        pendingLongOpOp = op;
        nativeInstallUiActive = true;
    }

    private void reconcileNativeInstallAfterResume() {
        restoreNativeInstallSessionFromPrefs();
        I1BootstrapNotifier.flushPending();
        if (pendingBootstrapRequestId == null || pendingLongOpOp == null) {
            return;
        }
        if (I1PendingRequests.matchesPending(pendingBootstrapRequestId)) {
            mainHandler.removeCallbacks(bootstrapTimeoutWatch);
            mainHandler.postDelayed(bootstrapTimeoutWatch, BOOTSTRAP_TIMEOUT_MS);
            return;
        }
        I1LastEvents.BootstrapResult completed =
                I1LastEvents.consumeBootstrap(pendingBootstrapRequestId);
        if (completed != null) {
            onBootstrapFinished(completed.requestId, completed.ok, completed.errorCode);
            return;
        }
        if (longOpInFlight) {
            startLongOpPolling();
            return;
        }
        mainHandler.removeCallbacks(bootstrapTimeoutWatch);
        mainHandler.postDelayed(bootstrapTimeoutWatch, BOOTSTRAP_TIMEOUT_MS);
    }

    private static String displayOpLabel(String op) {
        if ("install".equals(op)) {
            return "install";
        }
        if ("repair".equals(op)) {
            return "repair";
        }
        return op;
    }

    private void abortNativeInstallUi(@Nullable String errorMessage) {
        pendingLongOpOp = null;
        pendingBootstrapRequestId = null;
        nativeInstallUiActive = false;
        UsbMetadataTransportGate.setNativeInstallSessionActive(false);
        longOpInFlight = false;
        clearNativeInstallSessionPrefs();
        stopLongOpPolling();
        mainHandler.removeCallbacks(bootstrapTimeoutWatch);
        if (automatedSetupActive) {
            finishAutomatedSetupFailure(errorMessage);
            return;
        }
        provisionSummary = "";
        if (errorMessage != null && !errorMessage.isEmpty()) {
            transportMessage = errorMessage;
        }
        publish();
    }

    private void completeNativeInstallUi(boolean success, @Nullable String errorMessage) {
        if (!nativeInstallUiActive() && !automatedSetupActive && !success
                && (errorMessage == null || errorMessage.isEmpty())) {
            return;
        }
        nativeInstallUiActive = false;
        UsbMetadataTransportGate.setNativeInstallSessionActive(false);
        longOpInFlight = false;
        pendingLongOpOp = null;
        pendingBootstrapRequestId = null;
        clearNativeInstallSessionPrefs();
        stopLongOpPolling();
        mainHandler.removeCallbacks(bootstrapTimeoutWatch);
        if (automatedSetupActive) {
            if (success) {
                finishAutomatedSetupSuccess();
            } else {
                finishAutomatedSetupFailure(errorMessage);
            }
            return;
        }
        if (success) {
            RuntimeCtlPresenceGate.markPresent();
            transportMessage = "";
            provisionSummary = appContext.getString(R.string.native_install_progress_succeeded);
        } else {
            provisionSummary = "";
            if (errorMessage != null && !errorMessage.isEmpty()) {
                transportMessage = errorMessage;
            }
        }
        publish();
    }

    private boolean nativeInstallUiActive() {
        return automatedSetupActive
                || nativeInstallUiActive
                || longOpInFlight
                || pendingBootstrapRequestId != null
                || pendingLongOpOp != null;
    }

    private boolean ctlSuppressedForUserWork() {
        return nativeInstallUiActive()
                || TermuxApiPackageGate.isInstallInFlight()
                || TermuxBuildDepsGate.isInstallInFlight();
    }

    private void startLongOpPolling() {
        mainHandler.removeCallbacks(longOpPoll);
        mainHandler.postDelayed(longOpPoll, 2500L);
    }

    private void stopLongOpPolling() {
        mainHandler.removeCallbacks(longOpPoll);
    }

    public void requestRuntimeInfo() {
        pendingInfoDialog = true;
        requestProbe();
    }

    private void deliverRuntimeInfoDialog() {
        if (!pendingInfoDialog) {
            return;
        }
        pendingInfoDialog = false;
        String apkPin = ApkRuntimeSourcePin.getCommit(appContext);
        String body =
                RuntimeInfoFormatter.format(appContext, lastProbeJson, probeModel, apkPin);
        mainHandler.post(() -> host.showRuntimeInfoDialog(body));
    }

    private void requestStartManager(boolean fromUsbAutoStart) {
        if (!TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext)) {
            if (fromUsbAutoStart) {
                autoStartManagerForUsbSession = false;
            }
            transportMessage = appContext.getString(R.string.runtime_ctl_missing_on_device);
            publish();
            return;
        }
        pendingStartManagerDispatch = true;
        managerStartAwaitingStatus = true;
        transportMessage = "";
        provisionSummary = appContext.getString(R.string.runtime_start_manager_in_progress);
        publish();
        dispatchShort("start_manager", RuntimeConstants.KIND_RUNTIME_RESULT);
        if (!transportDispatchOk) {
            pendingStartManagerDispatch = false;
            managerStartAwaitingStatus = false;
            if (fromUsbAutoStart) {
                autoStartManagerForUsbSession = false;
            }
            provisionSummary = "";
            transportMessage = "Termux RUN_COMMAND unavailable";
            publish();
        }
    }

    public void queryOperationRecord() {
        dispatchShort(
                "operation_record",
                RuntimeConstants.KIND_OPERATION_RECORD,
                false,
                longOpInFlight);
    }

    private void dispatchShort(String op, String expectedKind) {
        dispatchShort(op, expectedKind, false, false);
    }

    private void dispatchShort(String op, String expectedKind, boolean forTransportGateOnly) {
        dispatchShort(op, expectedKind, forTransportGateOnly, false);
    }

    private void dispatchShort(
            String op,
            String expectedKind,
            boolean forTransportGateOnly,
            boolean preservePendingRequestKind) {
        boolean allowed =
                forTransportGateOnly
                        ? !TermuxRuntimePrerequisites.shouldSuppressRunCommandDispatch(appContext)
                        : TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext);
        if (!allowed) {
            transportMessage = "";
            publish();
            return;
        }
        if (!forTransportGateOnly
                && !ownsForegroundUi()
                && !nativeInstallUiActive()
                && !automatedSetupActive) {
            return;
        }
        String rid = UUID.randomUUID().toString();
        if (!preservePendingRequestKind) {
            pendingRequestKind = expectedKind;
        }
        transportDispatchOk = RuntimeTransport.dispatchShortCtl(appContext, rid, op);
        if (!transportDispatchOk) {
            if (RuntimeConstants.KIND_MANAGER_STATUS.equals(expectedKind)) {
                managerStatusCtlInFlight = false;
            }
            if (forTransportGateOnly) {
                transportGateCtlInFlight = false;
            }
            if (!RuntimeCtlPresenceGate.isPresent()) {
                transportMessage = "";
            } else {
                transportMessage = "Termux RUN_COMMAND unavailable";
            }
            publish();
        } else {
            transportMessage = "";
            mainHandler.removeCallbacks(transportPoll);
            mainHandler.post(transportPoll);
        }
    }

    private boolean dispatchLongInternal(String op) {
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
        nativeInstallUiActive = true;
        if (provisionSummary.isEmpty()) {
            provisionSummary =
                    appContext.getString(R.string.native_install_progress_running, displayOpLabel(op));
        }
        transportMessage = "";
        publish();
        startLongOpPolling();
        return true;
    }

    @Override
    public void onRuntimeStateChanged(RuntimeLastState.Snapshot snapshot) {
        if (snapshot.transportOutcome == RuntimeLastState.TransportOutcome.TIMEOUT_UNKNOWN) {
            transportGateCtlInFlight = false;
            pendingStartManagerDispatch = false;
            managerStartAwaitingStatus = false;
            clearStartManagerProvisionBanner();
            if (RuntimeConstants.KIND_TERMUX_API_PKG_STATUS.equals(pendingRequestKind)) {
                if (TermuxApiPackageGate.isInstallInFlight()) {
                    TermuxApiPackageGate.markInstallFailed();
                    transportMessage = appContext.getString(R.string.backend_setup_pkg_install_failed);
                } else {
                    TermuxApiPackageGate.onProbeInconclusive();
                }
                provisionSummary = "";
            } else if (RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS.equals(pendingRequestKind)) {
                if (TermuxBuildDepsGate.isInstallInFlight()) {
                    TermuxBuildDepsGate.markInstallFailed();
                    clearBuildDepsInstallSequence();
                    transportMessage =
                            appContext.getString(R.string.backend_setup_build_deps_install_failed);
                } else {
                    TermuxBuildDepsGate.onProbeInconclusive();
                }
                provisionSummary = "";
            } else if (RuntimeConstants.KIND_RUNTIME_CTL_PRESENCE.equals(pendingRequestKind)) {
                RuntimeCtlPresenceGate.onProbeInconclusive();
            }
            if (transportMessage == null || transportMessage.isEmpty()) {
                transportMessage = "Status request timeout (transport unknown)";
            }
            if (RuntimeConstants.KIND_MANAGER_STATUS.equals(pendingRequestKind)) {
                managerStatusCtlInFlight = false;
                lastManagerStatusFailed = true;
                managerIndex = ManagerStatusIndex.empty();
            }
            maybeAutoStartManagerOnUsbAttach();
            if (!longOpInFlight
                    && !nativeInstallUiActive()
                    && (RuntimeConstants.KIND_RUNTIME_RESULT.equals(pendingRequestKind)
                            || RuntimeConstants.KIND_MANAGER_STATUS.equals(pendingRequestKind))) {
                probeAnswered = true;
            }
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
            requestBuildDepsProbeAuto();
            publish();
            return;
        }
        if (RuntimeConstants.KIND_TERMUX_API_PKG_STATUS.equals(snapshot.kind)) {
            handleApiPackageStatusSnapshot(snapshot);
            return;
        }
        if (RuntimeConstants.KIND_TERMUX_BUILD_DEPS_STATUS.equals(snapshot.kind)) {
            handleBuildDepsStatusSnapshot(snapshot);
            return;
        }
        if (RuntimeConstants.KIND_RUNTIME_CTL_PRESENCE.equals(snapshot.kind)) {
            handleRuntimeCtlPresenceSnapshot(snapshot);
            return;
        }
        if (!TermuxTransportGate.isReady() && snapshot.ok) {
            TermuxTransportGate.markReadyFromSuccessfulRunCommand();
            transportGateCtlInFlight = false;
        }
        try {
            if (RuntimeConstants.KIND_CONNECT_SERIAL.equals(snapshot.kind)) {
                connectSerialAwaitingAck = false;
                if (snapshot.ok) {
                    transportMessage = "";
                    scheduleConnectStatusPoll();
                    requestStatus();
                } else {
                    clearPendingConnect();
                    if (snapshot.errorCode != null) {
                        transportMessage = snapshot.errorCode;
                    }
                }
            } else if (RuntimeConstants.KIND_DISCONNECT_SERIAL.equals(snapshot.kind)) {
                if (snapshot.ok) {
                    transportMessage = "";
                    scheduleDisconnectStatusPoll();
                    requestStatus();
                } else {
                    clearPendingDisconnect();
                    if (snapshot.errorCode != null) {
                        transportMessage = snapshot.errorCode;
                    }
                }
            } else if (RuntimeConstants.KIND_MANAGER_STATUS.equals(snapshot.kind) && snapshot.ok
                    && snapshot.resultJson != null) {
                managerStatusCtlInFlight = false;
                lastManagerStatusFailed = false;
                managerStartAwaitingStatus = false;
                clearStartManagerProvisionBanner();
                JSONObject result = new JSONObject(snapshot.resultJson);
                managerIndex = ManagerStatusIndex.parseStatusResult(result);
                lastStatusWallMs = System.currentTimeMillis();
                transportMessage = "";
                updateTermuxAuthRetentionHints();
                evaluateConnectProgress();
                evaluateDisconnectProgress();
            } else if (RuntimeConstants.KIND_RUNTIME_RESULT.equals(snapshot.kind)
                    && snapshot.resultJson != null) {
                if (pendingStartManagerDispatch) {
                    pendingStartManagerDispatch = false;
                }
                if (pendingStopManagerDispatch) {
                    pendingStopManagerDispatch = false;
                    managerStopInProgress = false;
                }
                JSONObject result = new JSONObject(snapshot.resultJson);
                boolean installLongOpResult =
                        longOpInFlight
                                && RuntimeConstants.KIND_RUNTIME_RESULT.equals(pendingRequestKind)
                                && !isArduinoRuntimePayload(result);
                if (result.has("probe")) {
                    JSONObject probe = result.optJSONObject("probe");
                    probeModel = RuntimeProbeModel.parse(probe);
                    lastProbeJson = probe != null ? probe.toString() : "";
                    probeAnswered = true;
                    if (snapshot.ok) {
                        maybeAutoStartManagerOnUsbAttach();
                        requestManagerStatusAfterProbeIfNeeded();
                    }
                    if (pendingInfoDialog) {
                        deliverRuntimeInfoDialog();
                    }
                } else if (result.optJSONObject("availability") != null) {
                    probeModel = RuntimeProbeModel.parse(result);
                    lastProbeJson = result.toString();
                    probeAnswered = true;
                    if (snapshot.ok) {
                        maybeAutoStartManagerOnUsbAttach();
                        requestManagerStatusAfterProbeIfNeeded();
                    }
                    if (pendingInfoDialog) {
                        deliverRuntimeInfoDialog();
                    }
                } else if (result.optJSONObject("manager_ipc") != null
                        || result.optJSONObject("installation") != null) {
                    probeModel = RuntimeProbeModel.applyPartialResult(result, probeModel);
                    probeAnswered = true;
                }
                if (snapshot.ok) {
                    boolean startManagerPing =
                            result.optJSONObject("manager_ipc") != null
                                    && result.optJSONObject("manager_ipc")
                                            .optBoolean("ping_ok", false);
                    boolean alreadyRunning = result.optBoolean("already_running", false);
                    if (!lastManagerStatusFailed
                            && (startManagerPing || alreadyRunning || probeModel.managerPingOk)
                            && !probeModel.staleSocketSuspected) {
                        transportMessage = "";
                    }
                    if (startManagerPing || alreadyRunning) {
                        managerStartAwaitingStatus = true;
                        lastManagerStatusFailed = false;
                        probeModel = RuntimeProbeModel.applyPartialResult(result, probeModel);
                        provisionSummary =
                                startManagerPing
                                        ? appContext.getString(
                                                R.string.runtime_start_manager_succeeded)
                                        : appContext.getString(
                                                R.string.runtime_start_manager_already_running);
                        requestStatus();
                    } else if (result.has("stopped")) {
                        boolean stopped = result.optBoolean("stopped", false);
                        boolean alreadyStopped = result.optBoolean("already_stopped", false);
                        if (stopped || alreadyStopped) {
                            managerStartAwaitingStatus = false;
                            autoStartManagerForUsbSession = false;
                            lastManagerStatusFailed = false;
                            clearStartManagerProvisionBanner();
                            clearStopManagerProvisionBanner();
                            probeModel = RuntimeProbeModel.applyPartialResult(result, probeModel);
                            if (stopped && !alreadyStopped) {
                                managerIndex = ManagerStatusIndex.empty();
                                provisionSummary =
                                        appContext.getString(
                                                R.string.runtime_stop_manager_succeeded);
                            } else {
                                provisionSummary =
                                        appContext.getString(
                                                R.string.runtime_stop_manager_already_stopped);
                            }
                            requestProbe();
                            requestStatus();
                        }
                    }
                    if (installLongOpResult) {
                        completeNativeInstallUi(true, null);
                        requestProbe();
                    }
                } else {
                    if (installLongOpResult) {
                        completeNativeInstallUi(
                                false,
                                snapshot.errorCode != null
                                        ? snapshot.errorCode
                                        : appContext.getString(R.string.native_install_failed));
                    } else {
                        probeAnswered = true;
                        managerStartAwaitingStatus = false;
                        autoStartManagerForUsbSession = false;
                        clearStartManagerProvisionBanner();
                        clearStopManagerProvisionBanner();
                        if (snapshot.errorCode != null) {
                            transportMessage = snapshot.errorCode;
                        }
                    }
                }
            } else if (RuntimeConstants.KIND_OPERATION_RECORD.equals(snapshot.kind)
                    && snapshot.resultJson != null) {
                JSONObject wrapper = new JSONObject(snapshot.resultJson);
                JSONObject opRec = wrapper.optJSONObject("op_record");
                if (opRec != null && !isArduinoCtlOpRecord(wrapper, opRec)) {
                    String op = opRec.optString("op", "");
                    String st = opRec.optString("state", "");
                    boolean terminalSuccess = "succeeded".equals(st);
                    boolean terminalFailed = "failed".equals(st);
                    boolean wasLongOp = longOpInFlight;
                    longOpInFlight = RuntimeControlPolicy.longOpInFlight(st);
                    if (!"status".equals(op)) {
                        provisionSummary = formatOpRecord(opRec);
                    }
                    if (terminalSuccess && wasLongOp) {
                        stopLongOpPolling();
                        completeNativeInstallUi(true, null);
                        if (TermuxRuntimePrerequisites.mayDispatchRuntimeCtl(appContext)) {
                            requestProbe();
                        }
                    } else if (terminalFailed && wasLongOp) {
                        stopLongOpPolling();
                        completeNativeInstallUi(
                                false, appContext.getString(R.string.native_install_failed));
                    }
                }
            } else if (RuntimeConstants.KIND_MANAGER_STATUS.equals(snapshot.kind) && !snapshot.ok) {
                managerStatusCtlInFlight = false;
                lastManagerStatusFailed = true;
                managerStartAwaitingStatus = false;
                clearStartManagerProvisionBanner();
                managerIndex = ManagerStatusIndex.empty();
                if (probeModel.staleSocketSuspected) {
                    transportMessage =
                            appContext.getString(R.string.runtime_manager_stale_socket);
                } else if (probeAnswered && probeModel.installationValid) {
                    transportMessage = "";
                } else if (snapshot.errorCode != null) {
                    transportMessage = snapshot.errorCode;
                } else {
                    transportMessage = "Manager unreachable";
                }
                maybeAutoStartManagerOnUsbAttach();
            } else if (!snapshot.ok && snapshot.errorCode != null) {
                transportMessage = snapshot.errorCode;
            }
        } catch (JSONException e) {
            Log.w(TAG, "parse snapshot", e);
        }
        if (arduinoDelegate != null) {
            arduinoDelegate.onRuntimeSnapshot(snapshot);
        }
        publish();
    }

    private void handleRuntimeCtlPresenceSnapshot(RuntimeLastState.Snapshot snapshot) {
        boolean present = false;
        if (snapshot.ok && snapshot.resultJson != null) {
            try {
                JSONObject result = new JSONObject(snapshot.resultJson);
                present = result.optBoolean("present", false);
            } catch (JSONException e) {
                Log.w(TAG, "runtime_ctl_presence parse", e);
            }
        }
        if (snapshot.ok) {
            RuntimeCtlPresenceGate.onProbeResult(present);
            if (!present) {
                noteRuntimeAbsentOnDevice();
            } else {
                scheduleInitialProbeOnceIfNeeded();
            }
        } else {
            RuntimeCtlPresenceGate.onProbeInconclusive();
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
                if (automatedSetupActive) {
                    if (installed) {
                        mainHandler.post(this::advanceAutomatedSetup);
                    } else {
                        finishAutomatedSetupFailure(
                                appContext.getString(R.string.backend_setup_pkg_install_failed));
                    }
                    return;
                }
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
            if (automatedSetupActive) {
                finishAutomatedSetupFailure(
                        snapshot.errorCode != null
                                ? snapshot.errorCode
                                : appContext.getString(R.string.backend_setup_pkg_install_failed));
                return;
            }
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

    private void handleBuildDepsStatusSnapshot(RuntimeLastState.Snapshot snapshot) {
        boolean installing = TermuxBuildDepsGate.isInstallInFlight();
        boolean installed = false;
        String missing = "";
        String action = "";
        String installOnePkg = "";
        if (snapshot.ok && snapshot.resultJson != null) {
            try {
                JSONObject result = new JSONObject(snapshot.resultJson);
                installed = result.optBoolean("installed", false);
                missing = result.optString("missing", "");
                action = result.optString("action", "");
                installOnePkg = result.optString("pkg", "");
            } catch (JSONException e) {
                Log.w(TAG, "termux_build_deps_status parse", e);
            }
        }
        if (snapshot.ok) {
            if (installing) {
                if ("install_one".equals(action)) {
                    if (!installed) {
                        String fail =
                                installOnePkg.isEmpty()
                                        ? buildDepsFailureMessage(missing)
                                        : appContext.getString(
                                                R.string.backend_setup_build_deps_pkg_failed,
                                                installOnePkg);
                        TermuxBuildDepsGate.markInstallFailed();
                        clearBuildDepsInstallSequence();
                        if (automatedSetupActive) {
                            finishAutomatedSetupFailure(fail);
                        } else {
                            provisionSummary = "";
                            transportMessage = fail;
                            publish();
                        }
                        return;
                    }
                    mainHandler.post(this::dispatchNextBuildDepsPackage);
                    return;
                }
                TermuxBuildDepsGate.markInstallFinished(installed);
                clearBuildDepsInstallSequence();
                if (automatedSetupActive) {
                    if (installed) {
                        mainHandler.post(this::advanceAutomatedSetup);
                    } else {
                        finishAutomatedSetupFailure(buildDepsFailureMessage(missing));
                    }
                    return;
                }
                provisionSummary = "";
                transportMessage =
                        installed
                                ? ""
                                : buildDepsFailureMessage(missing);
            } else {
                TermuxBuildDepsGate.onProbeResult(installed);
                transportMessage = installed ? "" : buildDepsFailureMessage(missing);
                if (!installed) {
                    provisionSummary = "";
                }
            }
        } else if (installing) {
            TermuxBuildDepsGate.markInstallFailed();
            clearBuildDepsInstallSequence();
            if (automatedSetupActive) {
                finishAutomatedSetupFailure(
                        snapshot.errorCode != null
                                ? snapshot.errorCode
                                : appContext.getString(R.string.backend_setup_build_deps_install_failed));
                return;
            }
            provisionSummary = "";
            transportMessage =
                    snapshot.errorCode != null
                            ? snapshot.errorCode
                            : appContext.getString(R.string.backend_setup_build_deps_install_failed);
        } else {
            TermuxBuildDepsGate.onProbeInconclusive();
            transportMessage = snapshot.errorCode != null ? snapshot.errorCode : "";
        }
        publish();
    }

    private String buildDepsFailureMessage(String missing) {
        if (missing != null && !missing.isEmpty()) {
            return appContext.getString(R.string.backend_setup_build_deps_missing, missing);
        }
        return appContext.getString(R.string.backend_setup_build_deps_install_failed);
    }

    private static boolean isArduinoCtlOpRecord(JSONObject wrapper, JSONObject opRec) {
        if ("arduino".equals(wrapper.optString("domain"))) {
            return true;
        }
        String op = opRec.optString("op", "");
        return op.startsWith("arduino_");
    }

    private static boolean isArduinoRuntimePayload(JSONObject result) {
        if (result.has("arduino_ctl_version")) {
            return true;
        }
        JSONObject verify = result.optJSONObject("verify");
        if (verify != null) {
            JSONObject probe = verify.optJSONObject("probe");
            if (probe != null && probe.has("arduino_ctl_version")) {
                return true;
            }
        }
        String code = result.optString("code", "");
        return code.startsWith("arduino_") || "post_install_verify_failed".equals(code);
    }

    private static String formatOpRecord(JSONObject opRec) {
        String op = opRec.optString("op", "");
        String state = opRec.optString("state", "");
        StringBuilder sb = new StringBuilder("Provisioning: ").append(op).append(" — ").append(state);
        JSONArray progress = opRec.optJSONArray("progress");
        if (progress != null && progress.length() > 0) {
            JSONObject last = progress.optJSONObject(progress.length() - 1);
            if (last != null) {
                String stage = last.optString("stage", "");
                if (!stage.isEmpty()) {
                    sb.append(" (").append(stage).append(')');
                }
            }
        }
        return sb.toString();
    }

    private boolean transportOkForInstallUi() {
        if (!TermuxRuntimePrerequisites.maySendRunCommandToTermux(appContext)) {
            return false;
        }
        if (!TermuxRuntimePrerequisites.backendSetupComplete(appContext)) {
            return true;
        }
        return TermuxTransportGate.isReady();
    }

    private void clearStartManagerProvisionBanner() {
        String ok = appContext.getString(R.string.runtime_start_manager_succeeded);
        String already = appContext.getString(R.string.runtime_start_manager_already_running);
        String starting = appContext.getString(R.string.runtime_start_manager_in_progress);
        if (ok.equals(provisionSummary)
                || already.equals(provisionSummary)
                || starting.equals(provisionSummary)) {
            provisionSummary = "";
        }
    }

    private void clearStopManagerProvisionBanner() {
        String ok = appContext.getString(R.string.runtime_stop_manager_succeeded);
        String already = appContext.getString(R.string.runtime_stop_manager_already_stopped);
        String stopping = appContext.getString(R.string.runtime_stop_manager_in_progress);
        if (ok.equals(provisionSummary)
                || already.equals(provisionSummary)
                || stopping.equals(provisionSummary)) {
            provisionSummary = "";
        }
    }

    private boolean managerOperational() {
        if (lastManagerStatusFailed) {
            return false;
        }
        if (managerIndex.managerReachable) {
            return true;
        }
        if (probeModel.staleSocketSuspected) {
            return false;
        }
        if (managerStartAwaitingStatus && probeModel.managerPingOk) {
            return true;
        }
        return probeModel.managerPingOk;
    }

    /** Stable red-line hint while GET_STATUS has failed (probe refresh must not blank it). */
    private String managerDownTransportHint(RuntimeControlPolicy.InstallUiState install) {
        if (install != RuntimeControlPolicy.InstallUiState.VALID || !probeAnswered) {
            return "";
        }
        if (probeModel.staleSocketSuspected) {
            return appContext.getString(R.string.runtime_manager_stale_socket);
        }
        return appContext.getString(R.string.runtime_manager_stopped);
    }

    private void publish() {
        boolean transportOk = transportOkForInstallUi();
        RuntimeControlPolicy.InstallUiState install =
                RuntimeControlPolicy.installState(
                        transportOk,
                        probeAnswered,
                        probeModel.installationValid,
                        probeModel.manifestPresent);
        if (!transportOk) {
            install = RuntimeControlPolicy.InstallUiState.TRANSPORT_UNAVAILABLE;
        }
        String apkPinCommit = ApkRuntimeSourcePin.getCommit(appContext);
        boolean updateAvailable =
                RuntimeControlPolicy.updateAvailable(
                        apkPinCommit, probeModel.gitHead, probeModel.installationValid);
        boolean mgrOperational = managerOperational();
        boolean connectSerialUiEnabled =
                ConnectSerialPolicy.connectSerialUiEnabled(
                        install,
                        mgrOperational,
                        TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext),
                        longOpInFlight);
        String displayTransport = transportMessage;
        if (!mgrOperational && !managerStartAwaitingStatus) {
            String stale =
                    appContext.getString(R.string.runtime_manager_stale_socket);
            if (probeModel.staleSocketSuspected) {
                displayTransport = stale;
            } else if (displayTransport != null
                    && displayTransport.equals(
                            appContext.getString(R.string.runtime_manager_stopped))) {
                displayTransport = "";
            }
        }
        if (mgrOperational
                && displayTransport != null
                && !displayTransport.isEmpty()) {
            if ("Manager unreachable".equals(displayTransport)
                    || displayTransport.equals(
                            appContext.getString(R.string.runtime_manager_stopped))
                    || displayTransport.equals(
                            appContext.getString(R.string.runtime_manager_stale_socket))) {
                displayTransport = "";
            }
        }
        RuntimeUiState state =
                new RuntimeUiState(
                        probeModel,
                        managerIndex,
                        install,
                        displayTransport,
                        provisionSummary,
                        longOpInFlight,
                        lastStatusWallMs,
                        TermuxApiPackageGate.isInstallInFlight(),
                        nativeInstallUiActive(),
                        TermuxBuildDepsGate.isInstallInFlight(),
                        automatedSetupActive,
                        updateAvailable,
                        pendingConnectUsbPath,
                        pendingDisconnectUsbPath,
                        connectSerialUiEnabled,
                        Collections.unmodifiableSet(new HashSet<>(termuxAuthLikelyUntilUnplug)),
                        mgrOperational,
                        managerStartAwaitingStatus,
                        managerStopInProgress);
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