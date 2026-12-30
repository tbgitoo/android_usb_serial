#include "manager_runtime.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/file.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <unistd.h>

static char g_run_dir[4096];
static int g_failures = 0;

static void fail(const char *name, const char *detail) {
    fprintf(stderr, "FAIL %s: %s\n", name, detail);
    g_failures++;
}

static void pass(const char *name) {
    fprintf(stderr, "PASS %s\n", name);
}

static int prepare_run_dir(void) {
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
    return manager_ensure_run_dir(g_run_dir);
}

static int path_join(char *buf, size_t n, const char *name) {
    return snprintf(buf, n, "%s/%s", g_run_dir, name) < (int)n ? 0 : -1;
}

static pid_t spawn_manager(void) {
    pid_t pid = fork();
    if (pid == 0) {
        char exe[4096];
        ssize_t n = readlink("/proc/self/exe", exe, sizeof(exe) - 1);
        if (n > 0) {
            exe[n] = '\0';
            char *slash = strrchr(exe, '/');
            if (slash != NULL) {
                strcpy(slash + 1, "android_usb_serial_manager");
                execl(exe, "android_usb_serial_manager", (char *)NULL);
            }
        }
        /* macOS / fallback: sibling in same dir as test binary via argv0 hack */
        execlp("android_usb_serial_manager", "android_usb_serial_manager", (char *)NULL);
        _exit(127);
    }
    return pid;
}

/* macOS: tests pass manager binary path via MANAGER_BIN env */
static pid_t spawn_manager_bin(void) {
    const char *bin = getenv("MANAGER_BIN");
    pid_t pid = fork();
    if (pid == 0) {
        if (bin != NULL) {
            execl(bin, "android_usb_serial_manager", (char *)NULL);
        } else {
            spawn_manager(); /* never returns */
        }
        _exit(127);
    }
    return pid;
}

static int wait_manager_ready(pid_t pid, int timeout_ms) {
    char pid_path[512];
    path_join(pid_path, sizeof(pid_path), MANAGER_PID_NAME);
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

static int connect_sock(void) {
    char sock_path[512];
    path_join(sock_path, sizeof(sock_path), MANAGER_SOCK_NAME);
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

static void stop_manager_graceful(pid_t pid) {
    kill(pid, SIGTERM);
    int status = 0;
    waitpid(pid, &status, 0);
}

static void test_A_first_start(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("A_first_start", "manager did not become ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    pass("A_first_start");
    stop_manager_graceful(pid);
}

static void test_B_second_instance(void) {
    pid_t p1 = spawn_manager_bin();
    if (wait_manager_ready(p1, 3000) != 0) {
        fail("B_second_instance", "first manager failed");
        kill(p1, SIGKILL);
        waitpid(p1, NULL, 0);
        return;
    }
    pid_t p2 = spawn_manager_bin();
    int status = 0;
    waitpid(p2, &status, 0);
    if (!WIFEXITED(status) || WEXITSTATUS(status) != 2) {
        fail("B_second_instance", "expected exit 2");
    } else {
        pass("B_second_instance");
    }
    stop_manager_graceful(p1);
}

static void test_C_pid_file(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("C_pid_file", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    char pid_path[512];
    path_join(pid_path, sizeof(pid_path), MANAGER_PID_NAME);
    FILE *f = fopen(pid_path, "r");
    int stored = -1;
    if (f == NULL || fscanf(f, "%d", &stored) != 1) {
        fail("C_pid_file", "read pid");
    } else if (stored != (int)pid) {
        fail("C_pid_file", "pid mismatch");
    } else {
        pass("C_pid_file");
    }
    if (f) {
        fclose(f);
    }
    stop_manager_graceful(pid);
}

static void test_D_socket_exists(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("D_socket_exists", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    char sock_path[512];
    path_join(sock_path, sizeof(sock_path), MANAGER_SOCK_NAME);
    struct stat st;
    if (stat(sock_path, &st) != 0 || !S_ISSOCK(st.st_mode)) {
        fail("D_socket_exists", "no socket");
    } else {
        pass("D_socket_exists");
    }
    stop_manager_graceful(pid);
}

static void test_E_socket_accept(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("E_socket_accept", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    int c = connect_sock();
    if (c < 0) {
        fail("E_socket_accept", strerror(errno));
    } else {
        close(c);
        pass("E_socket_accept");
    }
    stop_manager_graceful(pid);
}

static void test_F_sigterm(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("F_sigterm", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    kill(pid, SIGTERM);
    int status = 0;
    waitpid(pid, &status, 0);
    if (!WIFEXITED(status) || WEXITSTATUS(status) != 0) {
        fail("F_sigterm", "bad exit");
    } else {
        pass("F_sigterm");
    }
}

static void test_G_sigint(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("G_sigint", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    kill(pid, SIGINT);
    int status = 0;
    waitpid(pid, &status, 0);
    if (!WIFEXITED(status)) {
        fail("G_sigint", "bad exit");
    } else {
        pass("G_sigint");
    }
}

static void test_H_cleanup_artifacts(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("H_cleanup", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    stop_manager_graceful(pid);
    char sock_path[512], pid_path[512];
    path_join(sock_path, sizeof(sock_path), MANAGER_SOCK_NAME);
    path_join(pid_path, sizeof(pid_path), MANAGER_PID_NAME);
    if (access(sock_path, F_OK) == 0 || access(pid_path, F_OK) == 0) {
        fail("H_cleanup", "artifacts remain");
    } else {
        pass("H_cleanup");
    }
}

static void test_I_sigkill_recovery(void) {
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("I_sigkill_recovery", "not ready");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    kill(pid, SIGKILL);
    waitpid(pid, NULL, 0);
    usleep(200000);
    pid_t pid2 = spawn_manager_bin();
    if (wait_manager_ready(pid2, 3000) != 0) {
        fail("I_sigkill_recovery", "restart failed");
        kill(pid2, SIGKILL);
        waitpid(pid2, NULL, 0);
        return;
    }
    pass("I_sigkill_recovery");
    stop_manager_graceful(pid2);
}

static void test_J_stale_pid(void) {
    char pid_path[512];
    path_join(pid_path, sizeof(pid_path), MANAGER_PID_NAME);
    FILE *f = fopen(pid_path, "w");
    if (f) {
        fprintf(f, "999999\n");
        fclose(f);
    }
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("J_stale_pid", "start blocked by stale pid");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    pass("J_stale_pid");
    stop_manager_graceful(pid);
}

static void test_K_concurrent_start(void) {
    int n = 8;
    pid_t children[8];
    for (int i = 0; i < n; i++) {
        children[i] = spawn_manager_bin();
        if (children[i] < 0) {
            fail("K_concurrent_start", "fork");
            return;
        }
    }
    int losers = 0;
    int running = 0;
    for (int round = 0; round < 100; round++) {
        running = 0;
        for (int i = 0; i < n; i++) {
            if (children[i] <= 0) {
                continue;
            }
            int status = 0;
            pid_t w = waitpid(children[i], &status, WNOHANG);
            if (w == 0) {
                running++;
            } else if (w > 0) {
                children[i] = 0;
                if (WIFEXITED(status) && WEXITSTATUS(status) == 2) {
                    losers++;
                }
            }
        }
        if (running == 1 && losers == n - 1) {
            break;
        }
        usleep(50000);
    }
    char pid_path[512];
    path_join(pid_path, sizeof(pid_path), MANAGER_PID_NAME);
    FILE *pf = fopen(pid_path, "r");
    int mpid = -1;
    if (pf && fscanf(pf, "%d", &mpid) == 1) {
        fclose(pf);
        stop_manager_graceful(mpid);
        for (int i = 0; i < n; i++) {
            if (children[i] > 0) {
                waitpid(children[i], NULL, 0);
            }
        }
        if (running == 1 && losers == n - 1) {
            pass("K_concurrent_start");
            return;
        }
    }
    if (pf) {
        fclose(pf);
    }
    fail("K_concurrent_start", "expected one winner and n-1 rejections");
    for (int i = 0; i < n; i++) {
        if (children[i] > 0) {
            kill(children[i], SIGKILL);
            waitpid(children[i], NULL, 0);
        }
    }
}

static void test_L_unrelated_file(void) {
    char keeper[512];
    snprintf(keeper, sizeof(keeper), "%s/keep_me.txt", g_run_dir);
    FILE *f = fopen(keeper, "w");
    fprintf(f, "data\n");
    fclose(f);
    pid_t pid = spawn_manager_bin();
    if (wait_manager_ready(pid, 3000) != 0) {
        fail("L_unrelated_file", "start failed");
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
        return;
    }
    if (access(keeper, F_OK) != 0) {
        fail("L_unrelated_file", "deleted unrelated file");
    } else {
        pass("L_unrelated_file");
    }
    stop_manager_graceful(pid);
    unlink(keeper);
}

static void test_lock_exclusive(void) {
    int lock_fd = -1;
    int rc = manager_acquire_singleton_lock(g_run_dir, &lock_fd);
    if (rc != 0) {
        fail("lock_flock", "acquire failed");
        return;
    }
    pid_t p = spawn_manager_bin();
    int status = 0;
    waitpid(p, &status, 0);
    if (WIFEXITED(status) && WEXITSTATUS(status) == 2) {
        pass("lock_flock");
    } else {
        fail("lock_flock", "expected reject while lock held externally");
    }
    close(lock_fd);
}

int main(int argc, char **argv) {
    (void)argc;
    if (argv[0] != NULL) {
        /* Derive MANAGER_BIN from test binary path */
        char buf[4096];
        strncpy(buf, argv[0], sizeof(buf) - 1);
        char *slash = strrchr(buf, '/');
        if (slash != NULL) {
            strcpy(slash + 1, "android_usb_serial_manager");
            setenv("MANAGER_BIN", buf, 1);
        }
    }
    if (prepare_run_dir() != 0) {
        fprintf(stderr, "setup failed\n");
        return 1;
    }
    test_A_first_start();
    test_B_second_instance();
    test_C_pid_file();
    test_D_socket_exists();
    test_E_socket_accept();
    test_F_sigterm();
    test_G_sigint();
    test_H_cleanup_artifacts();
    test_I_sigkill_recovery();
    test_J_stale_pid();
    test_lock_exclusive();
    test_K_concurrent_start();
    test_L_unrelated_file();

    if (g_failures > 0) {
        fprintf(stderr, "%d test(s) failed\n", g_failures);
        return 1;
    }
    fprintf(stderr, "all A6-A integration tests passed\n");
    return 0;
}