#include "stage1_refresh.h"

#include "cdc_acm_classifier.h"
#include "device_state.h"
#include "provision.h"
#include "usb_enumeration.h"

#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

static char g_exec_path[4096];
static char g_state_dir[4096];
static pid_t g_child_pid = -1;
static int g_read_fd = -1;
static time_t g_child_started;
static time_t g_last_refresh_start;
static char g_accum[USB_ENUM_MAX_JSON + 4];
static size_t g_accum_len;
static int g_refresh_interval_sec = STAGE1_REFRESH_INTERVAL_SEC_DEFAULT;
static time_t g_last_drain_done;

#define STAGE1_BATCH_MAX 96

static char g_pending_batch[STAGE1_BATCH_MAX];
static time_t g_pending_batch_at;

#define STAGE1_DRAIN_MIN_INTERVAL_SEC 2


static void read_refresh_interval_env(void) {
    const char *e = getenv("ANDROID_USB_SERIAL_STAGE1_REFRESH_INTERVAL_SEC");
    if (e == NULL || e[0] == '\0') {
        return;
    }
    int v = atoi(e);
    if (v < 3) {
        v = 3;
    }
    if (v > 120) {
        v = 120;
    }
    g_refresh_interval_sec = v;
}

static void resolve_default_executable(void) {
    const char *override = getenv("ANDROID_USB_SERIAL_SERIALUSB_LIST");
    if (override != NULL && override[0] != '\0') {
        strncpy(g_exec_path, override, sizeof(g_exec_path) - 1);
        return;
    }
    const char *home = getenv("HOME");
    if (home != NULL) {
        snprintf(g_exec_path, sizeof(g_exec_path), "%s/.local/bin/serialusb-list", home);
        return;
    }
    strncpy(g_exec_path, "serialusb-list", sizeof(g_exec_path) - 1);
}

void stage1_refresh_init(const char *state_dir) {
    if (state_dir != NULL) {
        strncpy(g_state_dir, state_dir, sizeof(g_state_dir) - 1);
    }
    resolve_default_executable();
    read_refresh_interval_env();
    g_child_pid = -1;
    g_read_fd = -1;
    g_accum_len = 0;
    g_last_refresh_start = 0;
    g_pending_batch[0] = '\0';
    g_pending_batch_at = 0;
}

void stage1_refresh_set_executable(const char *path) {
    if (path != NULL) {
        strncpy(g_exec_path, path, sizeof(g_exec_path) - 1);
    }
}

static int ingest_stdout(const char *data, size_t len) {
    usb_enumeration_t enumeration;
    int pr = usb_enumeration_parse(data, len, &enumeration);
    if (pr != 0) {
        device_state_note_refresh_error(pr == -2 ? "unsupported schema_version" : "malformed enumeration json");
        return -1;
    }
    enumeration_classification_t classified;
    if (cdc_acm_classify(&enumeration, &classified) != 0) {
        device_state_note_refresh_error("classification failed");
        return -1;
    }
    return device_state_apply_classification(&classified);
}

int stage1_refresh_ingest_json_for_test(const char *json, size_t len) {
    return ingest_stdout(json, len);
}

static void finish_child(int status) {
    if (g_read_fd >= 0) {
        close(g_read_fd);
        g_read_fd = -1;
    }
    g_child_pid = -1;
    if (WIFEXITED(status) && WEXITSTATUS(status) == 0) {
        if (g_accum_len > 0) {
            ingest_stdout(g_accum, g_accum_len);
        } else {
            ingest_stdout("{\"schema_version\":1,\"devices\":[]}", 35);
        }
    } else if (WIFEXITED(status)) {
        char msg[64];
        snprintf(msg, sizeof(msg), "serialusb-list exit %d", WEXITSTATUS(status));
        device_state_note_refresh_error(msg);
    } else {
        device_state_note_refresh_error("serialusb-list aborted");
    }
    g_accum_len = 0;
}

static int start_refresh_process(const char *batch) {
    if (g_child_pid > 0) {
        return 0;
    }
    int pipefd[2];
    if (pipe(pipefd) != 0) {
        return -1;
    }
    pid_t pid = fork();
    if (pid < 0) {
        close(pipefd[0]);
        close(pipefd[1]);
        return -1;
    }
    if (pid == 0) {
        setpgid(0, 0);
        close(pipefd[0]);
        dup2(pipefd[1], STDOUT_FILENO);
        dup2(STDERR_FILENO, STDERR_FILENO);
        close(pipefd[1]);
        
        
        if (batch != NULL && batch[0] != '\0') {
            execl(g_exec_path, g_exec_path,
                  "--provision-batch", batch, (char *)NULL);
        } else {
            execl(g_exec_path, g_exec_path, (char *)NULL);
        }
        
        _exit(127);
    }
    close(pipefd[1]);
    int flags = fcntl(pipefd[0], F_GETFL, 0);
    fcntl(pipefd[0], F_SETFL, flags | O_NONBLOCK);
    g_child_pid = pid;
    g_read_fd = pipefd[0];
    g_child_started = time(NULL);
    g_last_refresh_start = g_child_started;
    g_accum_len = 0;
    return 0;
}

static void poll_child(void) {
    if (g_child_pid <= 0) {
        return;
    }
    if (g_read_fd >= 0) {
        for (;;) {
            if (g_accum_len >= USB_ENUM_MAX_JSON) {
                kill(g_child_pid, SIGKILL);
                waitpid(g_child_pid, NULL, 0);
                device_state_note_refresh_error("oversized metadata response");
                g_child_pid = -1;
                close(g_read_fd);
                g_read_fd = -1;
                g_accum_len = 0;
                return;
            }
            ssize_t nr = read(g_read_fd, g_accum + g_accum_len, USB_ENUM_MAX_JSON - g_accum_len);
            if (nr > 0) {
                g_accum_len += (size_t)nr;
                continue;
            }
            if (nr < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
                break;
            }
            break;
        }
    }
    if (time(NULL) - g_child_started >= STAGE1_EXEC_TIMEOUT_SEC) {
        kill(g_child_pid, SIGKILL);
    }
    int status = 0;
    pid_t w = waitpid(g_child_pid, &status, WNOHANG);
    if (w == g_child_pid) {
        finish_child(status);
    } else if (w < 0) {
        finish_child(0);
    }
}

void stage1_refresh_kick(void) {
    if (g_child_pid > 0) {
        return;
    }
    g_last_refresh_start = 0;
    if (getenv("ANDROID_USB_SERIAL_DISABLE_REFRESH") != NULL) {
        return;
    }
    if (access(g_exec_path, X_OK) == 0) {
        start_refresh_process(NULL);
    }
}

void stage1_refresh_kick_with_batch(const char *batch) {
    if (batch == NULL || batch[0] == '\0') {
        stage1_refresh_kick();
        return;
    }

    if (getenv("ANDROID_USB_SERIAL_DISABLE_REFRESH") != NULL) {
        return;
    }

    size_t len = strnlen(batch, sizeof(g_pending_batch));
    if (len >= sizeof(g_pending_batch)) {
        device_state_note_refresh_error("provision batch too long");
        return;
    }

    if (g_child_pid > 0) {
        memcpy(g_pending_batch, batch, len + 1);
        g_pending_batch_at = time(NULL);
        return;
    }

    if (access(g_exec_path, X_OK) != 0) {
        device_state_note_refresh_error("serialusb-list not executable");
        return;
    }

    if (start_refresh_process(batch) != 0) {
        device_state_note_refresh_error("demand refresh launch failed");
    }
}


void stage1_refresh_tick(void) {
    if (getenv("ANDROID_USB_SERIAL_DISABLE_REFRESH") != NULL) {
        return;
    }
    poll_child();
    time_t now = time(NULL);
    if (g_child_pid > 0) {
        return;
    }
    
    if (g_pending_batch[0] != '\0') {
        if (g_pending_batch_at > 0 &&
            now - g_pending_batch_at < PROVISION_BATCH_ARM_TIMEOUT_SEC) {

            if (access(g_exec_path, X_OK) == 0) {
                if (start_refresh_process(g_pending_batch) != 0) {
                    device_state_note_refresh_error("demand refresh launch failed");
                }
            } else {
                device_state_note_refresh_error("serialusb-list not executable");
            }
        }

        g_pending_batch[0] = '\0';
        g_pending_batch_at = 0;
        return;
    }
    
    
    if (g_last_refresh_start == 0 || (now - g_last_refresh_start) >= g_refresh_interval_sec) {
        if (access(g_exec_path, X_OK) != 0) {
            if (g_last_refresh_start == 0) {
                device_state_note_refresh_error("serialusb-list not executable");
            }
            g_last_refresh_start = now;
            return;
        }
        start_refresh_process(NULL);
    }
}

int stage1_refresh_in_progress(void) {
    return g_child_pid > 0;
}

void stage1_refresh_drain_before_snapshot(void) {
    if (getenv("ANDROID_USB_SERIAL_DISABLE_REFRESH") != NULL) {
        return;
    }
    time_t now = time(NULL);
    int quick_only =
        g_last_drain_done > 0 && (now - g_last_drain_done) < STAGE1_DRAIN_MIN_INTERVAL_SEC;
    stage1_refresh_kick();
    int max_iter = quick_only ? 40 : STAGE1_EXEC_TIMEOUT_SEC * 200;
    for (int i = 0; i < max_iter; i++) {
        poll_child();
        if (g_child_pid <= 0) {
            if (!quick_only) {
                g_last_drain_done = time(NULL);
            }
            return;
        }
        usleep(5000);
    }
    if (!quick_only) {
        g_last_drain_done = time(NULL);
    }
}

static void kill_refresh_group(void) {
    if (g_child_pid <= 0) {
        return;
    }
    kill(-g_child_pid, SIGKILL);
    for (int i = 0; i < 30; i++) {
        if (waitpid(g_child_pid, NULL, WNOHANG) == g_child_pid) {
            g_child_pid = -1;
            return;
        }
        usleep(100000);
        kill(-g_child_pid, SIGKILL);
    }
    waitpid(g_child_pid, NULL, 0);
    g_child_pid = -1;
}

void stage1_refresh_shutdown(void) {
    g_pending_batch[0] = '\0';
    g_pending_batch_at = 0;
    kill_refresh_group();
    if (g_read_fd >= 0) {
        close(g_read_fd);
        g_read_fd = -1;
    }
    g_accum_len = 0;
}
