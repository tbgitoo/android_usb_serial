package com.tb.serialusbmanager.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.tb.serialusbmanager.R;
import com.tb.serialusbmanager.runtime.RuntimeConstants;
import com.tb.serialusbmanager.runtime.RuntimeLastState;
import com.tb.serialusbmanager.runtime.RuntimePendingRequests;
import com.tb.serialusbmanager.runtime.RuntimeTransport;
import com.tb.serialusbmanager.runtime.TermuxRuntimePrerequisites;
import com.tb.serialusbmanager.transport.RequestIdValidator;

import org.json.JSONObject;

import java.util.UUID;

/** A10.1-I6 optional Arduino toolchain UI (USB runtime remains independent). */
public final class ArduinoUiCoordinator {

    public static final class ArduinoUiState {
        public final boolean transportReady;
        public final boolean probeAnswered;
        public final boolean healthy;
        public final boolean partialInstall;
        /** {@code ~/.local/bin/arduino-cli} present per {@code arduino_probe}. */
        public final boolean arduinoCliPresent;
        public final boolean longOpInFlight;
        public final String summary;
        public final String detail;
        /** Live install/repair line from {@code arduino-runtimectl-op.json}. */
        public final String progressLine;

        ArduinoUiState(
                boolean transportReady,
                boolean probeAnswered,
                boolean healthy,
                boolean partialInstall,
                boolean arduinoCliPresent,
                boolean longOpInFlight,
                String summary,
                String detail,
                String progressLine) {
            this.transportReady = transportReady;
            this.probeAnswered = probeAnswered;
            this.healthy = healthy;
            this.partialInstall = partialInstall;
            this.arduinoCliPresent = arduinoCliPresent;
            this.longOpInFlight = longOpInFlight;
            this.summary = summary;
            this.detail = detail;
            this.progressLine = progressLine;
        }
    }

    public interface Host {
        void onArduinoUiUpdate(ArduinoUiState state);
    }

    private static final long ARDUINO_OP_POLL_MS = 2500L;

    private final Context appContext;
    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean probeAnswered;
    private boolean healthy;
    private boolean partialInstall;
    private boolean arduinoCliPresent;
    private boolean longOpInFlight;
    private String pendingOp;
    private @Nullable String pendingRequestId;
    private String detail = "";
    private String progressLine = "";

    private final Runnable arduinoOpPoll =
            new Runnable() {
                @Override
                public void run() {
                    if (!longOpInFlight || !ctlReady()) {
                        return;
                    }
                    String rid = UUID.randomUUID().toString();
                    if (RequestIdValidator.isValidRequestId(rid)) {
                        RuntimeTransport.queryArduinoOperationRecord(appContext, rid);
                    }
                    if (longOpInFlight) {
                        mainHandler.postDelayed(this, ARDUINO_OP_POLL_MS);
                    }
                }
            };

    public ArduinoUiCoordinator(Context context, Host host) {
        this.appContext = context.getApplicationContext();
        this.host = host;
    }

    void onRuntimeSnapshot(RuntimeLastState.Snapshot snapshot) {
        if (snapshot.transportOutcome != RuntimeLastState.TransportOutcome.RECEIVED) {
            return;
        }
        if (RuntimeConstants.KIND_OPERATION_RECORD.equals(snapshot.kind)
                && snapshot.resultJson != null) {
            try {
                org.json.JSONObject wrapper = new org.json.JSONObject(snapshot.resultJson);
                if ("arduino".equals(wrapper.optString("domain"))) {
                    org.json.JSONObject opRec = wrapper.optJSONObject("op_record");
                    if (opRec != null) {
                        progressLine = ArduinoInstallProgressFormatter.format(appContext, opRec);
                        publish();
                    }
                }
            } catch (Exception ignored) {
                // keep last progress line
            }
            return;
        }
        if (snapshot.requestId == null || pendingRequestId == null) {
            return;
        }
        if (!pendingRequestId.equals(snapshot.requestId)) {
            return;
        }
        if (!RuntimeConstants.KIND_RUNTIME_RESULT.equals(snapshot.kind)) {
            return;
        }
        pendingRequestId = null;
        boolean wasLong = longOpInFlight;
        if (pendingOp != null && pendingOp.startsWith("arduino_")) {
            longOpInFlight = false;
            pendingOp = null;
            stopArduinoOpPolling();
            if (!snapshot.ok) {
                progressLine = appContext.getString(R.string.arduino_install_failed_short);
            } else {
                progressLine = "";
            }
        }
        if (snapshot.resultJson != null) {
            try {
                JSONObject result = new JSONObject(snapshot.resultJson);
                JSONObject probe =
                        result.optJSONObject("probe") != null
                                ? result.optJSONObject("probe")
                                : result;
                if (probe != null && probe.has("arduino_ctl_version")) {
                    healthy = probe.optBoolean("healthy", false);
                    partialInstall = probe.optBoolean("partial_installation", false);
                    arduinoCliPresent = readArduinoCliPresent(probe);
                    detail =
                            probe.optJSONArray("errors") != null
                                    ? probe.optJSONArray("errors").toString()
                                    : "";
                    probeAnswered = true;
                } else if (result.has("healthy") || result.has("installed")) {
                    healthy = result.optBoolean("healthy", snapshot.ok);
                    probeAnswered = true;
                }
            } catch (Exception ignored) {
                probeAnswered = true;
            }
        } else {
            probeAnswered = true;
        }
        publish();
        if (wasLong) {
            requestProbe();
        }
    }

    /** Same gate as USB ctl probe/install — independent of USB device attach. */
    private boolean ctlReady() {
        return TermuxRuntimePrerequisites.mayInvokeInstalledRuntimeCtl(appContext);
    }

    public void onResume() {
        refreshFromRuntimeState();
    }

    /** Call when RUNTIME panel reports valid install (async after provisioning). */
    public void onUsbRuntimeReady() {
        refreshFromRuntimeState();
    }

    private void refreshFromRuntimeState() {
        if (ctlReady()) {
            requestProbe();
        } else {
            publish();
        }
    }

    public void requestProbe() {
        dispatchShort("arduino_probe");
    }

    public boolean requestInstall() {
        return beginLong("arduino_install");
    }

    public boolean requestRepair() {
        return beginLong("arduino_repair");
    }

    private boolean beginLong(String op) {
        if (longOpInFlight || !ctlReady()) {
            return false;
        }
        String requestId = UUID.randomUUID().toString();
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            return false;
        }
        if (!RuntimeTransport.dispatchArduinoLong(appContext, requestId, op)) {
            return false;
        }
        pendingRequestId = requestId;
        pendingOp = op;
        longOpInFlight = true;
        progressLine = appContext.getString(R.string.arduino_install_in_progress);
        startArduinoOpPolling();
        publish();
        return true;
    }

    private void startArduinoOpPolling() {
        mainHandler.removeCallbacks(arduinoOpPoll);
        mainHandler.postDelayed(arduinoOpPoll, 600L);
    }

    private void stopArduinoOpPolling() {
        mainHandler.removeCallbacks(arduinoOpPoll);
    }

    private void dispatchShort(String op) {
        if (!ctlReady()) {
            publish();
            return;
        }
        String requestId = UUID.randomUUID().toString();
        if (!RuntimeTransport.dispatchArduinoShort(appContext, requestId, op)) {
            publish();
            return;
        }
        pendingRequestId = requestId;
        pendingOp = op;
        RuntimePendingRequests.registerShortOp(requestId);
        publish();
    }

    private static boolean readArduinoCliPresent(JSONObject probe) {
        JSONObject installed = probe.optJSONObject("installed");
        if (installed == null) {
            return false;
        }
        JSONObject cli = installed.optJSONObject("arduino_cli");
        return cli != null && cli.optBoolean("present", false);
    }

    private void publish() {
        boolean transportReady = ctlReady();
        String summary;
        if (!transportReady) {
            summary = appContext.getString(R.string.arduino_transport_unavailable);
        } else if (longOpInFlight) {
            summary = appContext.getString(R.string.arduino_install_in_progress);
        } else if (!probeAnswered) {
            summary = appContext.getString(R.string.arduino_status_unknown);
        } else if (healthy) {
            summary = appContext.getString(R.string.arduino_status_valid);
        } else if (partialInstall) {
            summary = appContext.getString(R.string.arduino_status_incomplete);
        } else {
            summary = appContext.getString(R.string.arduino_status_not_installed);
        }
        host.onArduinoUiUpdate(
                new ArduinoUiState(
                        transportReady,
                        probeAnswered,
                        healthy,
                        partialInstall,
                        arduinoCliPresent,
                        longOpInFlight,
                        summary,
                        detail,
                        progressLine));
    }
}