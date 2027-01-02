package com.tb.serialusbmanager.transport;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbManager;
import android.util.Log;

import com.tb.serialusbmanager.usb.UsbEnumeration;
import com.tb.serialusbmanager.usb.UsbMetadataCollector;

import org.json.JSONException;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Production A4-T: permission-free USB metadata → Termux RUN_COMMAND envelope. */
public final class SerialUsbListRequestReceiver extends BroadcastReceiver {

    private static final String TAG = "SerialUsbListRecv";

    public static final String ACTION_USB_METADATA_LIST_REQUEST =
            "com.tb.serialusbmanager.transport.USB_METADATA_LIST_REQUEST";

    public static final String EXTRA_REQUEST_ID =
            "com.tb.serialusbmanager.extra.REQUEST_ID";

    public static final String EXTRA_PROVISION_BATCH =
        "com.tb.serialusbmanager.extra.PROVISION_BATCH";

    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_USB_METADATA_LIST_REQUEST.equals(intent.getAction())) {
            return;
        }
        String requestId = intent.getStringExtra(EXTRA_REQUEST_ID);
        String provisionBatch = intent.getStringExtra(EXTRA_PROVISION_BATCH);
        if (!RequestIdValidator.isValidRequestId(requestId)) {
            Log.w(TAG, "ignored broadcast: invalid or missing request_id");
            return;
        }
        final PendingResult pending = goAsync();
        Context appContext = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                handleListRequest(appContext, requestId, provisionBatch);
            } finally {
                pending.finish();
            }
        });
    }

    static void handleListRequest(
            Context context, String requestId, String provisionBatch) {
        if (!UsbMetadataTransportGate.mayDeliverToTermux(provisionBatch)) {
            // Manager Stage-1 still polls serialusb-list while the APK is backgrounded; gate is
            // correct — default log level is DEBUG so logcat stays quiet after leaving the app.
            Log.d(TAG, "ignored list request (background): id=" + requestId);
            return;
        }
        String envelope;
        try {
            UsbManager usbManager = context.getSystemService(UsbManager.class);
            UsbEnumeration enumeration = UsbMetadataCollector.collect(usbManager);
            envelope = SerialUsbResponseEnvelope.successJson(requestId, enumeration);
        } catch (Exception e) {
            Log.e(TAG, "enumeration failed: " + e, e);
            try {
                envelope = SerialUsbResponseEnvelope.errorJson(
                        requestId, "android_enumeration_failure", e.getMessage() != null
                                ? e.getMessage() : "enumeration failed");
            } catch (JSONException je) {
                Log.e(TAG, "failed to build error envelope", je);
                return;
            }
        }
        if (!TermuxRunCommandTransport.sendEnvelope(context, requestId, envelope)) {
            Log.e(TAG, "RUN_COMMAND dispatch failed for request_id=" + requestId);
        }
    }
}