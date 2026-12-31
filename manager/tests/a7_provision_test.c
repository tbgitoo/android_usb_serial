#include "device_state.h"
#include "ipc_v1.h"
#include "provision.h"
#include "stage1_refresh.h"
#include "test_common.h"

#include <signal.h>
#include <stdio.h>
#include <sys/stat.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

static char g_fixture_dir[4096];
static char g_state_dir[4096];
static char g_mock_launcher[4096];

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

static void setup_provision_test_env(void) {
    snprintf(g_state_dir, sizeof(g_state_dir), "%s/state", g_run_dir);
    setenv("ANDROID_USB_SERIAL_STATE_DIR", g_state_dir, 1);
    snprintf(g_mock_launcher, sizeof(g_mock_launcher), "%s/../tests/mock_provision_launcher.sh",
             g_run_dir);
    char cwd[4096];
    if (getcwd(cwd, sizeof(cwd)) != NULL) {
        snprintf(g_mock_launcher, sizeof(g_mock_launcher), "%s/tests/mock_provision_launcher.sh", cwd);
    }
    device_state_init();
    device_state_save(g_state_dir);
    provision_init(g_state_dir);
    provision_set_launcher_override(g_mock_launcher);
    setenv("ANDROID_USB_SERIAL_DISABLE_REFRESH", "1", 1);
}

static void test_1_provision_false_no_launch(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/prov1.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);

    ipc_request_t req;
    memset(&req, 0, sizeof(req));
    req.has_ipc_version = 1;
    req.ipc_version = 1;
    req.has_id = 1;
    req.has_method = 1;
    strcpy(req.id, "1");
    strcpy(req.method, "LIST_PORTS");
    req.provision = 0;
    char out[4096];
    int close_after = 0;
    ipc_dispatch_client_request(&req, out, sizeof(out), &close_after);
    provision_tick();
    usleep(100000);
    FILE *f = fopen(logpath, "r");
    if (f == NULL) {
        test_pass("1_provision_false_no_launch");
    } else {
        fclose(f);
        test_fail("1_provision_false_no_launch", "mock launched");
    }
}

static void test_2_provision_true_starts_async(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/prov2.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "2", 1);
    setenv("MOCK_PROVISION_EXIT", "0", 1);

    ipc_request_t req;
    memset(&req, 0, sizeof(req));
    req.has_ipc_version = 1;
    req.ipc_version = 1;
    req.has_id = 1;
    req.has_method = 1;
    strcpy(req.id, "2");
    strcpy(req.method, "LIST_PORTS");
    req.provision = 1;
    strcpy(req.provision_batch, "batch-a");
    req.has_provision_batch = 1;
    char out[4096];
    int close_after = 0;
    int n = ipc_dispatch_client_request(&req, out, sizeof(out), &close_after);
    out[sizeof(out) - 1] = '\0';
    if (n < 0 || strstr(out, "\"ports\":[]") == NULL) {
        char detail[256];
        snprintf(detail, sizeof(detail), "n=%d %s", n, out);
        test_fail("2_provision_async", detail);
        provision_shutdown();
        return;
    }
    usleep(150000);
    FILE *f = fopen(logpath, "r");
    if (f != NULL) {
        test_pass("2_provision_async");
        fclose(f);
    } else {
        test_fail("2_provision_async", "launcher not started");
    }
    for (int i = 0; i < 40; i++) {
        provision_tick();
        usleep(50000);
        if (provision_active_launchers() == 0) {
            break;
        }
    }
    provision_shutdown();
}

static void test_3_ipc_while_pending(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    setenv("MOCK_PROVISION_SLEEP", "1", 1);
    provision_request_batch("batch-b");
    provision_tick();
    ipc_request_t req;
    memset(&req, 0, sizeof(req));
    req.has_ipc_version = 1;
    req.ipc_version = 1;
    req.has_id = 1;
    req.has_method = 1;
    strcpy(req.id, "3");
    strcpy(req.method, "PING");
    char out[4096];
    int close_after = 0;
    int pn = ipc_dispatch_client_request(&req, out, sizeof(out), &close_after);
    if (pn > 0 && strstr(out, "\"ok\":true") != NULL) {
        test_pass("3_ipc_while_pending");
    } else {
        test_fail("3_ipc_while_pending", out);
    }
    provision_shutdown();
}

static void test_4_dedupe_same_batch(void) {
    provision_shutdown();
    setup_provision_test_env();
    ingest_cpx_candidate();
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/prov4.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "1", 1);
    provision_request_batch("dedupe-batch");
    provision_tick();
    provision_request_batch("dedupe-batch");
    provision_tick();
    usleep(150000);
    int lines = 0;
    FILE *f = fopen(logpath, "r");
    char line[256];
    if (f != NULL) {
        while (fgets(line, sizeof(line), f)) {
            lines++;
        }
        fclose(f);
    }
    if (lines == 1) {
        test_pass("4_dedupe_same_batch");
    } else {
        test_fail("4_dedupe_same_batch", "expected 1 launch");
    }
    provision_shutdown();
}

static void test_5_not_serial_not_provisioned(void) {
    setup_provision_test_env();
    char path[4096];
    snprintf(path, sizeof(path), "%s/usb_enumeration_empty_v1.json", g_fixture_dir);
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        test_fail("5_not_serial", "fixture");
        return;
    }
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    char *json = malloc((size_t)sz + 1);
    fread(json, 1, (size_t)sz, f);
    json[sz] = '\0';
    fclose(f);
    stage1_refresh_ingest_json_for_test(json, (size_t)sz);
    free(json);
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/prov5.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    provision_request_batch("batch-ns");
    provision_tick();
    f = fopen(logpath, "r");
    if (f == NULL) {
        test_pass("5_not_serial");
    } else {
        fclose(f);
        test_fail("5_not_serial", "launched");
    }
}

static void test_6_launcher_nonzero_exit(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    setenv("MOCK_PROVISION_SLEEP", "0", 1);
    setenv("MOCK_PROVISION_EXIT", "9", 1);
    provision_request_batch("batch-fail");
    provision_tick();
    usleep(200000);
    provision_tick();
    device_row_t row;
    if (device_state_find_path("/dev/bus/usb/001/002", &row) == 0 && row.state == DS_FAILED) {
        test_pass("6_launcher_nonzero");
    } else {
        test_fail("6_launcher_nonzero", "state");
    }
}

static void test_7_launcher_timeout(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    setenv("MOCK_PROVISION_SLEEP", "5", 1);
    setenv("ANDROID_USB_SERIAL_PROVISION_BRIDGE_TIMEOUT_SEC", "1", 1);
    provision_init(g_state_dir);
    provision_set_launcher_override(g_mock_launcher);
    provision_request_batch("batch-to");
    provision_tick();
    sleep(2);
    provision_tick();
    device_row_t row;
    if (device_state_find_path("/dev/bus/usb/001/002", &row) == 0 && row.state == DS_FAILED &&
        strstr(row.last_error, "bridge_starting_timeout") != NULL) {
        test_pass("7_launcher_timeout");
    } else {
        test_fail("7_launcher_timeout", row.last_error);
    }
    provision_shutdown();
}

static void test_8_retry_new_batch(void) {
    provision_shutdown();
    setup_provision_test_env();
    ingest_cpx_candidate();
    setenv("MOCK_PROVISION_EXIT", "1", 1);
    setenv("MOCK_PROVISION_SLEEP", "0", 1);
    provision_request_batch("batch-r1");
    provision_tick();
    usleep(150000);
    provision_tick();
    setenv("MOCK_PROVISION_EXIT", "0", 1);
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/prov8.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    provision_request_batch("batch-r2");
    provision_tick();
    usleep(150000);
    FILE *f = fopen(logpath, "r");
    if (f != NULL) {
        test_pass("8_retry_new_batch");
        fclose(f);
    } else {
        test_fail("8_retry_new_batch", "no relaunch");
    }
    provision_shutdown();
}

static void test_9_unplug_during_provision(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    setenv("MOCK_PROVISION_SLEEP", "2", 1);
    provision_request_batch("batch-unplug");
    provision_tick();
    stage1_refresh_ingest_json_for_test("{\"schema_version\":1,\"devices\":[]}\n", 36);
    provision_tick();
    device_row_t row;
    if (device_state_find_path("/dev/bus/usb/001/002", &row) == 0 && row.state == DS_DISCONNECTED) {
        test_pass("9_unplug_during_provision");
    } else {
        test_fail("9_unplug_during_provision", "state");
    }
    provision_shutdown();
}

static void test_10_shutdown_reaps_launcher(void) {
    setup_provision_test_env();
    ingest_cpx_candidate();
    setenv("MOCK_PROVISION_SLEEP", "30", 1);
    provision_request_batch("batch-shutdown");
    provision_tick();
    if (provision_active_launchers() < 1) {
        test_fail("10_shutdown_reap", "no launcher");
        return;
    }
    provision_shutdown();
    if (provision_active_launchers() == 0) {
        test_pass("10_shutdown_reap");
    } else {
        test_fail("10_shutdown_reap", "launcher still active");
    }
}

static void test_11_manager_integration_provision_false(void) {
    /* Uses MANAGER_BIN from argv[0] → android_usb_serial_manager */
    pid_t pid = test_spawn_manager();
    if (test_wait_manager_ready(pid, 5000) != 0) {
        test_fail("11_mgr_provision_false", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[2048];
    const char *req =
        "{\"ipc_version\":1,\"id\":\"11\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":false}}\n";
    ssize_t wr = write(fd, req, strlen(req));
    ssize_t nr = read(fd, resp, sizeof(resp) - 1);
    resp[nr > 0 ? (size_t)nr : 0] = '\0';
    kill(pid, SIGTERM);
    waitpid(pid, NULL, 0);
    close(fd);
    if (wr > 0 && strstr(resp, "\"ports\":[]") != NULL) {
        test_pass("11_mgr_provision_false");
    } else {
        test_fail("11_mgr_provision_false", resp);
    }
}

int main(int argc, char **argv) {
    (void)argc;
    strncpy(g_fixture_dir, "tests/fixtures", sizeof(g_fixture_dir) - 1);
    char cwd[4096];
    if (getcwd(cwd, sizeof(cwd)) != NULL) {
        snprintf(g_fixture_dir, sizeof(g_fixture_dir), "%s/tests/fixtures", cwd);
    }
    if (test_prepare_run_dir() != 0) {
        return 1;
    }
    test_set_manager_bin_from_argv(argc > 0 ? argv[0] : NULL);

    test_1_provision_false_no_launch();
    test_2_provision_true_starts_async();
    test_3_ipc_while_pending();
    test_4_dedupe_same_batch();
    test_5_not_serial_not_provisioned();
    test_6_launcher_nonzero_exit();
    test_7_launcher_timeout();
    test_8_retry_new_batch();
    test_9_unplug_during_provision();
    test_10_shutdown_reaps_launcher();
    test_11_manager_integration_provision_false();

    if (g_failures != 0) {
        fprintf(stderr, "%d failure(s)\n", g_failures);
        return 1;
    }
    fprintf(stderr, "A7 tests OK\n");
    return 0;
}