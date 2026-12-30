package com.tb.serialusbmanager.usb;

public final class EndpointRecord {
    public final int address;
    public final int attributes;
    public final int maxPacketSize;
    public final String direction;
    public final String transferType;

    public EndpointRecord(int address, int attributes, int maxPacketSize, String direction,
                          String transferType) {
        this.address = address;
        this.attributes = attributes;
        this.maxPacketSize = maxPacketSize;
        this.direction = direction;
        this.transferType = transferType;
    }
}