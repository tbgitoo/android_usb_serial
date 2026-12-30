package com.tb.serialusbmanager.usb;

/**
 * Per-device Stage 1 classification. {@link DeviceRecord} is the authoritative identity/metadata
 * from {@code usb_enumeration} v1 (unchanged schema).
 */
public final class DeviceClassification {

    public final DeviceRecord device;
    public final SerialCapability capability;
    /** CDC communication (ACM) interface id, or {@code -1} if not a candidate. */
    public final int communicationInterfaceId;
    /** CDC data interface id, or {@code -1} if not a candidate. */
    public final int dataInterfaceId;

    DeviceClassification(DeviceRecord device, SerialCapability capability,
            int communicationInterfaceId, int dataInterfaceId) {
        this.device = device;
        this.capability = capability;
        this.communicationInterfaceId = communicationInterfaceId;
        this.dataInterfaceId = dataInterfaceId;
    }

    public static DeviceClassification candidate(DeviceRecord device, int commIfaceId, int dataIfaceId) {
        return new DeviceClassification(device, SerialCapability.CDC_ACM_CANDIDATE,
                commIfaceId, dataIfaceId);
    }

    public static DeviceClassification notCapable(DeviceRecord device) {
        return new DeviceClassification(device, SerialCapability.NOT_SERIAL_CAPABLE, -1, -1);
    }

    public boolean isCdcAcmCandidate() {
        return capability == SerialCapability.CDC_ACM_CANDIDATE;
    }
}