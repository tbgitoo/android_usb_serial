package com.tb.serialusbmanager.usb;

import java.util.ArrayList;
import java.util.List;

/**
 * Classifies {@link UsbEnumeration} v1 devices for Stage 1 CDC-ACM candidacy using interface
 * descriptors only (USB CDC PSTN subclass ACM + CDC data class).
 */
public final class CdcAcmClassifier {

    /** USB communications device class. */
    public static final int USB_CLASS_COMMUNICATIONS = 0x02;
    /** CDC ACM subclass. */
    public static final int USB_CDC_ACM_SUBCLASS = 0x02;
    /** USB CDC data class. */
    public static final int USB_CLASS_CDC_DATA = 0x0A;

    public static final int CPX_VENDOR_ID = 0x239A;
    public static final int CPX_PRODUCT_ID = 0x8018;

    private CdcAcmClassifier() {
    }

    public static EnumerationClassification classify(UsbEnumeration enumeration) {
        if (enumeration == null) {
            throw new IllegalArgumentException("enumeration is null");
        }
        if (enumeration.schemaVersion != UsbEnumeration.SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported schema_version: " + enumeration.schemaVersion);
        }
        List<DeviceClassification> results = new ArrayList<>(enumeration.devices.size());
        for (DeviceRecord device : enumeration.devices) {
            results.add(classifyDevice(device));
        }
        return new EnumerationClassification(enumeration.schemaVersion, results);
    }

    static DeviceClassification classifyDevice(DeviceRecord device) {
        if (device == null) {
            throw new IllegalArgumentException("device is null");
        }
        int commId = -1;
        int dataId = -1;
        for (InterfaceRecord iface : device.interfaces) {
            if (isCdcAcmCommunication(iface)) {
                if (commId < 0) {
                    commId = iface.id;
                }
            }
            if (isCdcData(iface)) {
                if (dataId < 0) {
                    dataId = iface.id;
                }
            }
        }
        if (commId >= 0 && dataId >= 0) {
            return DeviceClassification.candidate(device, commId, dataId);
        }
        return DeviceClassification.notCapable(device);
    }

    static boolean isCdcAcmCommunication(InterfaceRecord iface) {
        return iface.interfaceClass == USB_CLASS_COMMUNICATIONS
                && iface.interfaceSubclass == USB_CDC_ACM_SUBCLASS;
    }

    static boolean isCdcData(InterfaceRecord iface) {
        return iface.interfaceClass == USB_CLASS_CDC_DATA;
    }
}