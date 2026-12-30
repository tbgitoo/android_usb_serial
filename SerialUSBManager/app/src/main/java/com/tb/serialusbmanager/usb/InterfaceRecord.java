package com.tb.serialusbmanager.usb;

import java.util.Collections;
import java.util.List;

public final class InterfaceRecord {
    public final int id;
    public final int interfaceClass;
    public final int interfaceSubclass;
    public final int interfaceProtocol;
    public final int endpointCount;
    public final List<EndpointRecord> endpoints;

    public InterfaceRecord(int id, int interfaceClass, int interfaceSubclass, int interfaceProtocol,
                           int endpointCount, List<EndpointRecord> endpoints) {
        this.id = id;
        this.interfaceClass = interfaceClass;
        this.interfaceSubclass = interfaceSubclass;
        this.interfaceProtocol = interfaceProtocol;
        this.endpointCount = endpointCount;
        this.endpoints = Collections.unmodifiableList(endpoints);
    }
}