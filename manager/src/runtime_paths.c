#include "manager_runtime.h"

#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <limits.h>
#include <stdio.h>
#include <string.h>
#include <sys/file.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>

static int join_path(char *buf, size_t buflen, const char *dir, const char *name) {
    int n = snprintf(buf, buflen, "%s/%s", dir, name);
    if (n < 0 || (size_t)n >= buflen) {
        errno = ENAMETOOLONG;
        return -1;
    }
    return 0;
}

int manager_resolve_run_dir(char *buf, size_t buflen) {
    const char *override = getenv("ANDROID_USB_SERIAL_RUN_DIR");
    if (override != NULL && override[0] != '\0') {
        if (strlen(override) >= buflen) {
            errno = ENAMETOOLONG;
            return -1;
        }
        strncpy(buf, override, buflen - 1);
        buf[buflen - 1] = '\0';
        return 0;
    }
    const char *home = getenv("HOME");
    if (home == NULL || home[0] == '\0') {
        errno = ENOENT;
        return -1;
    }
    int n = snprintf(buf, buflen, "%s/%s", home, MANAGER_DEFAULT_RUN_REL);
    if (n < 0 || (size_t)n >= buflen) {
        errno = ENAMETOOLONG;
        return -1;
    }
    return 0;
}

int manager_resolve_state_dir(char *buf, size_t buflen) {
    const char *override = getenv("ANDROID_USB_SERIAL_STATE_DIR");
    if (override != NULL && override[0] != '\0') {
        if (strlen(override) >= buflen) {
            errno = ENAMETOOLONG;
            return -1;
        }
        strncpy(buf, override, buflen - 1);
        buf[buflen - 1] = '\0';
        return 0;
    }
    const char *home = getenv("HOME");
    if (home == NULL || home[0] == '\0') {
        errno = ENOENT;
        return -1;
    }
    int n = snprintf(buf, buflen, "%s/%s", home, MANAGER_DEFAULT_STATE_REL);
    if (n < 0 || (size_t)n >= buflen) {
        errno = ENAMETOOLONG;
        return -1;
    }
    return 0;
}

int manager_ensure_run_dir(const char *run_dir) {
    struct stat st;
    if (stat(run_dir, &st) == 0) {
        if (!S_ISDIR(st.st_mode)) {
            errno = ENOTDIR;
            return -1;
        }
        if (chmod(run_dir, 0700) != 0) {
            return -1;
        }
        return 0;
    }
    if (mkdir(run_dir, 0700) != 0) {
        return -1;
    }
    return 0;
}

static int path_lock(char *buf, size_t buflen, const char *run_dir) {
    return join_path(buf, buflen, run_dir, MANAGER_LOCK_NAME);
}

static int path_pid(char *buf, size_t buflen, const char *run_dir) {
    return join_path(buf, buflen, run_dir, MANAGER_PID_NAME);
}

static int path_sock(char *buf, size_t buflen, const char *run_dir) {
    return join_path(buf, buflen, run_dir, MANAGER_SOCK_NAME);
}

int manager_acquire_singleton_lock(const char *run_dir, int *lock_fd) {
    char lock_path[PATH_MAX];
    if (path_lock(lock_path, sizeof(lock_path), run_dir) != 0) {
        return -1;
    }
    int fd = open(lock_path, O_RDWR | O_CREAT, 0600);
    if (fd < 0) {
        return -1;
    }
    if (flock(fd, LOCK_EX | LOCK_NB) != 0) {
        int err = errno;
        close(fd);
        errno = err;
        if (err == EWOULDBLOCK) {
            return 1;
        }
        return -1;
    }
    *lock_fd = fd;
    return 0;
}

int manager_write_pid_file(const char *run_dir) {
    char pid_path[PATH_MAX];
    char tmp_path[PATH_MAX];
    if (path_pid(pid_path, sizeof(pid_path), run_dir) != 0) {
        return -1;
    }
    if (snprintf(tmp_path, sizeof(tmp_path), "%s.tmp.%d", pid_path, getpid()) >= (int)sizeof(tmp_path)) {
        errno = ENAMETOOLONG;
        return -1;
    }
    FILE *f = fopen(tmp_path, "we");
    if (f == NULL) {
        return -1;
    }
    if (fprintf(f, "%d\n", (int)getpid()) < 0) {
        fclose(f);
        unlink(tmp_path);
        return -1;
    }
    if (fflush(f) != 0 || fclose(f) != 0) {
        unlink(tmp_path);
        return -1;
    }
    if (rename(tmp_path, pid_path) != 0) {
        unlink(tmp_path);
        return -1;
    }
    return 0;
}

int manager_remove_stale_socket(const char *run_dir) {
    char sock_path[PATH_MAX];
    if (path_sock(sock_path, sizeof(sock_path), run_dir) != 0) {
        return -1;
    }
    struct stat st;
    if (stat(sock_path, &st) != 0) {
        if (errno == ENOENT) {
            return 0;
        }
        return -1;
    }
    if (!S_ISSOCK(st.st_mode)) {
        errno = EINVAL;
        return -1;
    }
    if (unlink(sock_path) != 0) {
        return -1;
    }
    return 0;
}

int manager_cleanup_runtime_files(const char *run_dir) {
    char pid_path[PATH_MAX];
    char sock_path[PATH_MAX];
    if (path_pid(pid_path, sizeof(pid_path), run_dir) != 0) {
        return -1;
    }
    if (path_sock(sock_path, sizeof(sock_path), run_dir) != 0) {
        return -1;
    }
    unlink(sock_path);
    unlink(pid_path);
    return 0;
}

int manager_listen_socket(const char *run_dir) {
    char sock_path[PATH_MAX];
    if (path_sock(sock_path, sizeof(sock_path), run_dir) != 0) {
        return -1;
    }
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        return -1;
    }
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    strncpy(addr.sun_path, sock_path, sizeof(addr.sun_path) - 1);
    if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0) {
        close(fd);
        return -1;
    }
    chmod(sock_path, 0600);
    if (listen(fd, 16) != 0) {
        close(fd);
        unlink(sock_path);
        return -1;
    }
    return fd;
}

int manager_accept_client(int listen_fd) {
    return accept(listen_fd, NULL, NULL);
}