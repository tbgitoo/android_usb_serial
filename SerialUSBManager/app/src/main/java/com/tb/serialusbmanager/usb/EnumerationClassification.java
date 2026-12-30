package com.tb.serialusbmanager.usb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Classification of all devices in one {@link UsbEnumeration} snapshot. */
public final class EnumerationClassification {

    public final int schemaVersion;
    public final List<DeviceClassification> devices;

    public EnumerationClassification(int schemaVersion, List<DeviceClassification> devices) {
        this.schemaVersion = schemaVersion;
        this.devices = Collections.unmodifiableList(devices);
    }

    public List<DeviceClassification> cdcAcmCandidates() {
        List<DeviceClassification> out = new ArrayList<>();
        for (DeviceClassification d : devices) {
            if (d.isCdcAcmCandidate()) {
                out.add(d);
            }
        }
        return Collections.unmodifiableList(out);
    }
}