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
static pid_t g_mgr_pid = -1;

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

static void setup_a8_env(void) {
    snprintf(g_state_dir, sizeof(g_state_dir), "%s/state", g_run_dir);
    setenv("ANDROID_USB_SERIAL_STATE_DIR", g_state_dir, 1);
    setenv("ANDROID_USB_SERIAL_DISABLE_REFRESH", "1", 1);
    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
    snprintf(g_pty_path, sizeof(g_pty_path), "%s/fake_pty", g_run_dir);
    FILE *f = fopen(g_pty_path, "w");
    if (f != NULL) {
        fclose(f);
    }
    device_state_init();
    device_state_save(g_state_dir);
    bridge_registry_init(g_state_dir);
    ingest_cpx_candidate();
    device_state_set_provision_state(g_usb_path, DS_BRIDGE_STARTING, "", "batch-a8", 0);
}

static int manager_start(void) {
    g_mgr_pid = test_spawn_manager();
    return test_wait_manager_ready(g_mgr_pid, 5000);
}

static void manager_stop(void) {
    if (g_mgr_pid > 0) {
        test_stop_manager_graceful(g_mgr_pid);
        g_mgr_pid = -1;
    }
}

static void test_inproc_register_ready_list(void) {
    setup_a8_env();
    bridge_registry_activate_slot(0, 1);
    char out[2048];
    char line[1024];
    pid_t bridge_pid = getpid();
    int64_t st = 424242;

    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"r1\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             g_usb_path, (int)bridge_pid, (long long)st, g_pty_path);
    if (bridge_registry_dispatch_line(0, line, strlen(line), out, sizeof(out)) < 0 ||
        strstr(out, "\"registration_id\"") == NULL) {
        test_fail("inproc_register", out);
        return;
    }
    char reg[48];
    ipc_json_param_string(out, "registration_id", reg, sizeof(reg));

    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"y1\",\"method\":\"BRIDGE_READY\",\"params\":{"
             "\"registration_id\":\"%s\"}}\n",
             reg);
    if (bridge_registry_dispatch_line(0, line, strlen(line), out, sizeof(out)) < 0 ||
        strstr(out, "\"pty_active\"") == NULL) {
        test_fail("inproc_ready", out);
        return;
    }

    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    if (ipc_format_list_ports_ok(out, sizeof(out), "lp", 0, NULL, &snap) < 0 ||
        strstr(out, g_pty_path) == NULL) {
        test_fail("inproc_list_ports", out);
        return;
    }

    snprintf(line, sizeof(line),
             "{\"type\":\"goodbye\",\"params\":{\"registration_id\":\"%s\",\"reason\":\"test\"}}\n",
             reg);
    bridge_registry_dispatch_line(0, line, strlen(line), out, sizeof(out));
    device_state_get_snapshot(&snap);
    if (ipc_format_list_ports_ok(out, sizeof(out), "lp2", 0, NULL, &snap) >= 0 &&
        strstr(out, g_pty_path) != NULL) {
        test_fail("inproc_goodbye", "pty still listed");
        return;
    }
    test_pass("inproc_register_ready_list");
}

static void test_reject_bad_identity(void) {
    setup_a8_env();
    unsetenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY");
    bridge_registry_activate_slot(1, 2);
    char out[2048];
    char line[1024];
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"r2\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":999999999,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             g_usb_path, (int)getpid(), g_pty_path);
    bridge_registry_dispatch_line(1, line, strlen(line), out, sizeof(out));
    if (strstr(out, "\"identity_rejected\"") != NULL || strstr(out, "\"ok\":false") != NULL) {
        test_pass("reject_bad_identity");
    } else {
        test_fail("reject_bad_identity", out);
    }
    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
}

static void test_integration_manager_socket(void) {
    snprintf(g_state_dir, sizeof(g_state_dir), "%s/state", g_run_dir);
    setenv("ANDROID_USB_SERIAL_STATE_DIR", g_state_dir, 1);
    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
    snprintf(g_pty_path, sizeof(g_pty_path), "%s/fake_pty", g_run_dir);
    FILE *pf = fopen(g_pty_path, "w");
    if (pf != NULL) {
        fclose(pf);
    }
    char mock_list[4096];
    char mock_launcher[4096];
    char cwd[4096];
    if (getcwd(cwd, sizeof(cwd)) == NULL) {
        test_fail("integration_start", "cwd");
        return;
    }
    snprintf(mock_list, sizeof(mock_list), "%s/tests/mock_serialusb_cpx.sh", cwd);
    snprintf(mock_launcher, sizeof(mock_launcher), "%s/tests/mock_provision_launcher.sh", cwd);
    setenv("ANDROID_USB_SERIAL_SERIALUSB_LIST", mock_list, 1);
    unsetenv("ANDROID_USB_SERIAL_DISABLE_REFRESH");
    setenv("ANDROID_USB_SERIAL_PROVISION_LAUNCHER", mock_launcher, 1);
    setenv("MOCK_PROVISION_SLEEP", "60", 1);
    setenv("MOCK_PROVISION_EXIT", "0", 1);

    if (manager_start() != 0) {
        test_fail("integration_start", "manager");
        return;
    }
    sleep(5);
    int pfd = test_connect_sock();
    const char *prov =
        "{\"ipc_version\":1,\"id\":\"pv\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":true,"
        "\"provision_batch\":\"int-batch\"}}\n";
    char resp[4096];
    if (pfd < 0 || ipc_exchange(pfd, prov, resp, sizeof(resp)) < 0) {
        test_fail("integration_provision", "io");
        close(pfd);
        manager_stop();
        return;
    }
    close(pfd);
    sleep(1);

    int fd = test_connect_sock();
    if (fd < 0) {
        test_fail("integration_connect", "sock");
        manager_stop();
        return;
    }
    pid_t bridge_pid = getpid() + 1;
    int64_t st = 55555;
    char hello[512];
    snprintf(hello, sizeof(hello),
             "{\"ipc_version\":1,\"type\":\"hello\",\"role\":\"bridge\",\"params\":{\"bridge_pid\":%d,"
             "\"bridge_starttime\":%lld}}\n",
             (int)bridge_pid, (long long)st);
    if (ipc_exchange(fd, hello, resp, sizeof(resp)) < 0 || strstr(resp, "\"ok\":true") == NULL) {
        test_fail("integration_hello", resp);
        close(fd);
        manager_stop();
        return;
    }

    setenv("ANDROID_USB_SERIAL_TEST_SKIP_IDENTITY", "1", 1);
    snprintf(hello, sizeof(hello),
             "{\"ipc_version\":1,\"id\":\"r1\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             g_usb_path, (int)bridge_pid, (long long)st, g_pty_path);
    if (ipc_exchange(fd, hello, resp, sizeof(resp)) < 0) {
        test_fail("integration_register", "io");
        close(fd);
        manager_stop();
        return;
    }
    char reg[48];
    if (ipc_json_param_string(resp, "registration_id", reg, sizeof(reg)) != 1) {
        test_fail("integration_register", resp);
        close(fd);
        manager_stop();
        return;
    }
    snprintf(hello, sizeof(hello),
             "{\"ipc_version\":1,\"id\":\"y1\",\"method\":\"BRIDGE_READY\",\"params\":{"
             "\"registration_id\":\"%s\"}}\n",
             reg);
    if (ipc_exchange(fd, hello, resp, sizeof(resp)) < 0 || strstr(resp, "\"pty_active\"") == NULL) {
        test_fail("integration_ready", resp);
        close(fd);
        manager_stop();
        return;
    }

    int cfd = test_connect_sock();
    const char *lp =
        "{\"ipc_version\":1,\"id\":\"lp\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":false}}\n";
    if (cfd >= 0 && ipc_exchange(cfd, lp, resp, sizeof(resp)) > 0 &&
        strstr(resp, g_pty_path) != NULL && strstr(resp, "\"registration_id\"") != NULL) {
        test_pass("integration_manager_socket");
    } else {
        test_fail("integration_manager_socket", resp);
    }
    if (cfd >= 0) {
        close(cfd);
    }
    close(fd);
    manager_stop();
}

static void test_grace_stale(void) {
    setup_a8_env();
    bridge_registry_activate_slot(2, 3);
    char out[2048];
    char line[1024];
    int64_t st = 777;
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"r3\",\"method\":\"REGISTER_BRIDGE\",\"params\":{"
             "\"usb_path\":\"%s\",\"bridge_pid\":%d,\"bridge_starttime\":%lld,\"pty_path\":\"%s\","
             "\"vid\":\"0x239A\",\"pid\":\"0x8018\",\"ipc_version\":1}}\n",
             g_usb_path, (int)getpid(), (long long)st, g_pty_path);
    bridge_registry_dispatch_line(2, line, strlen(line), out, sizeof(out));
    char reg[48];
    ipc_json_param_string(out, "registration_id", reg, sizeof(reg));
    snprintf(line, sizeof(line),
             "{\"ipc_version\":1,\"id\":\"y1\",\"method\":\"BRIDGE_READY\",\"params\":{"
             "\"registration_id\":\"%s\"}}\n",
             reg);
    bridge_registry_dispatch_line(2, line, strlen(line), out, sizeof(out));
    bridge_registry_on_disconnect(2);
    sleep((unsigned)BRIDGE_LIVENESS_GRACE_SEC + 1);
    bridge_registry_tick();
    device_row_t row;
    if (device_state_find_path(g_usb_path, &row) == 0 && row.state == DS_STALE) {
        test_pass("grace_stale");
    } else {
        test_fail("grace_stale", "state not stale");
    }
}

int main(int argc, char **argv) {
    if (test_prepare_run_dir() != 0) {
        fprintf(stderr, "run dir failed\n");
        return 1;
    }
    test_set_manager_bin_from_argv(argc > 0 ? argv[0] : NULL);
    char cwd[4096];
    if (getcwd(cwd, sizeof(cwd)) != NULL) {
        snprintf(g_fixture_dir, sizeof(g_fixture_dir), "%s/tests/fixtures", cwd);
    }
    test_inproc_register_ready_list();
    test_reject_bad_identity();
    test_integration_manager_socket();
    test_grace_stale();
    return g_failures ? 1 : 0;
}