#include "provision.h"

#include "bridge_registry.h"
#include "device_state.h"

#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

static char g_state_dir[4096];
static char g_termux_usb[4096];
static char g_ptyserial[4096];
static char g_bridge_lib_dir[4096];
static char g_launcher_override[4096];
static int g_shutdown;
static int g_batch_armed;
static time_t g_batch_armed_at;
static char g_current_batch[96];
/** Non-empty: process_batch provisions at most this path (I5-G1). */
static char g_target_usb_path[256];
static int g_auth_timeout_sec = PROVISION_AUTH_TIMEOUT_SEC;
static int g_bridge_timeout_sec = PROVISION_BRIDGE_STARTING_TIMEOUT_SEC;

static void read_timeout_env(void) {
    const char *a = getenv("ANDROID_USB_SERIAL_PROVISION_AUTH_TIMEOUT_SEC");
    if (a != NULL && a[0] != '\0') {
        int v = atoi(a);
        if (v > 0) {
            g_auth_timeout_sec = v;
        }
    }
    const char *b = getenv("ANDROID_USB_SERIAL_PROVISION_BRIDGE_TIMEOUT_SEC");
    if (b != NULL && b[0] != '\0') {
        int v = atoi(b);
        if (v > 0) {
            g_bridge_timeout_sec = v;
        }
    }
}

void provision_init(const char *state_dir) {
    if (state_dir != NULL) {
        strncpy(g_state_dir, state_dir, sizeof(g_state_dir) - 1);
    }
    g_shutdown = 0;
    g_batch_armed = 0;
    g_batch_armed_at = 0;
    g_current_batch[0] = '\0';
    g_target_usb_path[0] = '\0';
    g_launcher_override[0] = '\0';
    read_timeout_env();
    provision_configure_paths();
    const char *launcher_env = getenv("ANDROID_USB_SERIAL_PROVISION_LAUNCHER");
    if (launcher_env != NULL && launcher_env[0] != '\0') {
        provision_set_launcher_override(launcher_env);
    }
}

void provision_set_launcher_override(const char *path) {
    if (path == NULL) {
        g_launcher_override[0] = '\0';
        return;
    }
    strncpy(g_launcher_override, path, sizeof(g_launcher_override) - 1);
}

static void resolve_path_env(char *dest, size_t dest_len, const char *env_key, const char *fallback) {
    const char *v = getenv(env_key);
    if (v != NULL && v[0] != '\0') {
        strncpy(dest, v, dest_len - 1);
        return;
    }
    if (fallback != NULL) {
        strncpy(dest, fallback, dest_len - 1);
    } else {
        dest[0] = '\0';
    }
}

void provision_configure_paths(void) {
    const char *prefix = getenv("PREFIX");
    char termux_default[4096];
    char pty_default[4096];
    char lib_default[4096];
    termux_default[0] = '\0';
    pty_default[0] = '\0';
    lib_default[0] = '\0';
    if (prefix != NULL) {
        snprintf(termux_default, sizeof(termux_default), "%s/bin/termux-usb", prefix);
    }
    const char *home = getenv("HOME");
    if (home != NULL) {
        snprintf(pty_default, sizeof(pty_default), "%s/.local/bin/ptyserial-launch.sh", home);
        if (access(pty_default, X_OK) != 0) {
            snprintf(pty_default, sizeof(pty_default), "%s/.local/bin/ptyserial", home);
        }
        snprintf(lib_default, sizeof(lib_default), "%s/.local/lib/android_usb_serial", home);
    }
    resolve_path_env(g_termux_usb, sizeof(g_termux_usb), "ANDROID_USB_SERIAL_TERMUX_USB", termux_default);
    resolve_path_env(g_ptyserial, sizeof(g_ptyserial), "ANDROID_USB_SERIAL_PTYSERIAL", pty_default);
    resolve_path_env(g_bridge_lib_dir, sizeof(g_bridge_lib_dir), "ANDROID_USB_SERIAL_BRIDGE_LIB_DIR",
                     lib_default);
}

static int valid_usb_path(const char *p) {
    static const char prefix[] = "/dev/bus/usb/";
    if (p == NULL || strncmp(p, prefix, sizeof(prefix) - 1) != 0) {
        return 0;
    }
    for (const char *s = p + sizeof(prefix) - 1; *s; s++) {
        char c = *s;
        if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '/') {
            continue;
        }
        return 0;
    }
    return 1;
}

static int launcher_process_alive(pid_t pid) {
    if (pid <= 0) {
        return 0;
    }
    return kill(pid, 0) == 0;
}

static void kill_launcher_pgid(pid_t pid) {
    if (pid <= 0) {
        return;
    }
    kill(-pid, SIGTERM);
    usleep(100000);
    kill(-pid, SIGKILL);
}

void provision_kill_launcher_for_path(const char *usb_path) {
    device_row_t row;
    if (device_state_find_path(usb_path, &row) != 0 || row.launcher_pid <= 0) {
        return;
    }
    kill_launcher_pgid(row.launcher_pid);
    device_state_set_provision_state(usb_path, row.state, row.last_error, row.provision_batch, 0);
}

void provision_disconnect_usb_path(const char *usb_path) {
    device_row_t row;
    if (device_state_find_path(usb_path, &row) != 0) {
        return;
    }
    if (row.registration_id[0] != '\0') {
        bridge_registry_shutdown_registration(row.registration_id, "user_disconnect");
    }
    provision_kill_launcher_for_path(usb_path);
    device_state_clear_registration(usb_path, DS_CANDIDATE, "user_disconnect");
    device_state_set_provision_state(usb_path, DS_CANDIDATE, "", "", 0);
}

static int launcher_configured(void) {
    if (g_launcher_override[0] != '\0') {
        return access(g_launcher_override, X_OK) == 0;
    }
    return g_termux_usb[0] != '\0' && g_ptyserial[0] != '\0' && access(g_termux_usb, X_OK) == 0 &&
           access(g_ptyserial, X_OK) == 0;
}

static pid_t spawn_launcher(const char *usb_path) {
    pid_t pid = fork();
    if (pid < 0) {
        return -1;
    }
    if (pid == 0) {
        setpgid(0, 0);
        if (g_state_dir[0] != '\0') {
            char logpath[4096];
            snprintf(logpath, sizeof(logpath), "%s/provision_launcher_last.log", g_state_dir);
            int logfd = open(logpath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
            if (logfd >= 0) {
                dup2(logfd, STDOUT_FILENO);
                dup2(logfd, STDERR_FILENO);
                close(logfd);
            }
        }
        if (g_bridge_lib_dir[0] != '\0') {
            const char *old = getenv("LD_LIBRARY_PATH");
            char buf[8192];
            if (old != NULL && old[0] != '\0') {
                snprintf(buf, sizeof(buf), "%s:%s", g_bridge_lib_dir, old);
            } else {
                snprintf(buf, sizeof(buf), "%s", g_bridge_lib_dir);
            }
            setenv("LD_LIBRARY_PATH", buf, 1);
        }
        if (g_launcher_override[0] != '\0') {
            char *argv[] = { g_launcher_override, (char *)usb_path, NULL };
            execv(g_launcher_override, argv);
        } else {
            /* -r: --ez request true so Termux:API may show USB permission UI on open (A1 chain). */
            char *argv[] = { g_termux_usb, "-r", "-e", g_ptyserial, (char *)usb_path, NULL };
            execv(g_termux_usb, argv);
        }
        _exit(127);
    }
    return pid;
}

static int should_skip_provision(const device_row_t *row, const char *batch) {
    if (row->state == DS_AUTHORIZATION_PENDING || row->state == DS_BRIDGE_STARTING) {
        return 1;
    }
    if (row->launcher_pid > 0) {
        if (launcher_process_alive(row->launcher_pid)) {
            return 1;
        }
        device_state_set_provision_state(row->usb_path, row->state, row->last_error, row->provision_batch, 0);
    }
    if (batch != NULL && batch[0] != '\0' && row->provision_batch[0] != '\0' &&
        strcmp(row->provision_batch, batch) == 0) {
        if (row->state == DS_AUTHORIZATION_DENIED) {
            return 1;
        }
        if (row->state == DS_FAILED) {
            return 1;
        }
    }
    return 0;
}

static int eligible_candidate(const device_row_t *row) {
    if (row->state == DS_PTY_ACTIVE) {
        if (row->registration_id[0] != '\0' &&
            bridge_registry_is_port_exportable(row->registration_id)) {
            return 0;
        }
        return 1;
    }
    if (row->state == DS_STALE) {
        return 1;
    }
    if (row->state == DS_CANDIDATE) {
        return 1;
    }
    if (row->state == DS_FAILED || row->state == DS_AUTHORIZATION_DENIED) {
        return 1;
    }
    return 0;
}

int provision_precheck_target(const char *usb_path, const char **error_code) {
    if (error_code != NULL) {
        *error_code = NULL;
    }
    if (!valid_usb_path(usb_path)) {
        if (error_code != NULL) {
            *error_code = "invalid_usb_path";
        }
        return -1;
    }
    device_row_t row;
    if (device_state_find_path(usb_path, &row) != 0) {
        if (error_code != NULL) {
            *error_code = "device_not_found";
        }
        return -1;
    }
    if (!eligible_candidate(&row)) {
        if (error_code != NULL) {
            *error_code = "device_not_eligible";
        }
        return -1;
    }
    return 0;
}

static void start_one_candidate(const char *usb_path, const char *batch) {
    device_row_t row;
    memset(&row, 0, sizeof(row));
    if (!valid_usb_path(usb_path)) {
        device_state_set_provision_state(usb_path, DS_FAILED, "invalid_usb_path", batch, 0);
        return;
    }
    if (!launcher_configured()) {
        device_state_set_provision_state(usb_path, DS_FAILED, "launcher_not_configured", batch, 0);
        return;
    }
    if (device_state_find_path(usb_path, &row) == 0 && row.state == DS_PTY_ACTIVE) {
        if (row.registration_id[0] != '\0' &&
            bridge_registry_is_port_exportable(row.registration_id)) {
            return;
        }
        device_state_clear_registration(usb_path, DS_CANDIDATE, "stale_pty_reprovision");
        device_state_find_path(usb_path, &row);
    }
    if (device_state_find_path(usb_path, &row) != 0) {
        strncpy(row.vid, "0x0000", sizeof(row.vid));
        strncpy(row.pid, "0x0000", sizeof(row.pid));
    }
    setenv("ANDROID_USB_SERIAL_USB_PATH", usb_path, 1);
    setenv("ANDROID_USB_SERIAL_USB_VID", row.vid, 1);
    setenv("ANDROID_USB_SERIAL_USB_PID", row.pid, 1);
    device_state_set_provision_state(usb_path, DS_AUTHORIZATION_PENDING, "", batch, 0);
    pid_t pid = spawn_launcher(usb_path);
    if (pid < 0) {
        device_state_set_provision_state(usb_path, DS_FAILED, "fork_failed", batch, 0);
        return;
    }
    device_state_set_provision_state(usb_path, DS_BRIDGE_STARTING, "", batch, pid);
}

static void try_provision_row(const device_row_t *row, int *started, int *had_eligible) {
    if (!eligible_candidate(row)) {
        return;
    }
    *had_eligible = 1;
    if (should_skip_provision(row, g_current_batch)) {
        return;
    }
    start_one_candidate(row->usb_path, g_current_batch);
    *started = 1;
}

static void process_batch(void) {
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    int started = 0;
    int had_eligible = 0;
    if (g_target_usb_path[0] != '\0') {
        for (int i = 0; i < snap.count; i++) {
            if (strcmp(snap.rows[i].usb_path, g_target_usb_path) == 0) {
                try_provision_row(&snap.rows[i], &started, &had_eligible);
                break;
            }
        }
        g_target_usb_path[0] = '\0';
    } else {
        for (int i = 0; i < snap.count; i++) {
            try_provision_row(&snap.rows[i], &started, &had_eligible);
        }
    }
    /* Stay armed across stage1 refresh / unplug→replug until we launch or dedupe skips all eligible rows. */
    if (started || had_eligible) {
        g_batch_armed = 0;
        g_batch_armed_at = 0;
    }
}

static void handle_launcher_exit(pid_t pid, int status) {
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    for (int i = 0; i < snap.count; i++) {
        if (snap.rows[i].launcher_pid != pid) {
            continue;
        }
        const char *usb_path = snap.rows[i].usb_path;
        device_row_t row;
        if (device_state_find_path(usb_path, &row) == 0) {
            if (row.state == DS_PTY_ACTIVE ||
                (row.state == DS_BRIDGE_STARTING && row.registration_id[0] != '\0')) {
                device_state_set_provision_state(usb_path, row.state, row.last_error,
                                                 row.provision_batch, 0);
                return;
            }
        }
        if (WIFEXITED(status) && WEXITSTATUS(status) == 0) {
            device_state_set_provision_state(usb_path, DS_FAILED, "launcher_exited_no_bridge_registration",
                                             snap.rows[i].provision_batch, 0);
        } else if (WIFEXITED(status)) {
            char err[64];
            snprintf(err, sizeof(err), "launcher_exit_%d", WEXITSTATUS(status));
            device_state_set_provision_state(usb_path, DS_FAILED, err, snap.rows[i].provision_batch, 0);
        } else {
            device_state_set_provision_state(usb_path, DS_FAILED, "launcher_signaled", snap.rows[i].provision_batch,
                                             0);
        }
        device_state_save(g_state_dir[0] ? g_state_dir : NULL);
        return;
    }
}

static void reap_launchers(void) {
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    for (int i = 0; i < snap.count; i++) {
        pid_t pid = snap.rows[i].launcher_pid;
        if (pid <= 0) {
            continue;
        }
        int status = 0;
        pid_t w = waitpid(pid, &status, WNOHANG);
        if (w == pid) {
            handle_launcher_exit(pid, status);
        }
    }
}

static void check_timeouts(void) {
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    time_t now = time(NULL);
    for (int i = 0; i < snap.count; i++) {
        const device_row_t *row = &snap.rows[i];
        if (row->provision_started_at == 0) {
            continue;
        }
        time_t elapsed = now - row->provision_started_at;
        if (row->state == DS_AUTHORIZATION_PENDING && elapsed >= g_auth_timeout_sec) {
            if (row->launcher_pid > 0) {
                kill_launcher_pgid(row->launcher_pid);
            }
            device_state_set_provision_state(row->usb_path, DS_AUTHORIZATION_DENIED, "authorization_timeout",
                                             row->provision_batch, 0);
        } else if (row->state == DS_BRIDGE_STARTING && elapsed >= g_bridge_timeout_sec) {
            kill_launcher_pgid(row->launcher_pid);
            device_state_set_provision_state(row->usb_path, DS_FAILED, "bridge_starting_timeout",
                                             row->provision_batch, 0);
        }
    }
}

void provision_request_batch_target(const char *provision_batch, const char *target_usb_path) {
    if (g_shutdown) {
        return;
    }
    g_target_usb_path[0] = '\0';
    if (target_usb_path != NULL && target_usb_path[0] != '\0') {
        strncpy(g_target_usb_path, target_usb_path, sizeof(g_target_usb_path) - 1);
    }
    if (provision_batch != NULL && provision_batch[0] != '\0') {
        strncpy(g_current_batch, provision_batch, sizeof(g_current_batch) - 1);
    } else {
        snprintf(g_current_batch, sizeof(g_current_batch), "batch-%ld", (long)time(NULL));
    }
    g_batch_armed = 1;
    g_batch_armed_at = time(NULL);
}

void provision_request_batch(const char *provision_batch) {
    provision_request_batch_target(provision_batch, NULL);
}

void provision_tick(void) {
    reap_launchers();
    check_timeouts();
    if (g_shutdown || !g_batch_armed) {
        return;
    }
    if (g_batch_armed_at != 0 && (time(NULL) - g_batch_armed_at) >= PROVISION_BATCH_ARM_TIMEOUT_SEC) {
        g_batch_armed = 0;
        g_batch_armed_at = 0;
        return;
    }
    process_batch();
}

void provision_shutdown(void) {
    g_shutdown = 1;
    g_batch_armed = 0;
    g_batch_armed_at = 0;
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    for (int i = 0; i < snap.count; i++) {
        if (snap.rows[i].launcher_pid > 0) {
            kill_launcher_pgid(snap.rows[i].launcher_pid);
            device_state_set_provision_state(snap.rows[i].usb_path, snap.rows[i].state, "manager_shutdown",
                                             snap.rows[i].provision_batch, 0);
        }
    }
    for (int i = 0; i < 40; i++) {
        reap_launchers();
        int pending = 0;
        device_state_get_snapshot(&snap);
        for (int j = 0; j < snap.count; j++) {
            if (snap.rows[j].launcher_pid > 0) {
                pending = 1;
            }
        }
        if (!pending) {
            break;
        }
        usleep(50000);
    }
    device_state_reconcile_no_live_bridge("manager_shutdown");
}

int provision_active_launchers(void) {
    int n = 0;
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    for (int i = 0; i < snap.count; i++) {
        if (snap.rows[i].launcher_pid > 0) {
            n++;
        }
    }
    return n;
}