package com.tb.serialusbmanager.usb;

import java.util.Collections;
import java.util.List;

public final class DeviceRecord {
    public final String path;
    public final int vendorId;
    public final int productId;
    public final int deviceClass;
    public final int deviceSubclass;
    public final int deviceProtocol;
    public final int interfaceCount;
    public final List<InterfaceRecord> interfaces;

    public DeviceRecord(String path, int vendorId, int productId, int deviceClass,
                        int deviceSubclass, int deviceProtocol, int interfaceCount,
                        List<InterfaceRecord> interfaces) {
        this.path = path;
        this.vendorId = vendorId;
        this.productId = productId;
        this.deviceClass = deviceClass;
        this.deviceSubclass = deviceSubclass;
        this.deviceProtocol = deviceProtocol;
        this.interfaceCount = interfaceCount;
        this.interfaces = Collections.unmodifiableList(interfaces);
    }

    public String vidPidHex() {
        return String.format("%04X:%04X", vendorId & 0xFFFF, productId & 0xFFFF);
    }
}