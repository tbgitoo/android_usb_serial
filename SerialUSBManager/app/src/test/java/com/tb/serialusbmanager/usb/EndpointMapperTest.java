package com.tb.serialusbmanager.usb;

import android.hardware.usb.UsbConstants;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class EndpointMapperTest {

    @Test
    public void directionFromAddress_inEndpoint() {
        int address = 0x83;
        assertEquals("in", EndpointMapper.directionFromAddress(address));
    }

    @Test
    public void directionFromAddress_outEndpoint() {
        int address = 0x02;
        assertEquals("out", EndpointMapper.directionFromAddress(address));
    }

    @Test
    public void transferType_bulk() {
        int attributes = UsbConstants.USB_ENDPOINT_XFER_BULK;
        assertEquals("bulk", EndpointMapper.transferTypeFromAttributes(attributes));
    }

    @Test
    public void transferType_interrupt() {
        int attributes = UsbConstants.USB_ENDPOINT_XFER_INT;
        assertEquals("interrupt", EndpointMapper.transferTypeFromAttributes(attributes));
    }

    @Test
    public void transferType_control() {
        assertEquals("control", EndpointMapper.transferTypeFromAttributes(
                UsbConstants.USB_ENDPOINT_XFER_CONTROL));
    }

    @Test
    public void transferType_isochronous() {
        assertEquals("isochronous", EndpointMapper.transferTypeFromAttributes(
                UsbConstants.USB_ENDPOINT_XFER_ISOC));
    }
}