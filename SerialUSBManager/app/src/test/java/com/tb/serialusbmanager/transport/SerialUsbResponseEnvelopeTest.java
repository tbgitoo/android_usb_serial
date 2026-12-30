package com.tb.serialusbmanager.transport;

import com.tb.serialusbmanager.usb.DeviceRecord;
import com.tb.serialusbmanager.usb.UsbEnumeration;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SerialUsbResponseEnvelopeTest {

    private static final String RID = "550e8400-e29b-41d4-a716-446655440000";

    @Test
    public void successEnvelope_roundTrip() throws Exception {
        UsbEnumeration empty = UsbEnumeration.empty();
        String json = SerialUsbResponseEnvelope.successJson(RID, empty);
        SerialUsbResponseEnvelope.Parsed p = SerialUsbResponseEnvelope.parse(json);
        assertTrue(p.ok);
        assertEquals(RID, p.requestId);
        assertEquals(0, p.metadata.getJSONArray("devices").length());
    }

    @Test
    public void errorEnvelope_roundTrip() throws Exception {
        String json = SerialUsbResponseEnvelope.errorJson(RID, "android_enumeration_failure", "boom");
        SerialUsbResponseEnvelope.Parsed p = SerialUsbResponseEnvelope.parse(json);
        assertFalse(p.ok);
        assertEquals("android_enumeration_failure", p.errorCode);
    }

    @Test
    public void rejectsMalformedAndSchema() throws Exception {
        try {
            SerialUsbResponseEnvelope.parse("{not json");
            throw new AssertionError("expected failure");
        } catch (Exception expected) {
            // JSONException
        }
        String badSchema = SerialUsbResponseEnvelope.successJson(RID, UsbEnumeration.empty())
                .replace("\"schema_version\":1", "\"schema_version\":99");
        try {
            SerialUsbResponseEnvelope.parse(badSchema);
            throw new AssertionError("expected schema failure");
        } catch (Exception expected) {
            // JSONException unsupported schema_version
        }
    }

    @Test
    public void rejectsIdMismatchInParse() throws Exception {
        String json = SerialUsbResponseEnvelope.successJson(RID, UsbEnumeration.empty());
        JSONObject root = new JSONObject(json);
        root.put("request_id", "6ba7b810-9dad-11d1-80b4-00c04fd430c8");
        try {
            SerialUsbResponseEnvelope.parse(root.toString());
            throw new AssertionError("expected invalid request_id");
        } catch (Exception expected) {
            // ok
        }
    }

    @Test
    public void emptyDeviceList_success() throws Exception {
        DeviceRecord d = new DeviceRecord("/dev/bus/usb/001/002", 0x239A, 0x8018, 239, 2, 1, 0,
                Collections.emptyList());
        UsbEnumeration e = new UsbEnumeration(1, Collections.singletonList(d));
        SerialUsbResponseEnvelope.Parsed p =
                SerialUsbResponseEnvelope.parse(SerialUsbResponseEnvelope.successJson(RID, e));
        assertEquals(9114, p.metadata.getJSONArray("devices").getJSONObject(0).getInt("vendor_id"));
    }

    @Test
    public void oversizedRejected() throws Exception {
        char[] pad = new char[SerialUsbResponseEnvelope.MAX_ENVELOPE_BYTES + 10];
        java.util.Arrays.fill(pad, ' ');
        try {
            SerialUsbResponseEnvelope.parse(new String(pad));
            throw new AssertionError("expected oversized");
        } catch (Exception expected) {
            // ok
        }
    }
}