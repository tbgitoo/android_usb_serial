package com.tb.serialusbmanager;

import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.tb.serialusbmanager.usb.DeviceRecord;
import com.tb.serialusbmanager.usb.EndpointRecord;
import com.tb.serialusbmanager.usb.InterfaceRecord;
import com.tb.serialusbmanager.usb.UsbEnumeration;
import com.tb.serialusbmanager.usb.UsbEnumerationJson;
import com.tb.serialusbmanager.usb.UsbMetadataCollector;

public class MainActivity extends AppCompatActivity {

    private TextView deviceCountView;
    private TextView errorView;
    private TextView emptyView;
    private ScrollView scrollDevices;
    private LinearLayout deviceListContainer;

    private @Nullable UsbEnumeration currentEnumeration;
    private boolean usbReceiverRegistered;

    private final BroadcastReceiver usbChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshEnumeration();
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

        MaterialButton refreshButton = findViewById(R.id.button_refresh);
        refreshButton.setOnClickListener(v -> refreshEnumeration());

        MaterialButton copyJsonButton = findViewById(R.id.button_copy_json);
        copyJsonButton.setOnClickListener(v -> copyJsonToClipboard());

        refreshEnumeration();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerUsbReceiver();
        refreshEnumeration();
    }

    @Override
    protected void onPause() {
        unregisterUsbReceiver();
        super.onPause();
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
            renderEnumeration(currentEnumeration);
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

    private void renderEnumeration(UsbEnumeration enumeration) {
        int count = enumeration.devices.size();
        deviceCountView.setText(getString(R.string.device_count, count));
        deviceListContainer.removeAllViews();

        if (count == 0) {
            emptyView.setVisibility(View.VISIBLE);
            scrollDevices.setVisibility(View.GONE);
            return;
        }

        emptyView.setVisibility(View.GONE);
        scrollDevices.setVisibility(View.VISIBLE);

        float density = getResources().getDisplayMetrics().density;
        int padH = (int) (16 * density);
        int padV = (int) (8 * density);
        int sectionPad = (int) (4 * density);

        for (DeviceRecord device : enumeration.devices) {
            deviceListContainer.addView(buildDeviceSection(device, padH, padV, sectionPad));
        }
    }

    private View buildDeviceSection(DeviceRecord device, int padH, int padV, int sectionPad) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(padH, padV, padH, padV);

        TextView heading = new TextView(this);
        heading.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        heading.setText(device.vidPidHex());
        block.addView(heading);

        addBodyLine(block, getString(R.string.label_path, device.path), sectionPad);
        addBodyLine(block, getString(R.string.label_device_class,
                device.deviceClass, device.deviceSubclass, device.deviceProtocol), sectionPad);

        TextView ifaceTitle = new TextView(this);
        ifaceTitle.setPadding(0, sectionPad * 2, 0, sectionPad);
        ifaceTitle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        ifaceTitle.setText(R.string.label_interfaces);
        block.addView(ifaceTitle);

        for (InterfaceRecord iface : device.interfaces) {
            addBodyLine(block, getString(R.string.label_interface,
                    iface.id, iface.interfaceClass, iface.interfaceSubclass, iface.interfaceProtocol),
                    sectionPad);
            for (EndpointRecord ep : iface.endpoints) {
                addBodyLine(block, getString(R.string.label_endpoint,
                        ep.address, ep.direction, ep.transferType, ep.maxPacketSize, ep.attributes),
                        sectionPad + sectionPad);
            }
        }

        View divider = new View(this);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (1 * getResources().getDisplayMetrics().density)));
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