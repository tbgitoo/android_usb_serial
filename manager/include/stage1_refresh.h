#ifndef ANDROID_USB_SERIAL_STAGE1_REFRESH_H
#define ANDROID_USB_SERIAL_STAGE1_REFRESH_H

#include <stddef.h>

/** Default Stage 1 poll interval; override with ANDROID_USB_SERIAL_STAGE1_REFRESH_INTERVAL_SEC. */
#define STAGE1_REFRESH_INTERVAL_SEC_DEFAULT 8
#define STAGE1_EXEC_TIMEOUT_SEC 15

void stage1_refresh_init(const char *state_dir);
void stage1_refresh_set_executable(const char *path);

/** Call each IPC loop iteration (from ipc_server_run). */
void stage1_refresh_tick(void);

int stage1_refresh_in_progress(void);

/** Request a refresh soon (e.g. LIST_PORTS provision=true Stage 1 kick). */
void stage1_refresh_kick(void);

/**
 * Request a Stage-1 refresh carrying an explicit provisioning batch.
 *
 * A nonempty batch permits one background USB metadata response.
 * If another refresh is running, the demand is queued.
 *
 * Does not modify periodic refresh behavior.
 */
void stage1_refresh_kick_with_batch(const char *batch);

/** Start refresh if idle, then wait until serialusb-list finishes (GET_STATUS snapshot freshness). */
void stage1_refresh_drain_before_snapshot(void);

int stage1_refresh_ingest_json_for_test(const char *json, size_t len);

/** Kill in-flight serialusb-list and reap (graceful manager exit). */
void stage1_refresh_shutdown(void);

#endif
