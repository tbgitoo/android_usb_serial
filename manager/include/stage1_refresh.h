#ifndef ANDROID_USB_SERIAL_STAGE1_REFRESH_H
#define ANDROID_USB_SERIAL_STAGE1_REFRESH_H

#include <stddef.h>

/** Documented Stage 1 poll interval (A2: non-aggressive; aligned with reconcile cadence). */
#define STAGE1_REFRESH_INTERVAL_SEC 30
#define STAGE1_EXEC_TIMEOUT_SEC 15

void stage1_refresh_init(const char *state_dir);
void stage1_refresh_set_executable(const char *path);

/** Call each IPC loop iteration (from ipc_server_run). */
void stage1_refresh_tick(void);

int stage1_refresh_in_progress(void);

/** Request a refresh soon (e.g. LIST_PORTS provision=true Stage 1 kick). */
void stage1_refresh_kick(void);

int stage1_refresh_ingest_json_for_test(const char *json, size_t len);

/** Kill in-flight serialusb-list and reap (graceful manager exit). */
void stage1_refresh_shutdown(void);

#endif