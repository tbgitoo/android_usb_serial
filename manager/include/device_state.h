#ifndef ANDROID_USB_SERIAL_DEVICE_STATE_H
#define ANDROID_USB_SERIAL_DEVICE_STATE_H

#include "cdc_acm_classifier.h"

#include <stddef.h>
#include <time.h>

#define DEVICE_STATE_MAX 64
#define DEVICE_STATE_PATH_LEN 256

/** A2-visible states for GET_STATUS (snake_case). */
typedef enum {
    DS_CANDIDATE = 1,
    DS_NOT_SERIAL_CAPABLE = 2,
    DS_DISCONNECTED = 3,
} device_ipc_state_t;

typedef struct {
    char usb_path[DEVICE_STATE_PATH_LEN];
    char vid[8];
    char pid[8];
    device_ipc_state_t state;
    char updated_at[32];
    char last_error[128];
    time_t disconnected_at;
} device_row_t;

typedef struct {
    device_row_t rows[DEVICE_STATE_MAX];
    int count;
    int refresh_generation;
    char last_refresh_error[128];
} device_snapshot_t;

void device_state_init(void);
int device_state_load(const char *state_dir);
int device_state_save(const char *state_dir);

/** Apply parsed classification from Stage 1 refresh (replaces active rows). */
int device_state_apply_classification(const enumeration_classification_t *classified);

/** Snapshot for IPC (thread: main thread only). */
void device_state_get_snapshot(device_snapshot_t *snap);

int device_state_find_path(const char *usb_path, device_row_t *out);

void device_state_note_refresh_error(const char *msg);

#endif