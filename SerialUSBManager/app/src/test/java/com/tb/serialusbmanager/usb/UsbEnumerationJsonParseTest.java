package com.tb.serialusbmanager.usb;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UsbEnumerationJsonParseTest {

    @Test
    public void roundTrip_compactCpxFixture() throws Exception {
        String raw = FixtureSupport.readFixture("fixtures/usb_enumeration_cpx_application_v1.json");
        UsbEnumeration parsed = UsbEnumerationJson.parse(raw);
        assertEquals(1, parsed.devices.size());
        assertEquals(9114, parsed.devices.get(0).vendorId);
        String again = UsbEnumerationJson.toJsonCompact(parsed);
        UsbEnumeration reparsed = UsbEnumerationJson.parse(again);
        assertEquals(parsed.devices.get(0).path, reparsed.devices.get(0).path);
        assertEquals(parsed.devices.get(0).interfaces.size(),
                reparsed.devices.get(0).interfaces.size());
    }
}