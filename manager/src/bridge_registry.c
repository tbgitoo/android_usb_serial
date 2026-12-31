#include "bridge_registry.h"

#include "device_state.h"
#include "ipc_json.h"
#include "ipc_v1.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

static bridge_conn_t g_conns[BRIDGE_REG_MAX_CONN];
static char g_state_dir[4096];
static int g_next_event_id;

static int test_identity_relaxed(void) {
    const char *e = getenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY");
    return e != NULL && e[0] != '\0' && strcmp(e, "0") != 0;
}

static int pty_accessible(const char *pty_path) {
    if (pty_path == NULL || pty_path[0] == '\0') {
        return 0;
    }
    return access(pty_path, R_OK | W_OK) == 0;
}

static bridge_conn_t *slot_conn(int slot) {
    if (slot < 0 || slot >= BRIDGE_REG_MAX_CONN) {
        return NULL;
    }
    return g_conns[slot].active ? &g_conns[slot] : NULL;
}

void bridge_registry_init(const char *state_dir) {
    memset(g_conns, 0, sizeof(g_conns));
    if (state_dir != NULL) {
        strncpy(g_state_dir, state_dir, sizeof(g_state_dir) - 1);
    }
    g_next_event_id = 1;
}

void bridge_registry_activate_slot(int slot, int fd) {
    if (slot < 0 || slot >= BRIDGE_REG_MAX_CONN) {
        return;
    }
    memset(&g_conns[slot], 0, sizeof(g_conns[slot]));
    g_conns[slot].active = 1;
    g_conns[slot].fd = fd;
    g_conns[slot].connected_at = time(NULL);
    g_conns[slot].last_activity = g_conns[slot].connected_at;
}

int bridge_registry_on_hello(int slot, pid_t bridge_pid, int64_t bridge_starttime) {
    bridge_conn_t *c = slot_conn(slot);
    if (c == NULL) {
        return -1;
    }
    c->hello_bridge_pid = bridge_pid;
    c->hello_bridge_starttime = bridge_starttime;
    c->last_activity = time(NULL);
    return 0;
}

static int identity_ok(pid_t pid, int64_t starttime) {
    if (test_identity_relaxed()) {
        return pid > 0 && starttime > 0;
    }
    if (pid <= 0 || starttime <= 0) {
        return 0;
    }
    int64_t actual = ipc_linux_proc_starttime(pid);
    return actual >= 0 && actual == starttime;
}

static int orphan_match(const device_row_t *row, pid_t bridge_pid, int64_t bridge_starttime,
                        const char *pty_path) {
    if (row->bridge_pid != bridge_pid || row->bridge_starttime != bridge_starttime) {
        return 0;
    }
  if (pty_path[0] != '\0' && row->pty_path[0] != '\0' && strcmp(row->pty_path, pty_path) != 0) {
        return 0;
    }
    return row->state == DS_STALE || row->state == DS_PTY_ACTIVE || row->state == DS_BRIDGE_STARTING;
}

static int usb_path_allowed(const char *usb_path, pid_t bridge_pid, int64_t bridge_starttime,
                            const char *pty_path) {
    device_row_t row;
    if (device_state_find_path(usb_path, &row) != 0) {
        return 0;
    }
    if (row.state == DS_AUTHORIZATION_DENIED || row.state == DS_AUTHORIZATION_PENDING) {
        return 0;
    }
    if (row.state == DS_PTY_ACTIVE) {
        return orphan_match(&row, bridge_pid, bridge_starttime, pty_path);
    }
    if (row.state == DS_STALE &&
        orphan_match(&row, bridge_pid, bridge_starttime, pty_path)) {
        return 1;
    }
    if (row.state == DS_BRIDGE_STARTING || row.state == DS_CANDIDATE || row.state == DS_FAILED) {
        return 1;
    }
    return 0;
}

static void queue_shutdown_push(bridge_conn_t *c, const char *registration_id, const char *reason) {
    snprintf(c->pending_push, sizeof(c->pending_push),
             "{\"type\":\"event\",\"event\":\"SHUTDOWN_BRIDGE\",\"id\":\"%d\",\"params\":{"
             "\"registration_id\":\"%s\",\"reason\":\"%s\"}}\n",
             g_next_event_id++, registration_id, reason);
}

int bridge_registry_dispatch_line(int slot, const char *line, size_t len, char *out, size_t outlen) {
    (void)len;
    bridge_conn_t *c = slot_conn(slot);
    if (c == NULL) {
        return -1;
    }
    c->last_activity = time(NULL);

    if (ipc_json_is_type(line, "goodbye")) {
        char reg[BRIDGE_REG_ID_LEN];
        ipc_json_param_string(line, "registration_id", reg, sizeof(reg));
        device_row_t row;
        if (device_state_find_by_registration(reg, &row) == 0) {
            device_state_clear_registration(row.usb_path, DS_CANDIDATE, "goodbye");
        }
        snprintf(out, outlen, "{\"ipc_version\":1,\"ok\":true,\"result\":{\"accepted\":true}}\n");
        return (int)strlen(out);
    }

    if (ipc_json_has_method(line, "REGISTER_BRIDGE")) {
        char id[96];
        ipc_json_param_string(line, "id", id, sizeof(id));
        char usb_path[256];
        char pty_path[128];
        char vid[16];
        char pid_s[16];
        int bridge_pid = 0;
        int64_t bridge_starttime = 0;
        ipc_json_param_string(line, "usb_path", usb_path, sizeof(usb_path));
        ipc_json_param_string(line, "pty_path", pty_path, sizeof(pty_path));
        ipc_json_param_string(line, "vid", vid, sizeof(vid));
        ipc_json_param_string(line, "pid", pid_s, sizeof(pid_s));
        ipc_json_param_int(line, "bridge_pid", &bridge_pid);
        ipc_json_param_int64(line, "bridge_starttime", &bridge_starttime);

        if (!usb_path_allowed(usb_path, (pid_t)bridge_pid, bridge_starttime, pty_path)) {
            return snprintf(out, outlen,
                            "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":false,\"error\":{"
                            "\"code\":\"unknown_usb_path\",\"message\":\"usb_path not "
                            "eligible\"}}\n",
                            id) < (int)outlen
                       ? (int)strlen(out)
                       : -1;
        }
        if (!identity_ok((pid_t)bridge_pid, bridge_starttime)) {
            return snprintf(out, outlen,
                            "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":false,\"error\":{"
                            "\"code\":\"identity_rejected\",\"message\":\"bridge identity\"}}\n",
                            id) < (int)outlen
                       ? (int)strlen(out)
                       : -1;
        }
        if (!pty_accessible(pty_path)) {
            return snprintf(out, outlen,
                            "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":false,\"error\":{"
                            "\"code\":\"pty_not_accessible\",\"message\":\"pty\"}}\n",
                            id) < (int)outlen
                       ? (int)strlen(out)
                       : -1;
        }

        device_row_t existing;
        if (c->registration_id[0] != '\0' &&
            device_state_find_by_registration(c->registration_id, &existing) == 0 &&
            strcmp(existing.usb_path, usb_path) == 0) {
            snprintf(out, outlen,
                     "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{"
                     "\"registration_id\":\"%s\",\"accepted\":true,\"state\":\"bridge_starting\"}}\n",
                     id, c->registration_id);
            return (int)strlen(out);
        }

        device_row_t row;
        int reuse_reg = 0;
        if (device_state_find_path(usb_path, &row) == 0 && row.registration_id[0] != '\0' &&
            orphan_match(&row, (pid_t)bridge_pid, bridge_starttime, pty_path)) {
            strncpy(c->registration_id, row.registration_id, sizeof(c->registration_id) - 1);
            reuse_reg = 1;
        }
        if (!reuse_reg) {
            ipc_generate_uuid(c->registration_id, sizeof(c->registration_id));
        }
        strncpy(c->usb_path, usb_path, sizeof(c->usb_path) - 1);
        device_state_set_bridge_registration(usb_path, c->registration_id, pty_path,
                                             (pid_t)bridge_pid, bridge_starttime,
                                             DS_BRIDGE_STARTING, slot);
        snprintf(out, outlen,
                 "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{\"registration_id\":\"%s\","
                 "\"accepted\":true,\"state\":\"bridge_starting\"}}\n",
                 id, c->registration_id);
        return (int)strlen(out);
    }

    if (ipc_json_has_method(line, "BRIDGE_READY")) {
        char id[96];
        char reg[BRIDGE_REG_ID_LEN];
        ipc_json_param_string(line, "id", id, sizeof(id));
        ipc_json_param_string(line, "registration_id", reg, sizeof(reg));
        if (reg[0] == '\0' || strcmp(reg, c->registration_id) != 0) {
            return snprintf(out, outlen,
                            "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":false,\"error\":{"
                            "\"code\":\"duplicate_registration\",\"message\":\"registration_id\"}}\n",
                            id) < (int)outlen
                       ? (int)strlen(out)
                       : -1;
        }
        device_row_t row;
        if (device_state_find_by_registration(reg, &row) != 0) {
            return -1;
        }
        if (!pty_accessible(row.pty_path)) {
            return snprintf(out, outlen,
                            "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":false,\"error\":{"
                            "\"code\":\"pty_not_accessible\",\"message\":\"pty\"}}\n",
                            id) < (int)outlen
                       ? (int)strlen(out)
                       : -1;
        }
        device_state_set_bridge_registration(row.usb_path, reg, row.pty_path, row.bridge_pid,
                                             row.bridge_starttime, DS_PTY_ACTIVE, slot);
        snprintf(out, outlen,
                 "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{\"state\":\"pty_active\"}}\n",
                 id);
        return (int)strlen(out);
    }

    return snprintf(out, outlen,
                    "{\"ipc_version\":1,\"ok\":false,\"error\":{\"code\":\"unknown_method\","
                    "\"message\":\"unsupported\"}}\n") < (int)outlen
               ? (int)strlen(out)
               : -1;
}

void bridge_registry_on_disconnect(int slot) {
    bridge_conn_t *c = slot_conn(slot);
    if (c == NULL) {
        return;
    }
    if (c->registration_id[0] != '\0') {
        device_row_t row;
        if (device_state_find_by_registration(c->registration_id, &row) == 0 &&
            (row.state == DS_PTY_ACTIVE || row.state == DS_BRIDGE_STARTING)) {
            device_state_mark_socket_lost(c->registration_id);
        }
    }
    memset(c, 0, sizeof(*c));
}

static void grace_tick_on_devices(void) {
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    time_t now = time(NULL);
    for (int i = 0; i < snap.count; i++) {
        const device_row_t *r = &snap.rows[i];
        if (r->socket_lost_at == 0) {
            continue;
        }
        if (r->bridge_conn_slot >= 0) {
            continue;
        }
        if ((r->state == DS_PTY_ACTIVE || r->state == DS_BRIDGE_STARTING) &&
            (now - r->socket_lost_at) >= BRIDGE_LIVENESS_GRACE_SEC) {
            device_state_set_bridge_registration(r->usb_path, r->registration_id, r->pty_path,
                                                 r->bridge_pid, r->bridge_starttime, DS_STALE, -1);
        }
    }
}

void bridge_registry_tick(void) {
    grace_tick_on_devices();
    time_t now = time(NULL);
    for (int i = 0; i < BRIDGE_REG_MAX_CONN; i++) {
        bridge_conn_t *c = &g_conns[i];
        if (!c->active) {
            continue;
        }
        if (c->registration_id[0] != '\0' && c->fd >= 0 &&
            (now - c->last_activity) >= BRIDGE_MANAGER_PING_IDLE_SEC && c->last_ping_sent != now) {
            snprintf(c->pending_push, sizeof(c->pending_push),
                     "{\"ipc_version\":1,\"type\":\"event\",\"event\":\"PING\",\"id\":\"%d\","
                     "\"params\":{}}\n",
                     g_next_event_id++);
            c->last_ping_sent = now;
        }
    }
}

int bridge_registry_is_port_exportable(const char *registration_id) {
    device_row_t row;
    if (device_state_find_by_registration(registration_id, &row) != 0) {
        return 0;
    }
    if (row.state != DS_PTY_ACTIVE) {
        return 0;
    }
    if (!pty_accessible(row.pty_path)) {
        return 0;
    }
    for (int i = 0; i < BRIDGE_REG_MAX_CONN; i++) {
        if (!g_conns[i].active) {
            continue;
        }
        if (strcmp(g_conns[i].registration_id, registration_id) == 0) {
            return 1;
        }
    }
    return 0;
}

void bridge_registry_shutdown_registration(const char *registration_id, const char *reason) {
    for (int i = 0; i < BRIDGE_REG_MAX_CONN; i++) {
        if (g_conns[i].active && strcmp(g_conns[i].registration_id, registration_id) == 0) {
            queue_shutdown_push(&g_conns[i], registration_id, reason);
            break;
        }
    }
}

void bridge_registry_on_usb_unplug(const char *usb_path) {
    device_row_t row;
    if (device_state_find_path(usb_path, &row) != 0) {
        return;
    }
    if (row.registration_id[0] != '\0') {
        bridge_registry_shutdown_registration(row.registration_id, "usb_removed");
    }
    if (row.state == DS_PTY_ACTIVE || row.state == DS_BRIDGE_STARTING || row.state == DS_STALE) {
        device_state_clear_registration(usb_path, DS_DISCONNECTED, "usb_unplugged");
    }
}

void bridge_registry_shutdown_all(const char *reason) {
    for (int i = 0; i < BRIDGE_REG_MAX_CONN; i++) {
        if (g_conns[i].active && g_conns[i].registration_id[0] != '\0') {
            queue_shutdown_push(&g_conns[i], g_conns[i].registration_id,
                                reason != NULL ? reason : "manager_shutdown");
        }
    }
}

int bridge_registry_connection_writable(int slot, char *out, size_t outlen) {
    bridge_conn_t *c = slot_conn(slot);
    if (c == NULL || c->pending_push[0] == '\0') {
        return 0;
    }
    size_t len = strlen(c->pending_push);
    if (len >= outlen) {
        return -1;
    }
    memcpy(out, c->pending_push, len + 1);
    c->pending_push[0] = '\0';
    return (int)len;
}

int bridge_registry_active_socket_for_registration(const char *registration_id) {
    for (int i = 0; i < BRIDGE_REG_MAX_CONN; i++) {
        if (g_conns[i].active && strcmp(g_conns[i].registration_id, registration_id) == 0) {
            return 1;
        }
    }
    return 0;
}