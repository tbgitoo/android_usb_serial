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
    DS_PTY_ACTIVE = 8,
    DS_STALE = 9,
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
    char registration_id[40];
    char pty_path[128];
    pid_t bridge_pid;
    int64_t bridge_starttime;
    char registered_at[32];
    int bridge_conn_slot;
    time_t socket_lost_at;
    /** Set when row was absent from last Stage-1 ingest (replug must not keep stale PTY). */
    int usb_absent_latched;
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
int device_state_count_active_summary(void);
int device_state_provision_in_flight(const char *usb_path);

int device_state_set_bridge_registration(const char *usb_path, const char *registration_id,
                                         const char *pty_path, pid_t bridge_pid,
                                         int64_t bridge_starttime, device_ipc_state_t state,
                                         int bridge_conn_slot);
int device_state_find_by_registration(const char *registration_id, device_row_t *out);
int device_state_clear_registration(const char *usb_path, device_ipc_state_t new_state,
                                    const char *last_error);
void device_state_mark_socket_lost(const char *registration_id);

/** Downgrade persisted bridge rows with no live process/PTY (startup or after manager shutdown). */
void device_state_reconcile_no_live_bridge(const char *reason);

#endif