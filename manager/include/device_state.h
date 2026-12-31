#ifndef ANDROID_USB_SERIAL_DEVICE_STATE_H
#define ANDROID_USB_SERIAL_DEVICE_STATE_H

#include "cdc_acm_classifier.h"

#include <stddef.h>
#include <sys/types.h>
#include <time.h>

#define DEVICE_STATE_MAX 64
#define DEVICE_STATE_PATH_LEN 256

/** A2-visible states for GET_STATUS (snake_case). */
typedef enum {
    DS_CANDIDATE = 1,
    DS_NOT_SERIAL_CAPABLE = 2,
    DS_DISCONNECTED = 3,
    DS_AUTHORIZATION_PENDING = 4,
    DS_AUTHORIZATION_DENIED = 5,
    DS_BRIDGE_STARTING = 6,
    DS_FAILED = 7,
} device_ipc_state_t;

typedef struct {
    char usb_path[DEVICE_STATE_PATH_LEN];
    char vid[8];
    char pid[8];
    device_ipc_state_t state;
    char updated_at[32];
    char last_error[128];
    time_t disconnected_at;
    char provision_batch[96];
    pid_t launcher_pid;
    time_t provision_started_at;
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

int device_state_set_provision_state(const char *usb_path, device_ipc_state_t state, const char *last_error,
                                     const char *provision_batch, pid_t launcher_pid);
const char *device_state_ipc_name(device_ipc_state_t state);
int device_state_count_pending_summary(void);
int device_state_provision_in_flight(const char *usb_path);

#endif