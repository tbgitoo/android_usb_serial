package com.tb.serialusbmanager.ui;

import android.content.Context;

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
        public final boolean longOpInFlight;
        public final String summary;
        public final String detail;

        ArduinoUiState(
                boolean transportReady,
                boolean probeAnswered,
                boolean healthy,
                boolean partialInstall,
                boolean longOpInFlight,
                String summary,
                String detail) {
            this.transportReady = transportReady;
            this.probeAnswered = probeAnswered;
            this.healthy = healthy;
            this.partialInstall = partialInstall;
            this.longOpInFlight = longOpInFlight;
            this.summary = summary;
            this.detail = detail;
        }
    }

    public interface Host {
        void onArduinoUiUpdate(ArduinoUiState state);
    }

    private final Context appContext;
    private final Host host;

    private boolean probeAnswered;
    private boolean healthy;
    private boolean partialInstall;
    private boolean longOpInFlight;
    private String pendingOp;
    private @Nullable String pendingRequestId;
    private String detail = "";

    public ArduinoUiCoordinator(Context context, Host host) {
        this.appContext = context.getApplicationContext();
        this.host = host;
    }

    void onRuntimeSnapshot(RuntimeLastState.Snapshot snapshot) {
        if (snapshot.requestId == null || pendingRequestId == null) {
            return;
        }
        if (!pendingRequestId.equals(snapshot.requestId)) {
            return;
        }
        if (snapshot.transportOutcome != RuntimeLastState.TransportOutcome.RECEIVED) {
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

    public void requestVerify() {
        dispatchShort("arduino_verify");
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
        publish();
        return true;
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
                        longOpInFlight,
                        summary,
                        detail));
    }
}