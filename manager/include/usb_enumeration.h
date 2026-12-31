#ifndef ANDROID_USB_SERIAL_USB_ENUMERATION_H
#define ANDROID_USB_SERIAL_USB_ENUMERATION_H

#include <stddef.h>

#define USB_ENUM_SCHEMA_VERSION 1
#define USB_ENUM_MAX_DEVICES 64
#define USB_ENUM_MAX_IFACES 16
#define USB_ENUM_MAX_JSON (262144)

typedef struct {
    int id;
    int interface_class;
    int interface_subclass;
} usb_iface_record_t;

typedef struct {
    char path[256];
    int vendor_id;
    int product_id;
    int device_class;
    usb_iface_record_t interfaces[USB_ENUM_MAX_IFACES];
    int interface_count;
} usb_device_record_t;

typedef struct {
    int schema_version;
    usb_device_record_t devices[USB_ENUM_MAX_DEVICES];
    int device_count;
} usb_enumeration_t;

/** Parse usb_enumeration v1 JSON. Returns 0 ok, -1 malformed, -2 bad schema_version. */
int usb_enumeration_parse(const char *json, size_t len, usb_enumeration_t *out);

#endif