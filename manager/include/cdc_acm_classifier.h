#ifndef ANDROID_USB_SERIAL_CDC_ACM_CLASSIFIER_H
#define ANDROID_USB_SERIAL_CDC_ACM_CLASSIFIER_H

#include "usb_enumeration.h"

typedef enum {
    SERIAL_CAP_CDC_ACM_CANDIDATE = 1,
    SERIAL_CAP_NOT_SERIAL_CAPABLE = 2,
} serial_capability_t;

typedef struct {
    usb_device_record_t device;
    serial_capability_t capability;
    int communication_interface_id;
    int data_interface_id;
} device_classification_t;

typedef struct {
    int schema_version;
    device_classification_t devices[USB_ENUM_MAX_DEVICES];
    int device_count;
} enumeration_classification_t;

int cdc_acm_classify(const usb_enumeration_t *enumeration, enumeration_classification_t *out);

#endif