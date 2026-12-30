package com.tb.serialusbmanager.usb;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UsbEnumerationJsonTest {

    @Test
    public void emptyDeviceList() throws Exception {
        UsbEnumeration enumeration = UsbEnumeration.empty();
        JSONObject root = UsbEnumerationJson.toJsonObject(enumeration);
        assertEquals(1, root.getInt("schema_version"));
        assertEquals(0, root.getJSONArray("devices").length());
    }

    @Test
    public void schemaVersionConstant() {
        assertEquals(1, UsbEnumeration.SCHEMA_VERSION);
    }

    @Test
    public void deviceSerialization_roundTripFields() throws Exception {
        EndpointRecord ep = new EndpointRecord(131, 2, 64, "in", "bulk");
        InterfaceRecord iface = new InterfaceRecord(0, 2, 2, 0, 1,
                Collections.singletonList(ep));
        DeviceRecord device = new DeviceRecord(
                "/dev/bus/usb/001/002", 0x239A, 0x8018, 239, 2, 1, 1,
                Collections.singletonList(iface));
        UsbEnumeration enumeration = new UsbEnumeration(1, Collections.singletonList(device));
        JSONObject root = UsbEnumerationJson.toJsonObject(enumeration);
        JSONObject d = root.getJSONArray("devices").getJSONObject(0);
        assertEquals("/dev/bus/usb/001/002", d.getString("path"));
        assertEquals(9114, d.getInt("vendor_id"));
        assertEquals(32792, d.getInt("product_id"));
        JSONObject i = d.getJSONArray("interfaces").getJSONObject(0);
        assertEquals(2, i.getInt("interface_class"));
        JSONObject e = i.getJSONArray("endpoints").getJSONObject(0);
        assertEquals("in", e.getString("direction"));
        assertEquals("bulk", e.getString("transfer_type"));
    }

    @Test
    public void deviceOrdering_inEnumerationPreserved() throws Exception {
        DeviceRecord b = new DeviceRecord("/dev/bus/usb/001/003", 1, 1, 0, 0, 0, 0,
                Collections.emptyList());
        DeviceRecord a = new DeviceRecord("/dev/bus/usb/001/002", 1, 1, 0, 0, 0, 0,
                Collections.emptyList());
        UsbEnumeration enumeration = new UsbEnumeration(1, Arrays.asList(a, b));
        JSONObject root = UsbEnumerationJson.toJsonObject(enumeration);
        assertEquals("/dev/bus/usb/001/002",
                root.getJSONArray("devices").getJSONObject(0).getString("path"));
        assertEquals("/dev/bus/usb/001/003",
                root.getJSONArray("devices").getJSONObject(1).getString("path"));
    }

    @Test
    public void compactJson_isSingleLine() {
        UsbEnumeration enumeration = UsbEnumeration.empty();
        String compact = UsbEnumerationJson.toJsonCompact(enumeration);
        assertFalse(compact.contains("\n"));
        assertTrue(compact.contains("\"schema_version\":1"));
    }
}