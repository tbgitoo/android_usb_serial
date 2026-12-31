#ifndef ANDROID_USB_SERIAL_IPC_V1_H
#define ANDROID_USB_SERIAL_IPC_V1_H

#include "device_state.h"

#include <stddef.h>
#include <stdint.h>
#include <time.h>

#define IPC_VERSION 1
#define IPC_MAX_LINE 65536
#define IPC_MAX_CLIENTS 32
#define IPC_REQUEST_TIMEOUT_SEC 30
#define MANAGER_VERSION "0.1.0"

typedef struct {
    int valid;
    int ipc_version;
    int has_ipc_version;
    char id[96];
    int has_id;
    char method[48];
    int has_method;
    int is_bridge_hello;
    int provision; /* -1 unset, 0/1 */
    char provision_batch[96];
    int has_provision_batch;
    char usb_path[256];
    int has_usb_path;
} ipc_request_t;

void ipc_server_set_start_time(time_t t);
time_t ipc_server_start_time(void);

/**
 * Parse one NDJSON request line. Returns 0 on parseable envelope,
 * -1 invalid JSON, -2 message too large (caller should not pass oversized).
 */
int ipc_parse_request_line(const char *line, size_t len, ipc_request_t *out);

/** Build responses into buf; returns length or -1 on overflow. */
int ipc_format_error(char *buf, size_t buflen, int ipc_version, const char *id, const char *code,
                     const char *msg);
int ipc_format_ping_ok(char *buf, size_t buflen, const char *id, int uptime_sec);
int ipc_format_list_ports_ok(char *buf, size_t buflen, const char *id, int provision,
                             const char *provision_batch, const device_snapshot_t *snap);
int ipc_format_get_status_not_found(char *buf, size_t buflen, const char *id, const char *usb_path);
int ipc_format_get_status_snapshot(char *buf, size_t buflen, const char *id,
                                   const device_snapshot_t *snap, const char *filter_usb_path);

/**
 * Handle one complete client request line; writes response line into out_buf.
 * Returns response length, or 0 if connection should close without write,
 * -1 if out_buf too small.
 * close_after set when spec requires closing connection after sending response.
 */
int ipc_dispatch_client_request(const ipc_request_t *req, char *out_buf, size_t out_buflen,
                                int *close_after);

#endif