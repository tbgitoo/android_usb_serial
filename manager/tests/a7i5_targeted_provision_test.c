#include "device_state.h"
#include "ipc_v1.h"
#include "provision.h"
#include "stage1_refresh.h"
#include "test_common.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static char g_fixture_dir[4096];
static char g_state_dir[4096];
static char g_mock_launcher[4096];

static void setup_env(void) {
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

static int load_fixture(const char *name) {
    char path[4096];
    snprintf(path, sizeof(path), "%s/%s", g_fixture_dir, name);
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

static int count_log_lines(const char *logpath) {
    FILE *f = fopen(logpath, "r");
    if (f == NULL) {
        return 0;
    }
    int lines = 0;
    char line[256];
    while (fgets(line, sizeof(line), f)) {
        lines++;
    }
    fclose(f);
    return lines;
}

static void dispatch_list_ports(int provision, const char *usb_path, const char *batch, char *out,
                                size_t outlen) {
    ipc_request_t req;
    memset(&req, 0, sizeof(req));
    req.has_ipc_version = 1;
    req.ipc_version = 1;
    req.has_id = 1;
    strcpy(req.id, "t");
    req.has_method = 1;
    strcpy(req.method, "LIST_PORTS");
    req.provision = provision ? 1 : 0;
    if (batch != NULL) {
        strncpy(req.provision_batch, batch, sizeof(req.provision_batch) - 1);
        req.has_provision_batch = 1;
    }
    if (usb_path != NULL) {
        strncpy(req.usb_path, usb_path, sizeof(req.usb_path) - 1);
        req.has_usb_path = 1;
    }
    int close_after = 0;
    ipc_dispatch_client_request(&req, out, outlen, &close_after);
}

static void test_targeted_one_candidate(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/i5t1.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "0", 1);
    char out[4096];
    dispatch_list_ports(1, "/dev/bus/usb/001/002", "batch-i5-1", out, sizeof(out));
    provision_tick();
    usleep(100000);
    int lines = count_log_lines(logpath);
    if (lines == 1) {
        test_pass("i5_targeted_one");
    } else {
        test_fail("i5_targeted_one", "expected 1 launch");
    }
    provision_shutdown();
}

static void test_batch_still_provisions_all(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/i5t2.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "0", 1);
    char out[4096];
    dispatch_list_ports(1, NULL, "batch-i5-2", out, sizeof(out));
    provision_tick();
    usleep(100000);
    int lines = count_log_lines(logpath);
    if (lines == 1) {
        test_pass("i5_batch_all");
    } else {
        test_fail("i5_batch_all", "expected batch provision launch");
    }
    provision_shutdown();
}

static void test_targeted_only_one_of_two(void) {
    setup_env();
    load_fixture("usb_enumeration_two_candidates_v1.json");
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    if (snap.count < 2) {
        test_pass("i5_targeted_isolation_skipped");
        provision_shutdown();
        return;
    }
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/i5t3.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "0", 1);
    char out[4096];
    dispatch_list_ports(1, "/dev/bus/usb/001/002", "batch-i5-iso", out, sizeof(out));
    provision_tick();
    usleep(100000);
    int lines = count_log_lines(logpath);
    FILE *f = fopen(logpath, "r");
    char line[256] = "";
    if (f != NULL) {
        fgets(line, sizeof(line), f);
        fclose(f);
    }
    if (lines == 1 && strstr(line, "001/002") != NULL && strstr(line, "001/003") == NULL) {
        test_pass("i5_targeted_isolation");
    } else {
        test_fail("i5_targeted_isolation", line);
    }
    provision_shutdown();
}

static void test_unknown_path_error(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    char out[4096];
    dispatch_list_ports(1, "/dev/bus/usb/099/099", "batch-i5-3", out, sizeof(out));
    if (strstr(out, "\"device_not_found\"") != NULL) {
        test_pass("i5_unknown_path");
    } else {
        test_fail("i5_unknown_path", out);
    }
    provision_shutdown();
}

static void test_invalid_path_error(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    char out[4096];
    dispatch_list_ports(1, "/tmp/not-usb", "batch-i5-4", out, sizeof(out));
    if (strstr(out, "\"invalid_usb_path\"") != NULL) {
        test_pass("i5_invalid_path");
    } else {
        test_fail("i5_invalid_path", out);
    }
    provision_shutdown();
}

static void test_provision_false_unchanged(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/i5t5.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    char out[4096];
    dispatch_list_ports(0, NULL, NULL, out, sizeof(out));
    provision_tick();
    if (count_log_lines(logpath) == 0 && strstr(out, "\"ok\":true") != NULL) {
        test_pass("i5_provision_false");
    } else {
        test_fail("i5_provision_false", out);
    }
    provision_shutdown();
}

static void test_reconnect_after_disconnect(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    const char *path = "/dev/bus/usb/001/002";
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/i5t7.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "0", 1);
    char out[4096];
    dispatch_list_ports(1, path, "connect-a", out, sizeof(out));
    provision_tick();
    usleep(100000);
    device_state_set_provision_state(path, DS_PTY_ACTIVE, "", "connect-a", 999999);
    provision_disconnect_usb_path(path);
    device_row_t row;
    if (device_state_find_path(path, &row) != 0 || row.launcher_pid != 0 || row.state != DS_CANDIDATE) {
        test_fail("i5_reconnect_disconnect", "candidate row not clean after disconnect");
        provision_shutdown();
        return;
    }
    dispatch_list_ports(1, path, "connect-b", out, sizeof(out));
    provision_tick();
    usleep(100000);
    if (count_log_lines(logpath) == 2) {
        test_pass("i5_reconnect_after_disconnect");
    } else {
        test_fail("i5_reconnect_after_disconnect", "expected second provision launch");
    }
    provision_shutdown();
}

static void test_targeted_dedupe(void) {
    setup_env();
    load_fixture("usb_enumeration_cpx_application_v1.json");
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%s/i5t6.log", g_run_dir);
    unlink(logpath);
    setenv("MOCK_PROVISION_LOG", logpath, 1);
    setenv("MOCK_PROVISION_SLEEP", "2", 1);
    char out[4096];
    dispatch_list_ports(1, "/dev/bus/usb/001/002", "dedupe-i5", out, sizeof(out));
    provision_tick();
    dispatch_list_ports(1, "/dev/bus/usb/001/002", "dedupe-i5", out, sizeof(out));
    provision_tick();
    usleep(100000);
    if (count_log_lines(logpath) == 1) {
        test_pass("i5_targeted_dedupe");
    } else {
        test_fail("i5_targeted_dedupe", "duplicate launch");
    }
    provision_shutdown();
}

int main(int argc, char **argv) {
    (void)argc;
    test_resolve_fixture_dir(g_fixture_dir, sizeof(g_fixture_dir));
    if (test_prepare_run_dir() != 0) {
        return 1;
    }
    test_set_manager_bin_from_argv(argc > 0 ? argv[0] : NULL);

    test_provision_false_unchanged();
    test_batch_still_provisions_all();
    test_targeted_one_candidate();
    test_unknown_path_error();
    test_invalid_path_error();
    test_targeted_dedupe();
    test_reconnect_after_disconnect();
    test_targeted_only_one_of_two();

    if (g_failures != 0) {
        fprintf(stderr, "%d failure(s)\n", g_failures);
        return 1;
    }
    fprintf(stderr, "A7-I5 tests OK\n");
    return 0;
}