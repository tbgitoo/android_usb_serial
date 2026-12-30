#include "manager_runtime.h"

#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static volatile sig_atomic_t g_stop = 0;

static void on_signal(int sig) {
    (void)sig;
    g_stop = 1;
}

static int install_handlers(void) {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = on_signal;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = 0;
    if (sigaction(SIGTERM, &sa, NULL) != 0) {
        return -1;
    }
    if (sigaction(SIGINT, &sa, NULL) != 0) {
        return -1;
    }
    return 0;
}

int main(int argc, char **argv) {
    (void)argc;
    (void)argv;

    char run_dir[4096];
    if (manager_resolve_run_dir(run_dir, sizeof(run_dir)) != 0) {
        fprintf(stderr, "android_usb_serial manager: cannot resolve run directory: %s\n", strerror(errno));
        return 1;
    }
    if (manager_ensure_run_dir(run_dir) != 0) {
        fprintf(stderr, "android_usb_serial manager: cannot create run directory %s: %s\n", run_dir,
                strerror(errno));
        return 1;
    }

    int lock_fd = -1;
    int lock_rc = manager_acquire_singleton_lock(run_dir, &lock_fd);
    if (lock_rc == 1) {
        fprintf(stderr, "android_usb_serial manager: already running (manager.lock held)\n");
        return 2;
    }
    if (lock_rc != 0) {
        fprintf(stderr, "android_usb_serial manager: cannot acquire manager.lock: %s\n", strerror(errno));
        return 1;
    }

    if (manager_remove_stale_socket(run_dir) != 0) {
        fprintf(stderr, "android_usb_serial manager: stale socket recovery failed: %s\n", strerror(errno));
        close(lock_fd);
        return 1;
    }

    if (manager_write_pid_file(run_dir) != 0) {
        fprintf(stderr, "android_usb_serial manager: cannot write manager.pid: %s\n", strerror(errno));
        close(lock_fd);
        return 1;
    }

    int listen_fd = manager_listen_socket(run_dir);
    if (listen_fd < 0) {
        fprintf(stderr, "android_usb_serial manager: cannot listen on manager.sock: %s\n", strerror(errno));
        manager_cleanup_runtime_files(run_dir);
        close(lock_fd);
        return 1;
    }

    if (install_handlers() != 0) {
        fprintf(stderr, "android_usb_serial manager: signal handlers failed\n");
        close(listen_fd);
        manager_cleanup_runtime_files(run_dir);
        close(lock_fd);
        return 1;
    }

    fprintf(stderr, "android_usb_serial manager: ready (pid %d, run_dir %s)\n", (int)getpid(), run_dir);

    while (!g_stop) {
        struct pollfd pfd;
        pfd.fd = listen_fd;
        pfd.events = POLLIN;
        int pr = poll(&pfd, 1, 500);
        if (pr < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "android_usb_serial manager: poll error: %s\n", strerror(errno));
            break;
        }
        if (pr == 0) {
            continue;
        }
        if (pfd.revents & POLLIN) {
            int client = manager_accept_client(listen_fd);
            if (client >= 0) {
                /* A6-A: prove socket is operational; IPC v1 handled in A6-B. */
                close(client);
            }
        }
    }

    fprintf(stderr, "android_usb_serial manager: shutting down\n");
    close(listen_fd);
    manager_cleanup_runtime_files(run_dir);
    close(lock_fd);
    return 0;
}