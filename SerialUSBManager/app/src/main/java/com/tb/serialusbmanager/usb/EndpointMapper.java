package com.tb.serialusbmanager.usb;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbEndpoint;

/**
 * Maps USB endpoint fields to stable string labels for {@code usb_enumeration} v1.
 */
public final class EndpointMapper {

    private EndpointMapper() {
    }

    public static String directionFromEndpoint(UsbEndpoint endpoint) {
        int dir = endpoint.getAddress() & UsbConstants.USB_ENDPOINT_DIR_MASK;
        if (dir == UsbConstants.USB_DIR_IN) {
            return "in";
        }
        if (dir == UsbConstants.USB_DIR_OUT) {
            return "out";
        }
        return "unknown";
    }

    public static String transferTypeFromEndpoint(UsbEndpoint endpoint) {
        return transferTypeFromAttributes(endpoint.getAttributes());
    }

    public static String transferTypeFromAttributes(int attributes) {
        int transferType = attributes & UsbConstants.USB_ENDPOINT_XFERTYPE_MASK;
        switch (transferType) {
            case UsbConstants.USB_ENDPOINT_XFER_CONTROL:
                return "control";
            case UsbConstants.USB_ENDPOINT_XFER_ISOC:
                return "isochronous";
            case UsbConstants.USB_ENDPOINT_XFER_BULK:
                return "bulk";
            case UsbConstants.USB_ENDPOINT_XFER_INT:
                return "interrupt";
            default:
                return "unknown";
        }
    }

    public static String directionFromAddress(int address) {
        int dir = address & UsbConstants.USB_ENDPOINT_DIR_MASK;
        if (dir == UsbConstants.USB_DIR_IN) {
            return "in";
        }
        if (dir == UsbConstants.USB_DIR_OUT) {
            return "out";
        }
        return "unknown";
    }
}