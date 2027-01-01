#include "device_state.h"
#include "bridge_registry.h"
#include "ipc_json.h"
#include "provision.h"

#include <errno.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define DISCONNECTED_TTL_SEC 300

static device_row_t g_rows[DEVICE_STATE_MAX];
static int g_row_count;
static int g_generation;
static char g_state_dir[4096];
static char g_last_refresh_error[128];

static void format_iso8601(time_t t, char *buf, size_t n) {
    struct tm tm;
    gmtime_r(&t, &tm);
    strftime(buf, n, "%Y-%m-%dT%H:%M:%SZ", &tm);
}

static void format_vid_pid(int dec, char *buf, size_t n) {
    snprintf(buf, n, "0x%04X", dec & 0xFFFF);
}

const char *device_state_ipc_name(device_ipc_state_t s) {
    switch (s) {
    case DS_CANDIDATE:
        return "candidate";
    case DS_NOT_SERIAL_CAPABLE:
        return "not_serial_capable";
    case DS_DISCONNECTED:
        return "disconnected";
    case DS_AUTHORIZATION_PENDING:
        return "authorization_pending";
    case DS_AUTHORIZATION_DENIED:
        return "authorization_denied";
    case DS_BRIDGE_STARTING:
        return "bridge_starting";
    case DS_FAILED:
        return "failed";
    case DS_PTY_ACTIVE:
        return "pty_active";
    case DS_STALE:
        return "stale";
    default:
        return "unknown";
    }
}

static int state_is_provision_locked(device_ipc_state_t s) {
    return s == DS_AUTHORIZATION_PENDING || s == DS_BRIDGE_STARTING || s == DS_PTY_ACTIVE;
}

static const char *state_string(device_ipc_state_t s) {
    return device_state_ipc_name(s);
}

static device_ipc_state_t state_from_string(const char *name) {
    if (name == NULL || name[0] == '\0') {
        return DS_CANDIDATE;
    }
    if (strcmp(name, "candidate") == 0) {
        return DS_CANDIDATE;
    }
    if (strcmp(name, "not_serial_capable") == 0) {
        return DS_NOT_SERIAL_CAPABLE;
    }
    if (strcmp(name, "disconnected") == 0) {
        return DS_DISCONNECTED;
    }
    if (strcmp(name, "authorization_pending") == 0) {
        return DS_AUTHORIZATION_PENDING;
    }
    if (strcmp(name, "authorization_denied") == 0) {
        return DS_AUTHORIZATION_DENIED;
    }
    if (strcmp(name, "bridge_starting") == 0) {
        return DS_BRIDGE_STARTING;
    }
    if (strcmp(name, "failed") == 0) {
        return DS_FAILED;
    }
    if (strcmp(name, "pty_active") == 0) {
        return DS_PTY_ACTIVE;
    }
    if (strcmp(name, "stale") == 0) {
        return DS_STALE;
    }
    return DS_CANDIDATE;
}

static int load_device_object(const char *obj) {
    char usb_path[DEVICE_STATE_PATH_LEN];
    char state_name[32];
    if (ipc_json_param_string(obj, "usb_path", usb_path, sizeof(usb_path)) != 1) {
        return -1;
    }
    if (g_row_count >= DEVICE_STATE_MAX) {
        return -1;
    }
    device_row_t *r = &g_rows[g_row_count];
    memset(r, 0, sizeof(*r));
    strncpy(r->usb_path, usb_path, sizeof(r->usb_path) - 1);
    ipc_json_param_string(obj, "vid", r->vid, sizeof(r->vid));
    ipc_json_param_string(obj, "pid", r->pid, sizeof(r->pid));
    if (ipc_json_param_string(obj, "state", state_name, sizeof(state_name)) == 1) {
        r->state = state_from_string(state_name);
    } else {
        r->state = DS_CANDIDATE;
    }
    ipc_json_param_string(obj, "updated_at", r->updated_at, sizeof(r->updated_at));
    ipc_json_param_string(obj, "last_error", r->last_error, sizeof(r->last_error));
    ipc_json_param_string(obj, "provision_batch", r->provision_batch, sizeof(r->provision_batch));
    ipc_json_param_string(obj, "registration_id", r->registration_id, sizeof(r->registration_id));
    ipc_json_param_string(obj, "pty_path", r->pty_path, sizeof(r->pty_path));
    ipc_json_param_string(obj, "registered_at", r->registered_at, sizeof(r->registered_at));
    int launcher = 0;
    if (ipc_json_param_int(obj, "launcher_pid", &launcher) == 1) {
        r->launcher_pid = (pid_t)launcher;
    }
    int bridge_pid = 0;
    if (ipc_json_param_int(obj, "bridge_pid", &bridge_pid) == 1) {
        r->bridge_pid = (pid_t)bridge_pid;
    }
    int64_t bridge_st = 0;
    if (ipc_json_param_int64(obj, "bridge_starttime", &bridge_st) == 1) {
        r->bridge_starttime = bridge_st;
    }
    int slot = -1;
    if (ipc_json_param_int(obj, "bridge_conn_slot", &slot) == 1) {
        r->bridge_conn_slot = slot;
    }
    int sock_lost = 0;
    if (ipc_json_param_int(obj, "socket_lost_at", &sock_lost) == 1 && sock_lost > 0) {
        r->socket_lost_at = (time_t)sock_lost;
    }
    g_row_count++;
    return 0;
}

void device_state_init(void) {
    memset(g_rows, 0, sizeof(g_rows));
    g_row_count = 0;
    g_generation = 0;
    g_last_refresh_error[0] = '\0';
}

static int ensure_state_dir(const char *dir) {
    struct stat st;
    if (stat(dir, &st) == 0) {
        if (!S_ISDIR(st.st_mode)) {
            return -1;
        }
        chmod(dir, 0700);
        return 0;
    }
    return mkdir(dir, 0700);
}

int device_state_load(const char *state_dir) {
    if (state_dir == NULL) {
        return -1;
    }
    strncpy(g_state_dir, state_dir, sizeof(g_state_dir) - 1);
    device_state_init();
    char path[4096];
    snprintf(path, sizeof(path), "%s/devices.json", state_dir);
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        return 0;
    }
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (sz <= 0 || sz > 65536) {
        fclose(f);
        return 0;
    }
    char *buf = malloc((size_t)sz + 1);
    if (buf == NULL) {
        fclose(f);
        return -1;
    }
    if (fread(buf, 1, (size_t)sz, f) != (size_t)sz) {
        free(buf);
        fclose(f);
        return 0;
    }
    buf[sz] = '\0';
    fclose(f);
    const char *arr = strstr(buf, "\"devices\"");
    if (arr == NULL) {
        free(buf);
        return 0;
    }
    arr = strchr(arr, '[');
    if (arr == NULL) {
        free(buf);
        return 0;
    }
    arr++;
    while (*arr && g_row_count < DEVICE_STATE_MAX) {
        while (*arr && *arr != '{') {
            if (*arr == ']') {
                free(buf);
                return 0;
            }
            arr++;
        }
        if (*arr != '{') {
            break;
        }
        const char *start = arr;
        int depth = 0;
        do {
            if (*arr == '{') {
                depth++;
            } else if (*arr == '}') {
                depth--;
            }
            arr++;
        } while (depth > 0 && *arr);
        size_t len = (size_t)(arr - start);
        char *obj = malloc(len + 1);
        if (obj == NULL) {
            break;
        }
        memcpy(obj, start, len);
        obj[len] = '\0';
        load_device_object(obj);
        free(obj);
        while (*arr == ',' || *arr == ' ' || *arr == '\n' || *arr == '\r') {
            arr++;
        }
    }
    free(buf);
    g_generation++;
    return 0;
}

int device_state_save(const char *state_dir) {
    const char *dir = state_dir != NULL ? state_dir : g_state_dir;
    if (dir[0] == '\0') {
        return -1;
    }
    if (ensure_state_dir(dir) != 0) {
        return -1;
    }
    char path[4096];
    char tmp[4096];
    snprintf(path, sizeof(path), "%s/devices.json", dir);
    snprintf(tmp, sizeof(tmp), "%s.tmp.%ld", path, (long)time(NULL));
    FILE *f = fopen(tmp, "w");
    if (f == NULL) {
        return -1;
    }
    fprintf(f, "{\"schema_version\":1,\"devices\":[");
    time_t now = time(NULL);
    for (int i = 0; i < g_row_count; i++) {
        const device_row_t *r = &g_rows[i];
        char upd[32];
        format_iso8601(now, upd, sizeof(upd));
        fprintf(f, "%s{\"usb_path\":\"%s\",\"vid\":\"%s\",\"pid\":\"%s\",\"state\":\"%s\","
                    "\"updated_at\":\"%s\"",
                i ? "," : "", r->usb_path, r->vid, r->pid, state_string(r->state), upd);
        if (r->last_error[0] != '\0') {
            fprintf(f, ",\"last_error\":\"%s\"", r->last_error);
        }
        if (r->provision_batch[0] != '\0') {
            fprintf(f, ",\"provision_batch\":\"%s\"", r->provision_batch);
        }
        if (r->launcher_pid > 0) {
            fprintf(f, ",\"launcher_pid\":%d", (int)r->launcher_pid);
        }
        if (r->registration_id[0] != '\0') {
            fprintf(f, ",\"registration_id\":\"%s\"", r->registration_id);
        }
        if (r->pty_path[0] != '\0') {
            fprintf(f, ",\"pty_path\":\"%s\"", r->pty_path);
        }
        if (r->bridge_pid > 0) {
            fprintf(f, ",\"bridge_pid\":%d", (int)r->bridge_pid);
        }
        if (r->bridge_starttime > 0) {
            fprintf(f, ",\"bridge_starttime\":%lld", (long long)r->bridge_starttime);
        }
        if (r->registered_at[0] != '\0') {
            fprintf(f, ",\"registered_at\":\"%s\"", r->registered_at);
        }
        if (r->bridge_conn_slot >= 0) {
            fprintf(f, ",\"bridge_conn_slot\":%d", r->bridge_conn_slot);
        }
        if (r->socket_lost_at > 0) {
            fprintf(f, ",\"socket_lost_at\":%ld", (long)r->socket_lost_at);
        }
        fprintf(f, "}");
    }
    fprintf(f, "]}\n");
    fclose(f);
    chmod(tmp, 0600);
    return rename(tmp, path) == 0 ? 0 : -1;
}

static int find_row_index(const char *usb_path) {
    for (int i = 0; i < g_row_count; i++) {
        if (strcmp(g_rows[i].usb_path, usb_path) == 0) {
            return i;
        }
    }
    return -1;
}

static int provision_in_flight_state(device_ipc_state_t s) {
    return s == DS_AUTHORIZATION_PENDING || s == DS_BRIDGE_STARTING || s == DS_PTY_ACTIVE ||
           s == DS_STALE;
}

int device_state_provision_in_flight(const char *usb_path) {
    int idx = find_row_index(usb_path);
    if (idx < 0) {
        return 0;
    }
    return provision_in_flight_state(g_rows[idx].state) || g_rows[idx].launcher_pid > 0;
}

static void upsert_row(const device_classification_t *c, device_ipc_state_t state) {
    int idx = find_row_index(c->device.path);
    device_row_t *r;
    if (idx < 0) {
        if (g_row_count >= DEVICE_STATE_MAX) {
            return;
        }
        idx = g_row_count++;
        r = &g_rows[idx];
        memset(r, 0, sizeof(*r));
        strncpy(r->usb_path, c->device.path, sizeof(r->usb_path) - 1);
    } else {
        r = &g_rows[idx];
    }
    format_vid_pid(c->device.vendor_id, r->vid, sizeof(r->vid));
    format_vid_pid(c->device.product_id, r->pid, sizeof(r->pid));
    r->state = state;
    r->last_error[0] = '\0';
    r->disconnected_at = 0;
    r->provision_batch[0] = '\0';
    r->launcher_pid = 0;
    r->provision_started_at = 0;
    format_iso8601(time(NULL), r->updated_at, sizeof(r->updated_at));
}

int device_state_set_provision_state(const char *usb_path, device_ipc_state_t state, const char *last_error,
                                     const char *provision_batch, pid_t launcher_pid) {
    int idx = find_row_index(usb_path);
    if (idx < 0) {
        return -1;
    }
    device_row_t *r = &g_rows[idx];
    r->state = state;
    if (last_error != NULL) {
        strncpy(r->last_error, last_error, sizeof(r->last_error) - 1);
    }
    if (provision_batch != NULL && provision_batch[0] != '\0') {
        strncpy(r->provision_batch, provision_batch, sizeof(r->provision_batch) - 1);
    }
    if (launcher_pid >= 0) {
        r->launcher_pid = launcher_pid;
    }
    if (state == DS_AUTHORIZATION_PENDING || state == DS_BRIDGE_STARTING) {
        if (r->provision_started_at == 0) {
            r->provision_started_at = time(NULL);
        }
    } else if (state != DS_AUTHORIZATION_DENIED && state != DS_FAILED) {
        r->provision_started_at = 0;
    }
    if (launcher_pid == 0) {
        r->launcher_pid = 0;
    }
    format_iso8601(time(NULL), r->updated_at, sizeof(r->updated_at));
    g_generation++;
    return device_state_save(NULL);
}

static int proc_alive(pid_t pid) {
    return pid > 0 && kill(pid, 0) == 0;
}

static int pty_usable(const char *pty_path) {
    if (pty_path == NULL || pty_path[0] == '\0') {
        return 0;
    }
    return access(pty_path, R_OK | W_OK) == 0;
}

/** True only when LIST_PORTS would export this row (live bridge IPC + usable PTY). */
static int row_port_is_exportable(const device_row_t *r) {
    if (r == NULL || r->state != DS_PTY_ACTIVE) {
        return 0;
    }
    if (r->registration_id[0] == '\0') {
        return 0;
    }
    return bridge_registry_is_port_exportable(r->registration_id);
}

int device_state_apply_classification(const enumeration_classification_t *classified) {
    if (classified == NULL) {
        return -1;
    }
    const char *present[USB_ENUM_MAX_DEVICES];
    int present_count = 0;
    for (int i = 0; i < classified->device_count; i++) {
        const device_classification_t *c = &classified->devices[i];
        int idx = find_row_index(c->device.path);
        device_ipc_state_t desired = (c->capability == SERIAL_CAP_CDC_ACM_CANDIDATE) ? DS_CANDIDATE
                                                                                     : DS_NOT_SERIAL_CAPABLE;

        if (desired == DS_NOT_SERIAL_CAPABLE) {
            if (idx >= 0 && provision_in_flight_state(g_rows[idx].state)) {
                provision_kill_launcher_for_path(c->device.path);
            }
            upsert_row(c, DS_NOT_SERIAL_CAPABLE);
        } else if (idx < 0) {
            upsert_row(c, DS_CANDIDATE);
        } else if (g_rows[idx].state == DS_PTY_ACTIVE) {
            if (g_rows[idx].usb_absent_latched) {
                if (g_rows[idx].registration_id[0] != '\0') {
                    bridge_registry_on_usb_unplug(g_rows[idx].usb_path);
                }
                upsert_row(c, DS_CANDIDATE);
                g_rows[idx].usb_absent_latched = 0;
            } else {
                int live = row_port_is_exportable(&g_rows[idx]) && pty_usable(g_rows[idx].pty_path);
                if (live) {
                    format_vid_pid(c->device.vendor_id, g_rows[idx].vid, sizeof(g_rows[idx].vid));
                    format_vid_pid(c->device.product_id, g_rows[idx].pid, sizeof(g_rows[idx].pid));
                    g_rows[idx].disconnected_at = 0;
                } else {
                    if (g_rows[idx].registration_id[0] != '\0') {
                        bridge_registry_on_usb_unplug(g_rows[idx].usb_path);
                    }
                    upsert_row(c, DS_CANDIDATE);
                }
            }
        } else if (g_rows[idx].state == DS_DISCONNECTED) {
            g_rows[idx].usb_absent_latched = 0;
            upsert_row(c, DS_CANDIDATE);
        } else if (g_rows[idx].state == DS_STALE) {
            upsert_row(c, DS_CANDIDATE);
        } else if (provision_in_flight_state(g_rows[idx].state)) {
            format_vid_pid(c->device.vendor_id, g_rows[idx].vid, sizeof(g_rows[idx].vid));
            format_vid_pid(c->device.product_id, g_rows[idx].pid, sizeof(g_rows[idx].pid));
            g_rows[idx].disconnected_at = 0;
        } else if (g_rows[idx].state == DS_AUTHORIZATION_DENIED || g_rows[idx].state == DS_FAILED) {
            format_vid_pid(c->device.vendor_id, g_rows[idx].vid, sizeof(g_rows[idx].vid));
            format_vid_pid(c->device.product_id, g_rows[idx].pid, sizeof(g_rows[idx].pid));
            g_rows[idx].disconnected_at = 0;
        } else {
            upsert_row(c, DS_CANDIDATE);
        }
        if (present_count < USB_ENUM_MAX_DEVICES) {
            present[present_count++] = c->device.path;
        }
    }
    time_t now = time(NULL);
    for (int i = 0; i < g_row_count; i++) {
        int found = 0;
        for (int j = 0; j < present_count; j++) {
            if (strcmp(g_rows[i].usb_path, present[j]) == 0) {
                found = 1;
                break;
            }
        }
        if (!found) {
            g_rows[i].usb_absent_latched = 1;
        }
        if (!found && g_rows[i].state != DS_DISCONNECTED) {
            if (g_rows[i].state == DS_PTY_ACTIVE || g_rows[i].state == DS_STALE ||
                g_rows[i].state == DS_BRIDGE_STARTING) {
                bridge_registry_on_usb_unplug(g_rows[i].usb_path);
            }
            if (provision_in_flight_state(g_rows[i].state) || g_rows[i].launcher_pid > 0) {
                provision_kill_launcher_for_path(g_rows[i].usb_path);
            }
            g_rows[i].state = DS_DISCONNECTED;
            g_rows[i].disconnected_at = now;
            g_rows[i].launcher_pid = 0;
            g_rows[i].provision_started_at = 0;
            strncpy(g_rows[i].last_error, "usb_unplugged", sizeof(g_rows[i].last_error) - 1);
            format_iso8601(now, g_rows[i].updated_at, sizeof(g_rows[i].updated_at));
        }
    }
    g_generation++;
    g_last_refresh_error[0] = '\0';
    int rc = device_state_save(NULL);
    device_state_reconcile_no_live_bridge("stage1_refresh");
    return rc;
}

static void prune_disconnected(void) {
    time_t now = time(NULL);
    int w = 0;
    for (int i = 0; i < g_row_count; i++) {
        if (g_rows[i].state == DS_DISCONNECTED && g_rows[i].disconnected_at > 0 &&
            (now - g_rows[i].disconnected_at) > DISCONNECTED_TTL_SEC) {
            continue;
        }
        if (w != i) {
            g_rows[w] = g_rows[i];
        }
        w++;
    }
    g_row_count = w;
}

void device_state_get_snapshot(device_snapshot_t *snap) {
    prune_disconnected();
    memset(snap, 0, sizeof(*snap));
    snap->count = g_row_count;
    snap->refresh_generation = g_generation;
    strncpy(snap->last_refresh_error, g_last_refresh_error, sizeof(snap->last_refresh_error) - 1);
    for (int i = 0; i < g_row_count; i++) {
        snap->rows[i] = g_rows[i];
    }
}

int device_state_count_pending_summary(void) {
    int n = 0;
    for (int i = 0; i < g_row_count; i++) {
        device_ipc_state_t s = g_rows[i].state;
        if (s == DS_AUTHORIZATION_PENDING || s == DS_BRIDGE_STARTING) {
            n++;
        }
    }
    return n;
}

int device_state_count_active_summary(void) {
    int n = 0;
    for (int i = 0; i < g_row_count; i++) {
        if (g_rows[i].state == DS_PTY_ACTIVE) {
            n++;
        }
    }
    return n;
}

int device_state_set_bridge_registration(const char *usb_path, const char *registration_id,
                                         const char *pty_path, pid_t bridge_pid,
                                         int64_t bridge_starttime, device_ipc_state_t state,
                                         int bridge_conn_slot) {
    int idx = find_row_index(usb_path);
    if (idx < 0) {
        return -1;
    }
    device_row_t *r = &g_rows[idx];
    r->state = state;
    if (registration_id != NULL) {
        strncpy(r->registration_id, registration_id, sizeof(r->registration_id) - 1);
    }
    if (pty_path != NULL) {
        strncpy(r->pty_path, pty_path, sizeof(r->pty_path) - 1);
    }
    if (bridge_pid > 0) {
        r->bridge_pid = bridge_pid;
    }
    if (bridge_starttime > 0) {
        r->bridge_starttime = bridge_starttime;
    }
    r->bridge_conn_slot = bridge_conn_slot;
    if (bridge_conn_slot >= 0) {
        r->socket_lost_at = 0;
    }
    if (state == DS_PTY_ACTIVE && r->registered_at[0] == '\0') {
        format_iso8601(time(NULL), r->registered_at, sizeof(r->registered_at));
    }
    format_iso8601(time(NULL), r->updated_at, sizeof(r->updated_at));
    g_generation++;
    return device_state_save(NULL);
}

int device_state_find_by_registration(const char *registration_id, device_row_t *out) {
    if (registration_id == NULL || registration_id[0] == '\0') {
        return -1;
    }
    for (int i = 0; i < g_row_count; i++) {
        if (strcmp(g_rows[i].registration_id, registration_id) == 0) {
            if (out != NULL) {
                *out = g_rows[i];
            }
            return 0;
        }
    }
    return -1;
}

void device_state_mark_socket_lost(const char *registration_id) {
    if (registration_id == NULL || registration_id[0] == '\0') {
        return;
    }
    for (int i = 0; i < g_row_count; i++) {
        if (strcmp(g_rows[i].registration_id, registration_id) == 0) {
            if (g_rows[i].socket_lost_at == 0) {
                g_rows[i].socket_lost_at = time(NULL);
            }
            g_rows[i].bridge_conn_slot = -1;
            format_iso8601(time(NULL), g_rows[i].updated_at, sizeof(g_rows[i].updated_at));
            g_generation++;
            device_state_save(NULL);
            return;
        }
    }
}

void device_state_reconcile_no_live_bridge(const char *reason) {
    const char *why = (reason != NULL && reason[0] != '\0') ? reason : "no_live_bridge";
    for (int i = 0; i < g_row_count; i++) {
        device_row_t *r = &g_rows[i];
        if (r->state == DS_PTY_ACTIVE) {
            if (!row_port_is_exportable(r)) {
                device_state_clear_registration(r->usb_path, DS_CANDIDATE, why);
            }
            continue;
        }
        if (r->state == DS_STALE) {
            device_state_clear_registration(r->usb_path, DS_CANDIDATE, why);
            continue;
        }
        if (r->state == DS_BRIDGE_STARTING) {
            int bridge_live = proc_alive(r->bridge_pid) && pty_usable(r->pty_path);
            int launcher_live = r->launcher_pid > 0 && proc_alive(r->launcher_pid);
            if (!bridge_live && !launcher_live) {
                device_state_clear_registration(r->usb_path, DS_CANDIDATE, why);
            }
            continue;
        }
        if (r->state == DS_AUTHORIZATION_PENDING && r->launcher_pid > 0 && !proc_alive(r->launcher_pid)) {
            device_state_set_provision_state(r->usb_path, DS_CANDIDATE, why, "", 0);
        }
    }
}

int device_state_clear_registration(const char *usb_path, device_ipc_state_t new_state,
                                    const char *last_error) {
    int idx = find_row_index(usb_path);
    if (idx < 0) {
        return -1;
    }
    device_row_t *r = &g_rows[idx];
    r->state = new_state;
    r->registration_id[0] = '\0';
    r->pty_path[0] = '\0';
    r->bridge_pid = 0;
    r->bridge_starttime = 0;
    r->registered_at[0] = '\0';
    r->bridge_conn_slot = -1;
    r->socket_lost_at = 0;
    if (last_error != NULL) {
        strncpy(r->last_error, last_error, sizeof(r->last_error) - 1);
    }
    r->launcher_pid = 0;
    r->provision_batch[0] = '\0';
    r->provision_started_at = 0;
    format_iso8601(time(NULL), r->updated_at, sizeof(r->updated_at));
    g_generation++;
    return device_state_save(NULL);
}

int device_state_find_path(const char *usb_path, device_row_t *out) {
    int idx = find_row_index(usb_path);
    if (idx < 0) {
        return -1;
    }
    if (out != NULL) {
        *out = g_rows[idx];
    }
    return 0;
}

void device_state_note_refresh_error(const char *msg) {
    if (msg != NULL) {
        strncpy(g_last_refresh_error, msg, sizeof(g_last_refresh_error) - 1);
    }
}