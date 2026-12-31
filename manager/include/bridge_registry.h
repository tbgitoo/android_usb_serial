#ifndef ANDROID_USB_SERIAL_BRIDGE_REGISTRY_H
#define ANDROID_USB_SERIAL_BRIDGE_REGISTRY_H

#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>
#include <time.h>

#define BRIDGE_REG_MAX_CONN 32
#define BRIDGE_REG_ID_LEN 40
#define BRIDGE_LIVENESS_GRACE_SEC 10
#define BRIDGE_MANAGER_PING_IDLE_SEC 60

typedef struct {
    int active;
    int fd;
    pid_t hello_bridge_pid;
    int64_t hello_bridge_starttime;
    char registration_id[BRIDGE_REG_ID_LEN];
    char usb_path[256];
    time_t connected_at;
    time_t socket_closed_at;
    time_t last_activity;
    time_t last_ping_sent;
    char pending_push[512];
} bridge_conn_t;

void bridge_registry_init(const char *state_dir);
void bridge_registry_shutdown_all(const char *reason);

void bridge_registry_activate_slot(int slot, int fd);

/** After bridge hello line parsed. Returns 0 accepted. */
int bridge_registry_on_hello(int slot, pid_t bridge_pid, int64_t bridge_starttime);

/** Handle bridge-role NDJSON line; writes response into out. Returns len or -1. */
int bridge_registry_dispatch_line(int slot, const char *line, size_t len, char *out, size_t outlen);

void bridge_registry_on_disconnect(int slot);

void bridge_registry_tick(void);

/** Push SHUTDOWN_BRIDGE if socket connected. */
void bridge_registry_shutdown_registration(const char *registration_id, const char *reason);

void bridge_registry_on_usb_unplug(const char *usb_path);

int bridge_registry_connection_writable(int slot, char *out, size_t outlen);

int bridge_registry_is_port_exportable(const char *registration_id);

int bridge_registry_active_socket_for_registration(const char *registration_id);

#endif