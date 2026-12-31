/*
 * Minimal manager IPC v1 bridge client (A8).
 * Optional when ANDROID_USB_SERIAL_RUN_DIR or manager.sock path is configured.
 */
#include <errno.h>
#include <fcntl.h>
#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

static char g_registration_id[48];

static int resolve_sock_path(char *buf, size_t n) {
    const char *override = getenv("ANDROID_USB_SERIAL_MANAGER_SOCK");
    if (override != NULL && override[0] != '\0') {
        strncpy(buf, override, n - 1);
        return 0;
    }
    const char *run = getenv("ANDROID_USB_SERIAL_RUN_DIR");
    const char *home = getenv("HOME");
    if (run != NULL && run[0] != '\0') {
        snprintf(buf, n, "%s/manager.sock", run);
        return 0;
    }
    if (home != NULL) {
        snprintf(buf, n, "%s/.android_usb_serial/run/manager.sock", home);
        return 0;
    }
    return -1;
}

/** Linux /proc/pid/stat field 22 (starttime jiffies) — same indexing as manager ipc_json.c */
static int64_t starttime_from_proc_stat_line(const char *line) {
    const char *rp = strrchr(line, ')');
    if (rp == NULL) {
        return 0;
    }
    long long st = 0;
    int field = 0;
    for (const char *s = rp + 2; *s != '\0'; s++) {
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
    return 0;
}

static int64_t read_self_starttime(void) {
    FILE *f = fopen("/proc/self/stat", "r");
    if (f == NULL) {
        return 0;
    }
    char line[1024];
    if (fgets(line, sizeof(line), f) == NULL) {
        fclose(f);
        return 0;
    }
    fclose(f);
    return starttime_from_proc_stat_line(line);
}

static int connect_manager(void) {
    char path[512];
    if (resolve_sock_path(path, sizeof(path)) != 0) {
        return -1;
    }
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        return -1;
    }
    struct sockaddr_un sa;
    memset(&sa, 0, sizeof(sa));
    sa.sun_family = AF_UNIX;
    strncpy(sa.sun_path, path, sizeof(sa.sun_path) - 1);
    if (connect(fd, (struct sockaddr *)&sa, sizeof(sa)) != 0) {
        close(fd);
        return -1;
    }
    return fd;
}

static int write_line(int fd, const char *line) {
    size_t len = strlen(line);
    return write(fd, line, len) == (ssize_t)len ? 0 : -1;
}

static int read_line(int fd, char *buf, size_t buflen) {
    size_t off = 0;
    while (off + 1 < buflen) {
        ssize_t nr = read(fd, buf + off, buflen - off - 1);
        if (nr <= 0) {
            return -1;
        }
        off += (size_t)nr;
        buf[off] = '\0';
        if (strchr(buf, '\n') != NULL) {
            return 0;
        }
    }
    return -1;
}

int manager_ipc_available(void) {
    char path[512];
    return resolve_sock_path(path, sizeof(path)) == 0;
}

int manager_ipc_session_start(pid_t bridge_pid) {
    int fd = connect_manager();
    if (fd < 0) {
        return -1;
    }
    char hello[512];
    int64_t st = read_self_starttime();
    snprintf(hello, sizeof(hello),
             "{\"ipc_version\":1,\"type\":\"hello\",\"role\":\"bridge\",\"params\":{\"bridge_pid\":%d,"
             "\"bridge_starttime\":%lld}}\n",
             (int)bridge_pid, (long long)st);
    if (write_line(fd, hello) != 0) {
        close(fd);
        return -1;
    }
    char resp[1024];
    if (read_line(fd, resp, sizeof(resp)) != 0) {
        close(fd);
        return -1;
    }
    /* Keep manager IPC away from low fds that USB/PTY code paths may use. */
    int hi = fcntl(fd, F_DUPFD, 100);
    if (hi >= 0) {
        close(fd);
        fd = hi;
    }
    int fl = fcntl(fd, F_GETFD);
    if (fl >= 0) {
        (void)fcntl(fd, F_SETFD, fl | FD_CLOEXEC);
    }
    return fd;
}

int manager_ipc_register_bridge(int fd, const char *usb_path, const char *pty_path, const char *vid,
                                const char *pid, pid_t bridge_pid) {
    int64_t st = read_self_starttime();
    char req[1024];
    snprintf(req, sizeof(req),
             "{\"ipc_version\":1,\"id\":\"reg1\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"%s\",\"pid\":\"%s\",\"ipc_version\":1}}\n",
             usb_path, (int)bridge_pid, (long long)st, pty_path, vid, pid);
    if (write_line(fd, req) != 0) {
        return -1;
    }
    char resp[1024];
    if (read_line(fd, resp, sizeof(resp)) != 0) {
        return -1;
    }
    const char *p = strstr(resp, "\"registration_id\":\"");
    if (p == NULL) {
        fprintf(stderr, "manager_ipc_register_bridge response: %s\n", resp);
        return -1;
    }
    p += strlen("\"registration_id\":\"");
    size_t o = 0;
    while (*p && *p != '"' && o + 1 < sizeof(g_registration_id)) {
        g_registration_id[o++] = *p++;
    }
    g_registration_id[o] = '\0';
    return g_registration_id[0] != '\0' ? 0 : -1;
}

int manager_ipc_bridge_ready(int fd) {
    if (g_registration_id[0] == '\0') {
        return -1;
    }
    char req[512];
    snprintf(req, sizeof(req),
             "{\"ipc_version\":1,\"id\":\"rdy1\",\"method\":\"BRIDGE_READY\",\"params\":{"
             "\"registration_id\":\"%s\"}}\n",
             g_registration_id);
    if (write_line(fd, req) != 0) {
        return -1;
    }
    char resp[512];
    return read_line(fd, resp, sizeof(resp));
}

void manager_ipc_goodbye(int fd, const char *reason) {
    if (fd < 0) {
        return;
    }
    char req[512];
    snprintf(req, sizeof(req),
             "{\"type\":\"goodbye\",\"params\":{\"registration_id\":\"%s\",\"reason\":\"%s\"}}\n",
             g_registration_id, reason != NULL ? reason : "shutdown");
    write_line(fd, req);
    close(fd);
}

const char *manager_ipc_registration_id(void) { return g_registration_id; }

int manager_ipc_poll_shutdown(int fd) {
    if (fd < 0) {
        return 0;
    }
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) {
        (void)fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    }
    char buf[512];
    ssize_t nr = read(fd, buf, sizeof(buf) - 1);
    if (nr <= 0) {
        return 0;
    }
    buf[nr] = '\0';
    return strstr(buf, "SHUTDOWN_BRIDGE") != NULL ? 1 : 0;
}