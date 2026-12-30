package com.tb.serialusbmanager.usb;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class UsbEnumerationJson {

    private UsbEnumerationJson() {
    }

    public static UsbEnumeration parse(String json) throws JSONException {
        if (json == null || json.trim().isEmpty()) {
            throw new JSONException("empty json");
        }
        return parseObject(new JSONObject(json));
    }

    public static UsbEnumeration parseObject(JSONObject root) throws JSONException {
        int schemaVersion = root.getInt("schema_version");
        if (schemaVersion != UsbEnumeration.SCHEMA_VERSION) {
            throw new JSONException("unsupported schema_version: " + schemaVersion);
        }
        JSONArray devicesArray = root.getJSONArray("devices");
        java.util.List<DeviceRecord> devices = new java.util.ArrayList<>(devicesArray.length());
        for (int i = 0; i < devicesArray.length(); i++) {
            devices.add(parseDevice(devicesArray.getJSONObject(i)));
        }
        return new UsbEnumeration(schemaVersion, devices);
    }

    private static DeviceRecord parseDevice(JSONObject o) throws JSONException {
        JSONArray interfacesArray = o.getJSONArray("interfaces");
        java.util.List<InterfaceRecord> interfaces = new java.util.ArrayList<>(interfacesArray.length());
        for (int i = 0; i < interfacesArray.length(); i++) {
            interfaces.add(parseInterface(interfacesArray.getJSONObject(i)));
        }
        return new DeviceRecord(
                o.getString("path"),
                o.getInt("vendor_id"),
                o.getInt("product_id"),
                o.getInt("device_class"),
                o.getInt("device_subclass"),
                o.getInt("device_protocol"),
                o.getInt("interface_count"),
                interfaces
        );
    }

    private static InterfaceRecord parseInterface(JSONObject o) throws JSONException {
        JSONArray endpointsArray = o.getJSONArray("endpoints");
        java.util.List<EndpointRecord> endpoints = new java.util.ArrayList<>(endpointsArray.length());
        for (int i = 0; i < endpointsArray.length(); i++) {
            endpoints.add(parseEndpoint(endpointsArray.getJSONObject(i)));
        }
        return new InterfaceRecord(
                o.getInt("id"),
                o.getInt("interface_class"),
                o.getInt("interface_subclass"),
                o.getInt("interface_protocol"),
                o.getInt("endpoint_count"),
                endpoints
        );
    }

    private static EndpointRecord parseEndpoint(JSONObject o) throws JSONException {
        return new EndpointRecord(
                o.getInt("address"),
                o.getInt("attributes"),
                o.getInt("max_packet_size"),
                o.getString("direction"),
                o.getString("transfer_type")
        );
    }

    public static String toJson(UsbEnumeration enumeration) {
        try {
            return toJsonObject(enumeration).toString(2);
        } catch (JSONException e) {
            throw new IllegalStateException("Failed to serialize usb_enumeration", e);
        }
    }

    /** Single-line JSON for ContentProvider / shell transport. */
    public static String toJsonCompact(UsbEnumeration enumeration) {
        try {
            return toJsonObject(enumeration).toString();
        } catch (JSONException e) {
            throw new IllegalStateException("Failed to serialize usb_enumeration", e);
        }
    }

    public static JSONObject toJsonObject(UsbEnumeration enumeration) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schema_version", enumeration.schemaVersion);
        JSONArray devicesArray = new JSONArray();
        for (DeviceRecord device : enumeration.devices) {
            devicesArray.put(deviceToJson(device));
        }
        root.put("devices", devicesArray);
        return root;
    }

    private static JSONObject deviceToJson(DeviceRecord device) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("path", device.path);
        o.put("vendor_id", device.vendorId);
        o.put("product_id", device.productId);
        o.put("device_class", device.deviceClass);
        o.put("device_subclass", device.deviceSubclass);
        o.put("device_protocol", device.deviceProtocol);
        o.put("interface_count", device.interfaceCount);
        JSONArray interfaces = new JSONArray();
        for (InterfaceRecord iface : device.interfaces) {
            interfaces.put(interfaceToJson(iface));
        }
        o.put("interfaces", interfaces);
        return o;
    }

    private static JSONObject interfaceToJson(InterfaceRecord iface) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", iface.id);
        o.put("interface_class", iface.interfaceClass);
        o.put("interface_subclass", iface.interfaceSubclass);
        o.put("interface_protocol", iface.interfaceProtocol);
        o.put("endpoint_count", iface.endpointCount);
        JSONArray endpoints = new JSONArray();
        for (EndpointRecord ep : iface.endpoints) {
            endpoints.put(endpointToJson(ep));
        }
        o.put("endpoints", endpoints);
        return o;
    }

    private static JSONObject endpointToJson(EndpointRecord ep) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("address", ep.address);
        o.put("attributes", ep.attributes);
        o.put("max_packet_size", ep.maxPacketSize);
        o.put("direction", ep.direction);
        o.put("transfer_type", ep.transferType);
        return o;
    }
}