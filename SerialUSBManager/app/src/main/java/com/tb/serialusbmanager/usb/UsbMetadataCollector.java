package com.tb.serialusbmanager.usb;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Permission-free USB descriptor snapshot via {@link UsbManager#getDeviceList()} only.
 */
public final class UsbMetadataCollector {

    private UsbMetadataCollector() {
    }

    public static UsbEnumeration collect(UsbManager usbManager) {
        if (usbManager == null) {
            return UsbEnumeration.empty();
        }
        Map<String, UsbDevice> deviceMap = usbManager.getDeviceList();
        if (deviceMap == null || deviceMap.isEmpty()) {
            return UsbEnumeration.empty();
        }
        TreeMap<String, UsbDevice> sorted = new TreeMap<>(deviceMap);
        List<DeviceRecord> devices = new ArrayList<>(sorted.size());
        for (UsbDevice device : sorted.values()) {
            if (device == null) {
                continue;
            }
            devices.add(collectDevice(device));
        }
        return new UsbEnumeration(UsbEnumeration.SCHEMA_VERSION, devices);
    }

    private static DeviceRecord collectDevice(UsbDevice device) {
        int interfaceCount = device.getInterfaceCount();
        List<InterfaceRecord> interfaces = new ArrayList<>(interfaceCount);
        for (int i = 0; i < interfaceCount; i++) {
            UsbInterface iface = device.getInterface(i);
            if (iface != null) {
                interfaces.add(collectInterface(iface));
            }
        }
        return new DeviceRecord(
                device.getDeviceName(),
                device.getVendorId(),
                device.getProductId(),
                device.getDeviceClass(),
                device.getDeviceSubclass(),
                device.getDeviceProtocol(),
                interfaceCount,
                interfaces
        );
    }

    private static InterfaceRecord collectInterface(UsbInterface iface) {
        int endpointCount = iface.getEndpointCount();
        List<EndpointRecord> endpoints = new ArrayList<>(endpointCount);
        for (int e = 0; e < endpointCount; e++) {
            UsbEndpoint ep = iface.getEndpoint(e);
            if (ep != null) {
                endpoints.add(collectEndpoint(ep));
            }
        }
        return new InterfaceRecord(
                iface.getId(),
                iface.getInterfaceClass(),
                iface.getInterfaceSubclass(),
                iface.getInterfaceProtocol(),
                endpointCount,
                endpoints
        );
    }

    private static EndpointRecord collectEndpoint(UsbEndpoint ep) {
        return new EndpointRecord(
                ep.getAddress(),
                ep.getAttributes(),
                ep.getMaxPacketSize(),
                EndpointMapper.directionFromEndpoint(ep),
                EndpointMapper.transferTypeFromEndpoint(ep)
        );
    }
}