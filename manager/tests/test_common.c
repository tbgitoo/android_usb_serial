#include "test_common.h"

#include "manager_runtime.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <signal.h>
#include <unistd.h>

#include <limits.h>

char g_run_dir[4096];
int g_failures = 0;

void test_fail(const char *name, const char *detail) {
    fprintf(stderr, "FAIL %s: %s\n", name, detail);
    g_failures++;
}

void test_pass(const char *name) {
    fprintf(stderr, "PASS %s\n", name);
}

int test_prepare_run_dir(void) {
    const char *base = getenv("TMPDIR");
    if (base == NULL || base[0] == '\0') {
        base = getenv("HOME");
    }
    if (base == NULL || base[0] == '\0') {
        return -1;
    }
    char tmpl[4096];
    if (snprintf(tmpl, sizeof(tmpl), "%s/a6a_mgr_XXXXXX", base) >= (int)sizeof(tmpl)) {
        return -1;
    }
    if (mkdtemp(tmpl) == NULL) {
        return -1;
    }
    strncpy(g_run_dir, tmpl, sizeof(g_run_dir) - 1);
    setenv("ANDROID_USB_SERIAL_RUN_DIR", g_run_dir, 1);
    char state_dir[4096];
    snprintf(state_dir, sizeof(state_dir), "%s/state", g_run_dir);
    setenv("ANDROID_USB_SERIAL_STATE_DIR", state_dir, 1);
    setenv("ANDROID_USB_SERIAL_DISABLE_REFRESH", "1", 1);
    return manager_ensure_run_dir(g_run_dir);
}

int test_path_join(char *buf, size_t n, const char *name) {
    return snprintf(buf, n, "%s/%s", g_run_dir, name) < (int)n ? 0 : -1;
}

void test_resolve_fixture_dir(char *buf, size_t buflen) {
    if (buf == NULL || buflen == 0) {
        return;
    }
    const char *env = getenv("ANDROID_USB_SERIAL_FIXTURE_DIR");
    if (env != NULL && env[0] != '\0') {
        strncpy(buf, env, buflen - 1);
        buf[buflen - 1] = '\0';
        return;
    }
    char legacy[PATH_MAX];
    if (getcwd(legacy, sizeof(legacy)) != NULL) {
        char candidate[PATH_MAX];
        snprintf(candidate, sizeof(candidate), "%s/../../tests/fixtures/usb_enumeration", legacy);
        if (access(candidate, R_OK) == 0) {
            strncpy(buf, candidate, buflen - 1);
            buf[buflen - 1] = '\0';
            return;
        }
        snprintf(candidate, sizeof(candidate), "%s/tests/fixtures", legacy);
        if (access(candidate, R_OK) == 0) {
            strncpy(buf, candidate, buflen - 1);
            buf[buflen - 1] = '\0';
            return;
        }
    }
    strncpy(buf, "tests/fixtures", buflen - 1);
    buf[buflen - 1] = '\0';
}

void test_set_manager_bin_from_argv(const char *argv0) {
    if (argv0 == NULL) {
        return;
    }
    char buf[4096];
    strncpy(buf, argv0, sizeof(buf) - 1);
    buf[sizeof(buf) - 1] = '\0';
    char *slash = strrchr(buf, '/');
    if (slash != NULL) {
        strcpy(slash + 1, "android_usb_serial_manager");
        setenv("MANAGER_BIN", buf, 1);
    }
}

pid_t test_spawn_manager(void) {
    const char *bin = getenv("MANAGER_BIN");
    pid_t pid = fork();
    if (pid == 0) {
        if (bin != NULL) {
            execl(bin, "android_usb_serial_manager", (char *)NULL);
        }
        execlp("android_usb_serial_manager", "android_usb_serial_manager", (char *)NULL);
        _exit(127);
    }
    return pid;
}

int test_wait_manager_ready(pid_t pid, int timeout_ms) {
    char pid_path[512];
    test_path_join(pid_path, sizeof(pid_path), MANAGER_PID_NAME);
    for (int i = 0; i < timeout_ms / 50; i++) {
        if (kill(pid, 0) != 0) {
            return -1;
        }
        FILE *f = fopen(pid_path, "r");
        if (f != NULL) {
            int mpid = -1;
            if (fscanf(f, "%d", &mpid) == 1 && mpid == (int)pid) {
                fclose(f);
                return 0;
            }
            fclose(f);
        }
        usleep(50000);
    }
    return -1;
}

int test_connect_sock(void) {
    char sock_path[512];
    test_path_join(sock_path, sizeof(sock_path), MANAGER_SOCK_NAME);
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        return -1;
    }
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    strncpy(addr.sun_path, sock_path, sizeof(addr.sun_path) - 1);
    if (connect(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0) {
        close(fd);
        return -1;
    }
    return fd;
}

void test_stop_manager_graceful(pid_t pid) {
    kill(pid, SIGTERM);
    int status = 0;
    waitpid(pid, &status, 0);
}