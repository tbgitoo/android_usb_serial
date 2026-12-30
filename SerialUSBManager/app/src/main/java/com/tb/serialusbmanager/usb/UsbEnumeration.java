package com.tb.serialusbmanager.usb;

import java.util.Collections;
import java.util.List;

public final class UsbEnumeration {
    public static final int SCHEMA_VERSION = 1;

    public final int schemaVersion;
    public final List<DeviceRecord> devices;

    public UsbEnumeration(int schemaVersion, List<DeviceRecord> devices) {
        this.schemaVersion = schemaVersion;
        this.devices = Collections.unmodifiableList(devices);
    }

    public static UsbEnumeration empty() {
        return new UsbEnumeration(SCHEMA_VERSION, Collections.emptyList());
    }
}