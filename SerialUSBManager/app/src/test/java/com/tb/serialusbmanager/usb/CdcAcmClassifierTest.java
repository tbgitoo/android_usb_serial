package com.tb.serialusbmanager.usb;

import org.json.JSONException;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CdcAcmClassifierTest {

    @Test
    public void cpxFixture_isCdcAcmCandidate() throws Exception {
        UsbEnumeration e = UsbEnumerationJson.parse(
                FixtureSupport.readFixture("fixtures/usb_enumeration_cpx_application_v1.json"));
        EnumerationClassification result = CdcAcmClassifier.classify(e);
        assertEquals(1, result.devices.size());
        DeviceClassification d = result.devices.get(0);
        assertTrue(d.isCdcAcmCandidate());
        assertEquals("/dev/bus/usb/001/002", d.device.path);
        assertEquals(CdcAcmClassifier.CPX_VENDOR_ID, d.device.vendorId);
        assertEquals(CdcAcmClassifier.CPX_PRODUCT_ID, d.device.productId);
        assertEquals(0, d.communicationInterfaceId);
        assertEquals(1, d.dataInterfaceId);
        assertEquals(1, result.cdcAcmCandidates().size());
    }

    @Test
    public void emptyBus_noCandidates() throws Exception {
        UsbEnumeration e = UsbEnumerationJson.parse(
                FixtureSupport.readFixture("fixtures/usb_enumeration_empty_v1.json"));
        EnumerationClassification result = CdcAcmClassifier.classify(e);
        assertTrue(result.devices.isEmpty());
        assertTrue(result.cdcAcmCandidates().isEmpty());
    }

    @Test
    public void hidOnly_notSerialCapable() throws Exception {
        UsbEnumeration e = UsbEnumerationJson.parse(
                FixtureSupport.readFixture("fixtures/usb_enumeration_hid_only_v1.json"));
        DeviceClassification d = CdcAcmClassifier.classify(e).devices.get(0);
        assertFalse(d.isCdcAcmCandidate());
        assertEquals(SerialCapability.NOT_SERIAL_CAPABLE, d.capability);
    }

    @Test
    public void miscDeviceClass_withoutCdcInterfaces_notCapable() throws Exception {
        UsbEnumeration e = UsbEnumerationJson.parse(
                FixtureSupport.readFixture("fixtures/usb_enumeration_misc_device_class_only_v1.json"));
        DeviceClassification d = CdcAcmClassifier.classify(e).devices.get(0);
        assertFalse(d.isCdcAcmCandidate());
        assertEquals(0x239A, d.device.vendorId);
    }

    @Test
    public void multipleDevices_classifiesIndependently() throws Exception {
        UsbEnumeration e = UsbEnumerationJson.parse(
                FixtureSupport.readFixture("fixtures/usb_enumeration_cpx_plus_hid_v1.json"));
        EnumerationClassification result = CdcAcmClassifier.classify(e);
        assertEquals(2, result.devices.size());
        assertEquals(1, result.cdcAcmCandidates().size());
        assertEquals("/dev/bus/usb/001/002", result.cdcAcmCandidates().get(0).device.path);
        assertEquals(SerialCapability.NOT_SERIAL_CAPABLE, result.devices.get(1).capability);
    }

    @Test
    public void commWithoutData_notCapable() {
        InterfaceRecord comm = new InterfaceRecord(0, 2, 2, 0, 0, java.util.Collections.emptyList());
        DeviceRecord device = new DeviceRecord("/dev/bus/usb/001/009", 1, 1, 0, 0, 0, 1,
                java.util.Collections.singletonList(comm));
        assertFalse(CdcAcmClassifier.classifyDevice(device).isCdcAcmCandidate());
    }

    @Test
    public void dataWithoutComm_notCapable() {
        InterfaceRecord data = new InterfaceRecord(1, 10, 0, 0, 0, java.util.Collections.emptyList());
        DeviceRecord device = new DeviceRecord("/dev/bus/usb/001/010", 1, 1, 0, 0, 0, 1,
                java.util.Collections.singletonList(data));
        assertFalse(CdcAcmClassifier.classifyDevice(device).isCdcAcmCandidate());
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullEnumeration_rejected() {
        CdcAcmClassifier.classify(null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void wrongSchemaVersion_rejected() {
        UsbEnumeration e = new UsbEnumeration(99, java.util.Collections.emptyList());
        CdcAcmClassifier.classify(e);
    }

    @Test(expected = JSONException.class)
    public void malformedJson_rejected() throws Exception {
        UsbEnumerationJson.parse("{not-json");
    }

    @Test(expected = JSONException.class)
    public void unsupportedSchemaInJson_rejected() throws Exception {
        UsbEnumerationJson.parse("{\"schema_version\":2,\"devices\":[]}");
    }

    /**
     * Optional live validation: run with {@code SERIALUSB_LIVE_JSON=/path/to/serialusb-list.out}.
     */
    @Test
    public void optionalLiveSerialusbListFile() throws Exception {
        String path = System.getenv("SERIALUSB_LIVE_JSON");
        if (path == null || path.isEmpty()) {
            return;
        }
        String json = new String(Files.readAllBytes(Paths.get(path)));
        EnumerationClassification result = CdcAcmClassifier.classify(UsbEnumerationJson.parse(json));
        if (json.contains("\"vendor_id\":9114")) {
            assertFalse(result.cdcAcmCandidates().isEmpty());
        }
    }
}