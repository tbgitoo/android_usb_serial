#include "ipc_v1.h"
#include "stage1_refresh.h"

#include <stdio.h>
#include <string.h>
#include <time.h>

static time_t g_start_time;

void ipc_server_set_start_time(time_t t) {
    g_start_time = t;
}

time_t ipc_server_start_time(void) {
    return g_start_time;
}

static int json_extract_string(const char *s, const char *key, char *out, size_t outlen) {
    char pat[64];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(s, pat);
    if (p == NULL) {
        return 0;
    }
    p += strlen(pat);
    p += strspn(p, " \t\n\r:");
    p += strspn(p, " \t\n\r");
    if (*p != '"') {
        return -1;
    }
    p++;
    size_t o = 0;
    while (*p && *p != '"') {
        if (*p == '\\' && p[1]) {
            p++;
        }
        if (o + 1 < outlen) {
            out[o++] = *p;
        }
        p++;
    }
    if (*p != '"') {
        return -1;
    }
    out[o] = '\0';
    return 1;
}

static int json_extract_int(const char *s, const char *key, int *out) {
    char pat[64];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(s, pat);
    if (p == NULL) {
        return 0;
    }
    p += strlen(pat);
    p += strspn(p, " \t\n\r:");
    return sscanf(p, "%d", out) == 1 ? 1 : -1;
}

static int json_extract_bool(const char *s, const char *key, int *out) {
    char pat[64];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(s, pat);
    if (p == NULL) {
        return 0;
    }
    p += strlen(pat);
    p += strspn(p, " \t\n\r:");
    if (strncmp(p, "true", 4) == 0) {
        *out = 1;
        return 1;
    }
    if (strncmp(p, "false", 5) == 0) {
        *out = 0;
        return 1;
    }
    return -1;
}

static int json_minimal_valid(const char *line, size_t len) {
    if (len == 0) {
        return 0;
    }
    int depth = 0;
    int in_str = 0;
    int esc = 0;
    for (size_t i = 0; i < len; i++) {
        char c = line[i];
        if (in_str) {
            if (esc) {
                esc = 0;
                continue;
            }
            if (c == '\\') {
                esc = 1;
                continue;
            }
            if (c == '"') {
                in_str = 0;
            }
            continue;
        }
        if (c == '"') {
            in_str = 1;
            continue;
        }
        if (c == '{') {
            depth++;
        } else if (c == '}') {
            depth--;
            if (depth < 0) {
                return 0;
            }
        }
    }
    return !in_str && depth == 0;
}

int ipc_parse_request_line(const char *line, size_t len, ipc_request_t *out) {
    memset(out, 0, sizeof(*out));
    while (len > 0 && (line[len - 1] == '\n' || line[len - 1] == '\r')) {
        len--;
    }
    if (len == 0 || len > IPC_MAX_LINE) {
        return -1;
    }
    if (!json_minimal_valid(line, len)) {
        return -1;
    }
    int iver = 0;
    if (json_extract_int(line, "ipc_version", &iver) != 1) {
        return -1;
    }
    out->ipc_version = iver;
    out->has_ipc_version = 1;
    int got_id = json_extract_string(line, "id", out->id, sizeof(out->id));
    if (got_id == 1) {
        out->has_id = 1;
    }
    if (strstr(line, "\"role\"") != NULL && strstr(line, "\"bridge\"") != NULL) {
        out->is_bridge_hello = 1;
        out->valid = 1;
        return 0;
    }
    int got_m = json_extract_string(line, "method", out->method, sizeof(out->method));
    if (got_m == 1) {
        out->has_method = 1;
    }
    int prov = -1;
    if (json_extract_bool(line, "provision", &prov) == 1) {
        out->provision = prov;
    }
    if (json_extract_string(line, "provision_batch", out->provision_batch, sizeof(out->provision_batch)) ==
        1) {
        out->has_provision_batch = 1;
    }
    if (json_extract_string(line, "usb_path", out->usb_path, sizeof(out->usb_path)) == 1) {
        out->has_usb_path = 1;
    }
    out->valid = 1;
    return 0;
}

int ipc_format_error(char *buf, size_t buflen, int ipc_version, const char *id, const char *code,
                     const char *msg) {
    const char *rid = (id != NULL && id[0]) ? id : "";
    int n = snprintf(buf, buflen,
                     "{\"ipc_version\":%d,\"id\":\"%s\",\"ok\":false,\"error\":{\"code\":\"%s\","
                     "\"message\":\"%s\"}}\n",
                     ipc_version > 0 ? ipc_version : IPC_VERSION, rid, code, msg);
    return (n < 0 || (size_t)n >= buflen) ? -1 : n;
}

int ipc_format_ping_ok(char *buf, size_t buflen, const char *id, int uptime_sec) {
    int n =
        snprintf(buf, buflen,
                 "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{\"manager_version\":\"%s\","
                 "\"ipc_version\":1,\"uptime_sec\":%d}}\n",
                 id, MANAGER_VERSION, uptime_sec);
    return (n < 0 || (size_t)n >= buflen) ? -1 : n;
}

int ipc_format_list_ports_ok(char *buf, size_t buflen, const char *id, int provision,
                             const char *provision_batch) {
    if (provision_batch != NULL && provision_batch[0] != '\0') {
        int n = snprintf(buf, buflen,
                         "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{\"ports\":[],"
                         "\"provision_batch\":\"%s\"}}\n",
                         id, provision_batch);
        return (n < 0 || (size_t)n >= buflen) ? -1 : n;
    }
    (void)provision;
    int n = snprintf(buf, buflen,
                     "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{\"ports\":[]}}\n", id);
    return (n < 0 || (size_t)n >= buflen) ? -1 : n;
}

static const char *ipc_state_str(device_ipc_state_t s) {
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

int ipc_format_get_status_snapshot(char *buf, size_t buflen, const char *id,
                                   const device_snapshot_t *snap, const char *filter_usb_path) {
    if (snap == NULL) {
        return -1;
    }
    int off = snprintf(buf, buflen,
                       "{\"ipc_version\":1,\"id\":\"%s\",\"ok\":true,\"result\":{\"devices\":[", id);
    if (off < 0 || (size_t)off >= buflen) {
        return -1;
    }
    int written = 0;
    for (int i = 0; i < snap->count; i++) {
        const device_row_t *r = &snap->rows[i];
        if (filter_usb_path != NULL && filter_usb_path[0] != '\0' &&
            strcmp(r->usb_path, filter_usb_path) != 0) {
            continue;
        }
        int n = snprintf(
            buf + off, buflen - (size_t)off,
            "%s{\"usb_path\":\"%s\",\"vid\":\"%s\",\"pid\":\"%s\",\"state\":\"%s\","
            "\"registration_id\":\"\",\"pty_path\":\"\",\"updated_at\":\"%s\",\"last_error\":\"%s\"}",
            written ? "," : "", r->usb_path, r->vid, r->pid, ipc_state_str(r->state), r->updated_at,
            r->last_error);
        if (n < 0 || (size_t)(off + n) >= buflen) {
            return -1;
        }
        off += n;
        written++;
    }
    if (filter_usb_path != NULL && filter_usb_path[0] != '\0' && written == 0) {
        return -2;
    }
    int n = snprintf(buf + off, buflen - (size_t)off, "],\"summary\":{\"active\":0,\"pending\":0}}}\n");
    if (n < 0 || (size_t)(off + n) >= buflen) {
        return -1;
    }
    return off + n;
}

int ipc_format_get_status_not_found(char *buf, size_t buflen, const char *id, const char *usb_path) {
    (void)usb_path;
    int n = ipc_format_error(buf, buflen, 1, id, "not_found", "usb_path unknown");
    return n;
}

int ipc_dispatch_client_request(const ipc_request_t *req, char *out_buf, size_t out_buflen,
                                int *close_after) {
    *close_after = 0;
    if (!req->has_ipc_version || req->ipc_version != IPC_VERSION) {
        *close_after = 1;
        return ipc_format_error(out_buf, out_buflen, req->has_ipc_version ? req->ipc_version : IPC_VERSION,
                                req->has_id ? req->id : "", "unsupported_ipc_version",
                                "ipc_version must be 1");
    }
    if (req->is_bridge_hello) {
        *close_after = 1;
        return ipc_format_error(out_buf, out_buflen, IPC_VERSION, req->has_id ? req->id : "",
                                "not_implemented", "bridge role available in A8");
    }
    if (!req->has_id || !req->has_method) {
        return ipc_format_error(out_buf, out_buflen, IPC_VERSION, req->has_id ? req->id : "",
                                "invalid_request", "missing required fields");
    }
    int uptime = (int)(time(NULL) - g_start_time);
    if (uptime < 0) {
        uptime = 0;
    }
    if (strcmp(req->method, "PING") == 0) {
        return ipc_format_ping_ok(out_buf, out_buflen, req->id, uptime);
    }
    if (strcmp(req->method, "GET_STATUS") == 0) {
        device_snapshot_t snap;
        device_state_get_snapshot(&snap);
        const char *filter = (req->has_usb_path && req->usb_path[0] != '\0') ? req->usb_path : NULL;
        int gs = ipc_format_get_status_snapshot(out_buf, out_buflen, req->id, &snap, filter);
        if (gs == -2) {
            return ipc_format_get_status_not_found(out_buf, out_buflen, req->id, req->usb_path);
        }
        return gs;
    }
    if (strcmp(req->method, "LIST_PORTS") == 0) {
        if (req->provision < 0) {
            return ipc_format_error(out_buf, out_buflen, IPC_VERSION, req->id, "invalid_request",
                                    "LIST_PORTS requires params.provision");
        }
        if (req->provision) {
            stage1_refresh_kick();
        }
        const char *batch = req->has_provision_batch ? req->provision_batch : NULL;
        return ipc_format_list_ports_ok(out_buf, out_buflen, req->id, req->provision, batch);
    }
    return ipc_format_error(out_buf, out_buflen, IPC_VERSION, req->id, "unknown_method",
                            "unsupported method");
}