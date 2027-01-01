#include "cdc_acm_classifier.h"
#include "device_state.h"
#include "ipc_v1.h"
#include "stage1_refresh.h"
#include "test_common.h"
#include "usb_enumeration.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static char g_fixture_dir[4096];

static int read_file(const char *path, char **out, size_t *outlen) {
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        return -1;
    }
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (sz <= 0 || sz > USB_ENUM_MAX_JSON) {
        fclose(f);
        return -1;
    }
    char *buf = malloc((size_t)sz + 1);
    if (buf == NULL) {
        fclose(f);
        return -1;
    }
    fread(buf, 1, (size_t)sz, f);
    buf[sz] = '\0';
    fclose(f);
    *out = buf;
    *outlen = (size_t)sz;
    return 0;
}

static const char *fixture(const char *name) {
    static char path[4096];
    snprintf(path, sizeof(path), "%s/%s", g_fixture_dir, name);
    return path;
}

static void classify_fixture(const char *test, const char *file, int expect_candidates, int expect_total) {
    char *json = NULL;
    size_t len = 0;
    if (read_file(fixture(file), &json, &len) != 0) {
        test_fail(test, "read fixture");
        return;
    }
    usb_enumeration_t e;
    int pr = usb_enumeration_parse(json, len, &e);
    if (pr != 0) {
        test_fail(test, "parse");
        free(json);
        return;
    }
    enumeration_classification_t c;
    cdc_acm_classify(&e, &c);
    int cand = 0;
    for (int i = 0; i < c.device_count; i++) {
        if (c.devices[i].capability == SERIAL_CAP_CDC_ACM_CANDIDATE) {
            cand++;
        }
    }
    if (c.device_count != expect_total || cand != expect_candidates) {
        test_fail(test, "counts");
    } else {
        test_pass(test);
    }
    free(json);
}

static void test_B_cpx(void) {
    char *json = NULL;
    size_t len = 0;
    read_file(fixture("usb_enumeration_cpx_application_v1.json"), &json, &len);
    usb_enumeration_t e;
    usb_enumeration_parse(json, len, &e);
    enumeration_classification_t c;
    cdc_acm_classify(&e, &c);
    if (c.device_count != 1 || c.devices[0].capability != SERIAL_CAP_CDC_ACM_CANDIDATE) {
        test_fail("B_cpx", "not candidate");
        free(json);
        return;
    }
    if (e.devices[0].vendor_id != 0x239A && e.devices[0].vendor_id != 9114) {
        test_fail("B_cpx", "vid");
        free(json);
        return;
    }
    if (c.devices[0].communication_interface_id != 0 || c.devices[0].data_interface_id != 1) {
        test_fail("B_cpx", "ifaces");
        free(json);
        return;
    }
    test_pass("B_cpx");
    free(json);
}

static void test_M_appear(void) {
    device_state_init();
    stage1_refresh_ingest_json_for_test("{\"schema_version\":1,\"devices\":[]}", 35);
    char *json = NULL;
    size_t len = 0;
    read_file(fixture("usb_enumeration_cpx_application_v1.json"), &json, &len);
    stage1_refresh_ingest_json_for_test(json, len);
    device_snapshot_t s;
    device_state_get_snapshot(&s);
    if (s.count != 1 || s.rows[0].state != DS_CANDIDATE) {
        test_fail("M_appear", "state");
    } else {
        test_pass("M_appear");
    }
    free(json);
}

static void test_N_disappear(void) {
    device_state_init();
    char *json = NULL;
    size_t len = 0;
    read_file(fixture("usb_enumeration_cpx_application_v1.json"), &json, &len);
    stage1_refresh_ingest_json_for_test(json, len);
    stage1_refresh_ingest_json_for_test("{\"schema_version\":1,\"devices\":[]}", 35);
    device_snapshot_t s;
    device_state_get_snapshot(&s);
    if (s.count != 1 || s.rows[0].state != DS_DISCONNECTED) {
        test_fail("N_disappear", "state");
    } else {
        test_pass("N_disappear");
    }
    free(json);
}

static void test_L_preserve_on_bad(void) {
    device_state_init();
    char *json = NULL;
    size_t len = 0;
    read_file(fixture("usb_enumeration_cpx_application_v1.json"), &json, &len);
    stage1_refresh_ingest_json_for_test(json, len);
    stage1_refresh_ingest_json_for_test("{not-json", 9);
    device_snapshot_t s;
    device_state_get_snapshot(&s);
    if (s.count != 1 || s.rows[0].state != DS_CANDIDATE) {
        test_fail("L_preserve", "lost snapshot");
    } else {
        test_pass("L_preserve");
    }
    free(json);
}

static void test_F_malformed(void) {
    usb_enumeration_t e;
    if (usb_enumeration_parse("{bad", 4, &e) != -1) {
        test_fail("F_malformed", "accepted");
    } else {
        test_pass("F_malformed");
    }
}

static void test_G_schema(void) {
    usb_enumeration_t e;
    if (usb_enumeration_parse("{\"schema_version\":2,\"devices\":[]}", 32, &e) != -2) {
        test_fail("G_schema", "accepted");
    } else {
        test_pass("G_schema");
    }
}

static void test_P_get_status_candidate(void) {
    device_state_init();
    char *json = NULL;
    size_t len = 0;
    read_file(fixture("usb_enumeration_cpx_application_v1.json"), &json, &len);
    stage1_refresh_ingest_json_for_test(json, len);
    device_snapshot_t snap;
    device_state_get_snapshot(&snap);
    char out[8192];
    int n = ipc_format_get_status_snapshot(out, sizeof(out), "p1", &snap, NULL);
    if (n < 0 || strstr(out, "\"state\":\"candidate\"") == NULL || strstr(out, "0x239A") == NULL) {
        test_fail("P_get_status", out);
    } else {
        test_pass("P_get_status");
    }
    free(json);
}

static void test_R_replug_after_unplug(void) {
    device_state_init();
    char *json = NULL;
    size_t len = 0;
    read_file(fixture("usb_enumeration_cpx_application_v1.json"), &json, &len);
    stage1_refresh_ingest_json_for_test(json, len);
    stage1_refresh_ingest_json_for_test("{\"schema_version\":1,\"devices\":[]}", 35);
    device_snapshot_t mid;
    device_state_get_snapshot(&mid);
    if (mid.count != 1 || mid.rows[0].state != DS_DISCONNECTED) {
        test_fail("R_replug_mid", "expected disconnected");
        free(json);
        return;
    }
    stage1_refresh_ingest_json_for_test(json, len);
    device_snapshot_t s;
    device_state_get_snapshot(&s);
    if (s.count == 1 && s.rows[0].state == DS_CANDIDATE) {
        test_pass("R_replug_after_unplug");
    } else {
        test_fail("R_replug_after_unplug", "expected candidate after replug");
    }
    free(json);
}

static void test_Q_list_ports_empty(void) {
    char out[512];
    int n = ipc_format_list_ports_ok(out, sizeof(out), "q", 0, NULL, NULL);
    if (n > 0 && strstr(out, "\"ports\":[]") != NULL) {
        test_pass("Q_list_ports_empty");
    } else {
        test_fail("Q_list_ports_empty", out);
    }
}

int main(int argc, char **argv) {
    (void)argc;
    (void)argv;
    test_resolve_fixture_dir(g_fixture_dir, sizeof(g_fixture_dir));

    test_prepare_run_dir();
    device_state_init();

    classify_fixture("A_empty", "usb_enumeration_empty_v1.json", 0, 0);
    test_B_cpx();
    classify_fixture("C_hid", "usb_enumeration_hid_only_v1.json", 0, 1);
    classify_fixture("D_misc", "usb_enumeration_misc_device_class_only_v1.json", 0, 1);
    classify_fixture("E_multi", "usb_enumeration_cpx_plus_hid_v1.json", 1, 2);
    test_F_malformed();
    test_G_schema();
    test_L_preserve_on_bad();
    test_M_appear();
    test_N_disappear();
    test_R_replug_after_unplug();
    test_P_get_status_candidate();
    test_Q_list_ports_empty();

    if (g_failures > 0) {
        fprintf(stderr, "%d A6-C test(s) failed\n", g_failures);
        return 1;
    }
    fprintf(stderr, "all A6-C stage1 unit tests passed\n");
    return 0;
}