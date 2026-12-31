#include "ipc_json.h"

#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static const char *params_region(const char *line) {
    const char *p = strstr(line, "\"params\"");
    return p != NULL ? p : line;
}

int ipc_json_param_string(const char *line, const char *key, char *out, size_t outlen) {
    const char *region = params_region(line);
    char pat[64];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(region, pat);
    if (p == NULL) {
        return 0;
    }
    p += strlen(pat);
    p += strspn(p, " \t\n\r:");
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
    out[o] = '\0';
    return 1;
}

int ipc_json_param_int(const char *line, const char *key, int *out) {
    const char *region = params_region(line);
    char pat[64];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(region, pat);
    if (p == NULL) {
        return 0;
    }
    p += strlen(pat);
    p += strspn(p, " \t\n\r:");
    return sscanf(p, "%d", out) == 1 ? 1 : -1;
}

int ipc_json_param_int64(const char *line, const char *key, int64_t *out) {
    const char *region = params_region(line);
    char pat[64];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(region, pat);
    if (p == NULL) {
        return 0;
    }
    p += strlen(pat);
    p += strspn(p, " \t\n\r:");
    long long v = 0;
    if (sscanf(p, "%lld", &v) != 1) {
        return -1;
    }
    *out = (int64_t)v;
    return 1;
}

int ipc_json_is_type(const char *line, const char *type) {
    char pat[48];
    snprintf(pat, sizeof(pat), "\"type\":\"%s\"", type);
    if (strstr(line, pat) != NULL) {
        return 1;
    }
    snprintf(pat, sizeof(pat), "\"type\": \"%s\"", type);
    return strstr(line, pat) != NULL;
}

int ipc_json_has_method(const char *line, const char *method) {
    char pat[64];
    snprintf(pat, sizeof(pat), "\"method\":\"%s\"", method);
    if (strstr(line, pat) != NULL) {
        return 1;
    }
    snprintf(pat, sizeof(pat), "\"method\": \"%s\"", method);
    return strstr(line, pat) != NULL;
}

void ipc_generate_uuid(char *out, size_t outlen) {
    unsigned char b[16];
    int fd = open("/dev/urandom", O_RDONLY);
    if (fd >= 0) {
        (void)read(fd, b, sizeof(b));
        close(fd);
    } else {
        for (int i = 0; i < 16; i++) {
            b[i] = (unsigned char)(rand() & 0xFF);
        }
    }
    b[6] = (unsigned char)((b[6] & 0x0f) | 0x40);
    b[8] = (unsigned char)((b[8] & 0x3f) | 0x80);
    snprintf(out, outlen,
             "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x", b[0], b[1],
             b[2], b[3], b[4], b[5], b[6], b[7], b[8], b[9], b[10], b[11], b[12], b[13], b[14],
             b[15]);
}

int64_t ipc_linux_proc_starttime(pid_t pid) {
    if (pid <= 0) {
        return -1;
    }
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/stat", (int)pid);
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        return -1;
    }
    char buf[4096];
    if (fgets(buf, sizeof(buf), f) == NULL) {
        fclose(f);
        return -1;
    }
    fclose(f);
    const char *rp = strrchr(buf, ')');
    if (rp == NULL) {
        return -1;
    }
    long long st = 0;
    int field = 0;
    for (const char *s = rp + 2; *s; s++) {
        if (*s == ' ') {
            continue;
        }
        field++;
        if (field == 20) {
            if (sscanf(s, "%lld", &st) == 1) {
                return (int64_t)st;
            }
            break;
        }
        while (*s && *s != ' ') {
            s++;
        }
    }
    return -1;
}

int ipc_linux_signal_if_identity(pid_t pid, int64_t starttime, int sig) {
    if (pid <= 0 || starttime <= 0) {
        return -1;
    }
    if (kill(pid, 0) != 0) {
        return -2;
    }
    int64_t actual = ipc_linux_proc_starttime(pid);
    if (actual < 0) {
        return -1;
    }
    if (actual != starttime) {
        return -1;
    }
    return kill(pid, sig) == 0 ? 0 : -1;
}