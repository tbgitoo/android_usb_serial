#include "device_state.h"
#include "stage1_refresh.h"

#include <errno.h>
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

static const char *state_string(device_ipc_state_t s) {
    switch (s) {
    case DS_CANDIDATE:
        return "candidate";
    case DS_NOT_SERIAL_CAPABLE:
        return "not_serial_capable";
    case DS_DISCONNECTED:
        return "disconnected";
    default:
        return "unknown";
    }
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
    /* Minimal reload: best-effort; fresh refresh will rebuild. */
    free(buf);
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
                    "\"updated_at\":\"%s\"}",
                i ? "," : "", r->usb_path, r->vid, r->pid, state_string(r->state), upd);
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
    format_iso8601(time(NULL), r->updated_at, sizeof(r->updated_at));
}

int device_state_apply_classification(const enumeration_classification_t *classified) {
    if (classified == NULL) {
        return -1;
    }
    const char *present[USB_ENUM_MAX_DEVICES];
    int present_count = 0;
    for (int i = 0; i < classified->device_count; i++) {
        const device_classification_t *c = &classified->devices[i];
        device_ipc_state_t st = (c->capability == SERIAL_CAP_CDC_ACM_CANDIDATE) ? DS_CANDIDATE
                                                                                : DS_NOT_SERIAL_CAPABLE;
        upsert_row(c, st);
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
        if (!found && g_rows[i].state != DS_DISCONNECTED) {
            g_rows[i].state = DS_DISCONNECTED;
            g_rows[i].disconnected_at = now;
            format_iso8601(now, g_rows[i].updated_at, sizeof(g_rows[i].updated_at));
        }
    }
    g_generation++;
    g_last_refresh_error[0] = '\0';
    return device_state_save(NULL);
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