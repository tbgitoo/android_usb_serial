#include "cdc_acm_classifier.h"

#include <string.h>

#define USB_CLASS_COMM 0x02
#define USB_CDC_ACM_SUBCLASS 0x02
#define USB_CLASS_CDC_DATA 0x0A

static int is_cdc_acm_comm(const usb_iface_record_t *iface) {
    return iface->interface_class == USB_CLASS_COMM && iface->interface_subclass == USB_CDC_ACM_SUBCLASS;
}

static int is_cdc_data(const usb_iface_record_t *iface) {
    return iface->interface_class == USB_CLASS_CDC_DATA;
}

static device_classification_t classify_one(const usb_device_record_t *dev) {
    device_classification_t c;
    memset(&c, 0, sizeof(c));
    c.device = *dev;
    int comm_id = -1;
    int data_id = -1;
    for (int i = 0; i < dev->interface_count; i++) {
        const usb_iface_record_t *iface = &dev->interfaces[i];
        if (is_cdc_acm_comm(iface) && comm_id < 0) {
            comm_id = iface->id;
        }
        if (is_cdc_data(iface) && data_id < 0) {
            data_id = iface->id;
        }
    }
    if (comm_id >= 0 && data_id >= 0) {
        c.capability = SERIAL_CAP_CDC_ACM_CANDIDATE;
        c.communication_interface_id = comm_id;
        c.data_interface_id = data_id;
    } else {
        c.capability = SERIAL_CAP_NOT_SERIAL_CAPABLE;
        c.communication_interface_id = -1;
        c.data_interface_id = -1;
    }
    return c;
}

int cdc_acm_classify(const usb_enumeration_t *enumeration, enumeration_classification_t *out) {
    if (enumeration == NULL || out == NULL) {
        return -1;
    }
    if (enumeration->schema_version != USB_ENUM_SCHEMA_VERSION) {
        return -2;
    }
    memset(out, 0, sizeof(*out));
    out->schema_version = enumeration->schema_version;
    for (int i = 0; i < enumeration->device_count && i < USB_ENUM_MAX_DEVICES; i++) {
        out->devices[out->device_count++] = classify_one(&enumeration->devices[i]);
    }
    return 0;
}