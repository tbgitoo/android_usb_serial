/*
 * Mock bridge client for G1-R lifecycle tests (manager socket, no USB).
 */
#include <fcntl.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>

static void status_write(const char *path, const char *msg) {
    if (path == NULL || path[0] == '\0') {
        return;
    }
    FILE *f = fopen(path, "a");
    if (f != NULL) {
        fprintf(f, "%s\n", msg);
        fclose(f);
    }
}

static int64_t self_starttime(void) {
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
    const char *rp = strrchr(line, ')');
    if (rp == NULL) {
        return 0;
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
    return 0;
}

static int write_line(int fd, const char *line) {
    size_t len = strlen(line);
    return write(fd, line, len) == (ssize_t)len ? 0 : -1;
}

static int read_line(int fd, char *buf, size_t buflen, int timeout_ms) {
    struct pollfd pfd = {.fd = fd, .events = POLLIN};
    size_t off = 0;
    while (off + 1 < buflen) {
        int pr = poll(&pfd, 1, timeout_ms);
        if (pr <= 0) {
            return -1;
        }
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

static int connect_sock(const char *run_dir) {
    char path[512];
    snprintf(path, sizeof(path), "%s/manager.sock", run_dir);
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

static int session_register(int fd, const char *usb_path, const char *pty_path, char *reg_out,
                            size_t reg_len) {
    char line[1024];
    char resp[2048];
    pid_t pid = getpid();
    int64_t st = self_starttime();
    if (st <= 0) {
        st = 424242;
    }
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"type\":\"hello\",\"role\":\"bridge\",\"params\":{\"bridge_pid\":%d,"
             "\"bridge_starttime\":%lld}}\n",
             (int)pid, (long long)st);
    if (write_line(fd, line) != 0 || read_line(fd, resp, sizeof(resp), 5000) != 0) {
        return -1;
    }
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"reg1\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             usb_path, (int)pid, (long long)st, pty_path);
    if (write_line(fd, line) != 0 || read_line(fd, resp, sizeof(resp), 5000) != 0) {
        return -1;
    }
    const char *p = strstr(resp, "\"registration_id\":\"");
    if (p == NULL) {
        return -1;
    }
    p += strlen("\"registration_id\":\"");
    size_t o = 0;
    while (*p && *p != '"' && o + 1 < reg_len) {
        reg_out[o++] = *p++;
    }
    reg_out[o] = '\0';
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"rdy1\",\"method\":\"BRIDGE_READY\",\"params\":{"
             "\"registration_id\":\"%s\"}}\n",
             reg_out);
    if (write_line(fd, line) != 0 || read_line(fd, resp, sizeof(resp), 5000) != 0) {
        return -1;
    }
    return 0;
}

static int wait_for_shutdown_or_hangup(int fd, const char *status_path, int timeout_ms) {
    char buf[512];
    int deadline = timeout_ms;
    while (deadline > 0) {
        int slice = deadline > 500 ? 500 : deadline;
        if (read_line(fd, buf, sizeof(buf), slice) != 0) {
            return -1;
        }
        if (strstr(buf, "SHUTDOWN_BRIDGE") != NULL) {
            status_write(status_path, "shutdown_received");
            return 0;
        }
        deadline -= slice;
    }
    return -1;
}

int main(int argc, char **argv) {
    const char *run_dir = getenv("ANDROID_USB_SERIAL_RUN_DIR");
    const char *usb_path = getenv("MOCK_BRIDGE_USB_PATH");
    const char *pty_path = getenv("MOCK_BRIDGE_PTY_PATH");
    const char *status_path = getenv("MOCK_BRIDGE_STATUS_FILE");
    int reconnect = getenv("MOCK_BRIDGE_RECONNECT") != NULL;

    if (run_dir == NULL || usb_path == NULL || pty_path == NULL) {
        fprintf(stderr, "mock_g1r_bridge: missing env\n");
        return 2;
    }
    if (argc >= 2 && strcmp(argv[1], "--help") == 0) {
        fprintf(stderr, "mock_g1r_bridge: env RUN_DIR USB PTY STATUS_FILE [RECONNECT]\n");
        return 0;
    }

    status_write(status_path, "starting");

    for (int attempt = 0; attempt < (reconnect ? 3 : 1); attempt++) {
        if (attempt > 0) {
            status_write(status_path, "reconnecting");
            sleep(2);
        }
        int fd = connect_sock(run_dir);
        if (fd < 0) {
            status_write(status_path, "connect_failed");
            continue;
        }
        char reg[48];
        if (session_register(fd, usb_path, pty_path, reg, sizeof(reg)) != 0) {
            status_write(status_path, "register_failed");
            close(fd);
            return 1;
        }
        status_write(status_path, "ready");

        if (wait_for_shutdown_or_hangup(fd, status_path, reconnect ? 60000 : 45000) == 0) {
            char goodbye[256];
            snprintf(goodbye, sizeof(goodbye),
                     "{\"type\":\"goodbye\",\"params\":{\"registration_id\":\"%s\",\"reason\":\"shutdown_ack\"}}\n",
                     reg);
            write_line(fd, goodbye);
            status_write(status_path, "goodbye_sent");
            close(fd);
            return 0;
        }
        status_write(status_path, "socket_lost");
        close(fd);
        if (!reconnect) {
            return 1;
        }
    }
    status_write(status_path, "reconnect_failed");
    return 1;
}