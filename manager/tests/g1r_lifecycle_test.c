#include "bridge_registry.h"
#include "device_state.h"
#include "ipc_json.h"
#include "ipc_v1.h"
#include "stage1_refresh.h"
#include "test_common.h"

#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

static char g_fixture_dir[4096];
static char g_state_dir[4096];
static const char *g_usb_path = "/dev/bus/usb/001/002";
static char g_pty_path[256];
static char g_status_path[512];
static pid_t g_mgr_pid = -1;
static pid_t g_mock_pid = -1;

static int ipc_exchange(int fd, const char *request, char *response, size_t resp_cap) {
    size_t len = strlen(request);
    if (write(fd, request, len) != (ssize_t)len) {
        return -1;
    }
    size_t off = 0;
    while (off + 1 < resp_cap) {
        ssize_t nr = read(fd, response + off, resp_cap - off - 1);
        if (nr <= 0) {
            return -1;
        }
        off += (size_t)nr;
        response[off] = '\0';
        if (memchr(response, '\n', off) != NULL) {
            return (int)off;
        }
    }
    return -1;
}

static int ingest_cpx_candidate(void) {
    char path[4096];
    snprintf(path, sizeof(path), "%s/usb_enumeration_cpx_application_v1.json", g_fixture_dir);
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        return -1;
    }
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    char *json = malloc((size_t)sz + 1);
    fread(json, 1, (size_t)sz, f);
    json[sz] = '\0';
    fclose(f);
    int rc = stage1_refresh_ingest_json_for_test(json, (size_t)sz);
    free(json);
    return rc;
}

static int status_has(const char *needle) {
    FILE *f = fopen(g_status_path, "r");
    if (f == NULL) {
        return 0;
    }
    char line[256];
    int found = 0;
    while (fgets(line, sizeof(line), f) != NULL) {
        if (strstr(line, needle) != NULL) {
            found = 1;
            break;
        }
    }
    fclose(f);
    return found;
}

static void prep_state(void) {
    snprintf(g_state_dir, sizeof(g_state_dir), "%s/state", g_run_dir);
    setenv("ANDROID_USB_SERIAL_STATE_DIR", g_state_dir, 1);
    setenv("ANDROID_USB_SERIAL_DISABLE_REFRESH", "1", 1);
    snprintf(g_pty_path, sizeof(g_pty_path), "%s/fake_pty", g_run_dir);
    FILE *pf = fopen(g_pty_path, "w");
    if (pf != NULL) {
        fclose(pf);
    }
    snprintf(g_status_path, sizeof(g_status_path), "%s/mock_bridge.status", g_run_dir);
    unlink(g_status_path);
    device_state_init();
    device_state_save(g_state_dir);
    bridge_registry_init(g_state_dir);
    ingest_cpx_candidate();
    device_state_set_provision_state(g_usb_path, DS_BRIDGE_STARTING, "", "g1r-batch", 0);
    device_state_save(g_state_dir);
}

static pid_t spawn_mock_bridge(int reconnect) {
    const char *mock = getenv("MOCK_G1R_BRIDGE_BIN");
    pid_t pid = fork();
    if (pid == 0) {
        setenv("MOCK_BRIDGE_USB_PATH", g_usb_path, 1);
        setenv("MOCK_BRIDGE_PTY_PATH", g_pty_path, 1);
        setenv("MOCK_BRIDGE_STATUS_FILE", g_status_path, 1);
        if (reconnect) {
            setenv("MOCK_BRIDGE_RECONNECT", "1", 1);
        } else {
            unsetenv("MOCK_BRIDGE_RECONNECT");
        }
        if (mock != NULL) {
            execl(mock, "mock_g1r_bridge", (char *)NULL);
        }
        execlp("mock_g1r_bridge", "mock_g1r_bridge", (char *)NULL);
        _exit(127);
    }
    return pid;
}

static void stop_manager_sigkill(pid_t pid) {
    if (pid > 0) {
        kill(pid, SIGKILL);
        waitpid(pid, NULL, 0);
    }
}

static int wait_status(const char *token, int timeout_ms) {
    for (int i = 0; i < timeout_ms / 100; i++) {
        if (status_has(token)) {
            return 0;
        }
        usleep(100000);
    }
    return -1;
}

static void test_shutdown_goodbye_e2e(void) {
    prep_state();
    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
    g_mgr_pid = test_spawn_manager();
    if (test_wait_manager_ready(g_mgr_pid, 5000) != 0) {
        test_fail("g1r_shutdown", "manager start");
        return;
    }
    g_mock_pid = spawn_mock_bridge(0);
    if (wait_status("ready", 15000) != 0) {
        test_fail("g1r_shutdown", "mock not ready");
        kill(g_mock_pid, SIGTERM);
        waitpid(g_mock_pid, NULL, 0);
        test_stop_manager_graceful(g_mgr_pid);
        return;
    }
    test_stop_manager_graceful(g_mgr_pid);
    g_mgr_pid = -1;
    int st = 0;
    waitpid(g_mock_pid, &st, 0);
    g_mock_pid = -1;
    if (!status_has("shutdown_received")) {
        test_fail("g1r_shutdown", "no shutdown_received in status");
        return;
    }
    if (!status_has("goodbye_sent")) {
        test_fail("g1r_shutdown", "no goodbye_sent in status");
        return;
    }
    test_pass("g1r_shutdown_goodbye_e2e");
}

static void test_grace_reconnect_inproc(void) {
    prep_state();
    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
    bridge_registry_activate_slot(4, 101);
    char out[2048];
    char line[1024];
    int64_t st = 88888;
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"r1\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             g_usb_path, (int)getpid(), (long long)st, g_pty_path);
    bridge_registry_dispatch_line(4, line, strlen(line), out, sizeof(out));
    char reg[48];
    ipc_json_param_string(out, "registration_id", reg, sizeof(reg));
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"y1\",\"method\":\"BRIDGE_READY\",\"params\":{"
             "\"registration_id\":\"%s\"}}\n",
             reg);
    bridge_registry_dispatch_line(4, line, strlen(line), out, sizeof(out));
    bridge_registry_on_disconnect(4);
    bridge_registry_activate_slot(5, 102);
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"type\":\"hello\",\"role\":\"bridge\",\"params\":{\"bridge_pid\":%d,"
             "\"bridge_starttime\":%lld}}\n",
             (int)getpid(), (long long)st);
    bridge_registry_on_hello(5, getpid(), st);
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"r2\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             g_usb_path, (int)getpid(), (long long)st, g_pty_path);
    if (bridge_registry_dispatch_line(5, line, strlen(line), out, sizeof(out)) < 0 ||
        strstr(out, reg) == NULL) {
        test_fail("g1r_grace_reconnect", out);
        return;
    }
    device_row_t row;
    if (device_state_find_path(g_usb_path, &row) != 0 || row.state == DS_STALE) {
        test_fail("g1r_grace_reconnect", "stale before grace");
        return;
    }
    test_pass("g1r_grace_reconnect");
}

static void test_manager_restart_adoption(void) {
    prep_state();
    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
    g_mgr_pid = test_spawn_manager();
    if (test_wait_manager_ready(g_mgr_pid, 5000) != 0) {
        test_fail("g1r_restart", "manager start");
        return;
    }
    g_mock_pid = spawn_mock_bridge(1);
    if (wait_status("ready", 15000) != 0) {
        test_fail("g1r_restart", "mock ready");
        stop_manager_sigkill(g_mgr_pid);
        waitpid(g_mock_pid, NULL, 0);
        return;
    }
    unlink(g_status_path);
    stop_manager_sigkill(g_mgr_pid);
    g_mgr_pid = -1;
    sleep(1);
    g_mgr_pid = test_spawn_manager();
    if (test_wait_manager_ready(g_mgr_pid, 5000) != 0) {
        test_fail("g1r_restart", "manager restart");
        kill(g_mock_pid, SIGTERM);
        waitpid(g_mock_pid, NULL, 0);
        return;
    }
    if (wait_status("ready", 30000) != 0) {
        test_fail("g1r_restart", "no reconnect after restart");
        test_stop_manager_graceful(g_mgr_pid);
        kill(g_mock_pid, SIGTERM);
        waitpid(g_mock_pid, NULL, 0);
        return;
    }
    int cfd = test_connect_sock();
    char resp[4096];
    const char *lp =
        "{\"ipc_version\":1,\"id\":\"lp\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":false}}\n";
    if (cfd < 0 || ipc_exchange(cfd, lp, resp, sizeof(resp)) < 0 || strstr(resp, g_pty_path) == NULL) {
        test_fail("g1r_restart", "ports after adoption");
    } else {
        test_pass("g1r_restart_adoption");
    }
    if (cfd >= 0) {
        close(cfd);
    }
    test_stop_manager_graceful(g_mgr_pid);
    g_mgr_pid = -1;
    kill(g_mock_pid, SIGTERM);
    waitpid(g_mock_pid, NULL, 0);
    g_mock_pid = -1;
}

static void test_identity_signal(void) {
    if (ipc_linux_proc_starttime(getpid()) < 0) {
        test_pass("g1r_identity_signal_skipped");
        return;
    }
    pid_t child = fork();
    if (child == 0) {
        pause();
        _exit(0);
    }
    int64_t st = ipc_linux_proc_starttime(child);
    if (st < 0) {
        kill(child, SIGKILL);
        waitpid(child, NULL, 0);
        test_fail("g1r_identity", "starttime child");
        return;
    }
    if (ipc_linux_signal_if_identity(child, st + 1, SIGTERM) != -1) {
        kill(child, SIGKILL);
        waitpid(child, NULL, 0);
        test_fail("g1r_identity", "wrong starttime signaled");
        return;
    }
    if (kill(child, 0) != 0) {
        test_fail("g1r_identity", "child gone after reject");
        return;
    }
    if (ipc_linux_signal_if_identity(child, st, SIGTERM) != 0) {
        kill(child, SIGKILL);
        waitpid(child, NULL, 0);
        test_fail("g1r_identity", "correct identity sigterm");
        return;
    }
  int status = 0;
  waitpid(child, &status, 0);
  if (ipc_linux_signal_if_identity(child, st, SIGTERM) != -2) {
        test_fail("g1r_identity", "dead pid should be -2");
        return;
    }
    test_pass("g1r_identity_signal");
}

int main(int argc, char **argv) {
    if (test_prepare_run_dir() != 0) {
        return 1;
    }
    test_set_manager_bin_from_argv(argc > 0 ? argv[0] : NULL);
    char cwd[4096];
    char mock_path[4096];
    if (getcwd(cwd, sizeof(cwd)) != NULL) {
        snprintf(g_fixture_dir, sizeof(g_fixture_dir), "%s/tests/fixtures", cwd);
    }
    if (argc > 0 && argv[0] != NULL) {
        strncpy(mock_path, argv[0], sizeof(mock_path) - 1);
        mock_path[sizeof(mock_path) - 1] = '\0';
        char *slash = strrchr(mock_path, '/');
        if (slash != NULL) {
            strcpy(slash + 1, "mock_g1r_bridge");
            setenv("MOCK_G1R_BRIDGE_BIN", mock_path, 1);
        }
    }
    test_shutdown_goodbye_e2e();
    test_grace_reconnect_inproc();
    test_manager_restart_adoption();
    test_identity_signal();
    return g_failures ? 1 : 0;
}