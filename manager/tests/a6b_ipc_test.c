#include "ipc_v1.h"
#include "test_common.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/wait.h>
#include <unistd.h>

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

static int start_manager(void) {
    g_mgr_pid = test_spawn_manager();
    return test_wait_manager_ready(g_mgr_pid, 5000);
}

static void stop_manager(void) {
    if (g_mgr_pid > 0) {
        test_stop_manager_graceful(g_mgr_pid);
        g_mgr_pid = -1;
    }
}

static void test_A_ping(void) {
    if (start_manager() != 0) {
        test_fail("A_ping", "manager start");
        return;
    }
    int fd = test_connect_sock();
    char resp[2048];
    const char *req = "{\"ipc_version\":1,\"id\":\"a1\",\"method\":\"PING\",\"params\":{}}\n";
    if (fd < 0 || ipc_exchange(fd, req, resp, sizeof(resp)) < 0) {
        test_fail("A_ping", "io");
        close(fd);
        stop_manager();
        return;
    }
    if (strstr(resp, "\"ok\":true") == NULL ||
        strstr(resp, "\"manager_version\":\"" MANAGER_VERSION "\"") == NULL ||
        strstr(resp, "\"ipc_version\":1") == NULL || strstr(resp, "\"uptime_sec\":") == NULL ||
        strstr(resp, "\"id\":\"a1\"") == NULL) {
        test_fail("A_ping", resp);
    } else {
        test_pass("A_ping");
    }
    close(fd);
    stop_manager();
}

static void test_B_get_status(void) {
    if (start_manager() != 0) {
        test_fail("B_get_status", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[4096];
    const char *req = "{\"ipc_version\":1,\"id\":\"b2\",\"method\":\"GET_STATUS\",\"params\":{}}\n";
    if (ipc_exchange(fd, req, resp, sizeof(resp)) < 0) {
        test_fail("B_get_status", "io");
        close(fd);
        stop_manager();
        return;
    }
    if (strstr(resp, "\"devices\":[]") == NULL || strstr(resp, "\"active\":0") == NULL ||
        strstr(resp, "\"pending\":0") == NULL) {
        test_fail("B_get_status", resp);
    } else {
        test_pass("B_get_status");
    }
    close(fd);
    stop_manager();
}

static void test_C_list_ports(void) {
    if (start_manager() != 0) {
        test_fail("C_list_ports", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[4096];
    const char *req =
        "{\"ipc_version\":1,\"id\":\"c3\",\"method\":\"LIST_PORTS\",\"params\":{\"provision\":false}}\n";
    if (ipc_exchange(fd, req, resp, sizeof(resp)) < 0) {
        test_fail("C_list_ports", "io");
        close(fd);
        stop_manager();
        return;
    }
    if (strstr(resp, "\"ports\":[]") == NULL || strstr(resp, "\"ok\":true") == NULL) {
        test_fail("C_list_ports", resp);
    } else {
        test_pass("C_list_ports");
    }
    close(fd);
    stop_manager();
}

static void test_D_correlation(void) {
    if (start_manager() != 0) {
        test_fail("D_correlation", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[2048];
    const char *req = "{\"ipc_version\":1,\"id\":\"corr-uuid-99\",\"method\":\"PING\",\"params\":{}}\n";
    ipc_exchange(fd, req, resp, sizeof(resp));
    if (strstr(resp, "\"id\":\"corr-uuid-99\"") == NULL) {
        test_fail("D_correlation", resp);
    } else {
        test_pass("D_correlation");
    }
    close(fd);
    stop_manager();
}

static void test_E_invalid_json(void) {
    if (start_manager() != 0) {
        test_fail("E_invalid_json", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[1024];
    if (ipc_exchange(fd, "{not json\n", resp, sizeof(resp)) < 0) {
        test_fail("E_invalid_json", "io");
        close(fd);
        stop_manager();
        return;
    }
    if (strstr(resp, "\"code\":\"invalid_json\"") == NULL) {
        test_fail("E_invalid_json", resp);
    } else {
        test_pass("E_invalid_json");
    }
    close(fd);
    stop_manager();
}

static void test_F_missing_fields(void) {
    if (start_manager() != 0) {
        test_fail("F_missing_fields", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[1024];
    const char *req = "{\"ipc_version\":1,\"method\":\"PING\",\"params\":{}}\n";
    ipc_exchange(fd, req, resp, sizeof(resp));
    if (strstr(resp, "\"code\":\"invalid_request\"") == NULL) {
        test_fail("F_missing_fields", resp);
    } else {
        test_pass("F_missing_fields");
    }
    close(fd);
    stop_manager();
}

static void test_G_unknown_command(void) {
    if (start_manager() != 0) {
        test_fail("G_unknown_command", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[1024];
    const char *req = "{\"ipc_version\":1,\"id\":\"g\",\"method\":\"NOPE\",\"params\":{}}\n";
    ipc_exchange(fd, req, resp, sizeof(resp));
    if (strstr(resp, "\"code\":\"unknown_method\"") == NULL) {
        test_fail("G_unknown_command", resp);
    } else {
        test_pass("G_unknown_command");
    }
    close(fd);
    stop_manager();
}

static void test_H_unsupported_version(void) {
    if (start_manager() != 0) {
        test_fail("H_unsupported_version", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[1024];
    const char *req = "{\"ipc_version\":2,\"id\":\"h\",\"method\":\"PING\",\"params\":{}}\n";
    ipc_exchange(fd, req, resp, sizeof(resp));
    if (strstr(resp, "\"code\":\"unsupported_ipc_version\"") == NULL) {
        test_fail("H_unsupported_version", resp);
    } else {
        test_pass("H_unsupported_version");
    }
    close(fd);
    stop_manager();
}

static void test_I_oversized(void) {
    if (start_manager() != 0) {
        test_fail("I_oversized", "start");
        return;
    }
    int fd = test_connect_sock();
    char *big = malloc(IPC_MAX_LINE + 64);
    if (big == NULL) {
        test_fail("I_oversized", "malloc");
        stop_manager();
        return;
    }
    memset(big, 'A', IPC_MAX_LINE + 1);
    big[IPC_MAX_LINE + 1] = '\n';
    big[IPC_MAX_LINE + 2] = '\0';
    ssize_t w1 = write(fd, big, IPC_MAX_LINE + 2);
    char resp[1024];
    ssize_t nr = read(fd, resp, sizeof(resp) - 1);
    if (w1 > 0 && nr > 0) {
        resp[nr] = '\0';
        if (strstr(resp, "\"code\":\"message_too_large\"") != NULL) {
            test_pass("I_oversized");
        } else {
            test_fail("I_oversized", resp);
        }
    } else {
        test_fail("I_oversized", "io");
    }
    free(big);
    close(fd);
    stop_manager();
}

static void test_J_partial_read(void) {
    if (start_manager() != 0) {
        test_fail("J_partial_read", "start");
        return;
    }
    int fd = test_connect_sock();
    const char *line = "{\"ipc_version\":1,\"id\":\"j\",\"method\":\"PING\",\"params\":{}}\n";
    size_t half = strlen(line) / 2;
    write(fd, line, half);
    usleep(100000);
    write(fd, line + half, strlen(line) - half);
    char resp[2048];
    size_t off = 0;
    while (off + 1 < sizeof(resp)) {
        ssize_t nr = read(fd, resp + off, sizeof(resp) - off - 1);
        if (nr <= 0) {
            break;
        }
        off += (size_t)nr;
        resp[off] = '\0';
        if (strchr(resp, '\n') != NULL) {
            break;
        }
    }
    if (strstr(resp, "\"id\":\"j\"") != NULL && strstr(resp, "\"ok\":true") != NULL) {
        test_pass("J_partial_read");
    } else {
        test_fail("J_partial_read", resp);
    }
    close(fd);
    stop_manager();
}

static void test_K_partial_write(void) {
    if (start_manager() != 0) {
        test_fail("K_partial_write", "start");
        return;
    }
    int fd = test_connect_sock();
    const char *req = "{\"ipc_version\":1,\"id\":\"k\",\"method\":\"PING\",\"params\":{}}\n";
    write(fd, req, strlen(req));
    char resp[2048];
    size_t off = 0;
    while (off + 1 < sizeof(resp)) {
        ssize_t nr = read(fd, resp + off, 1);
        if (nr <= 0) {
            break;
        }
        off += (size_t)nr;
        if (resp[off - 1] == '\n') {
            break;
        }
        usleep(1000);
    }
    resp[off] = '\0';
    if (strstr(resp, "\"ok\":true") != NULL && strstr(resp, "\"id\":\"k\"") != NULL) {
        test_pass("K_partial_write");
    } else {
        test_fail("K_partial_write", resp);
    }
    close(fd);
    stop_manager();
}

static void test_L_disconnect(void) {
    if (start_manager() != 0) {
        test_fail("L_disconnect", "start");
        return;
    }
    int fd = test_connect_sock();
    close(fd);
    usleep(100000);
    int fd2 = test_connect_sock();
    char resp[1024];
    const char *req = "{\"ipc_version\":1,\"id\":\"l\",\"method\":\"PING\",\"params\":{}}\n";
    if (fd2 >= 0 && ipc_exchange(fd2, req, resp, sizeof(resp)) > 0) {
        test_pass("L_disconnect");
    } else {
        test_fail("L_disconnect", "manager died");
    }
    close(fd2);
    stop_manager();
}

static void test_M_slow_client(void) {
    if (start_manager() != 0) {
        test_fail("M_slow_client", "start");
        return;
    }
    int slow = test_connect_sock();
    const char *req = "{\"ipc_version\":1,\"id\":\"slow\",\"method\":\"PING\",\"params\":{}}\n";
    write(slow, req, strlen(req));
    int fast = test_connect_sock();
    char resp[2048];
    const char *req2 = "{\"ipc_version\":1,\"id\":\"fast\",\"method\":\"PING\",\"params\":{}}\n";
    if (ipc_exchange(fast, req2, resp, sizeof(resp)) > 0 && strstr(resp, "\"id\":\"fast\"") != NULL) {
        test_pass("M_slow_client");
    } else {
        test_fail("M_slow_client", resp);
    }
    close(fast);
    read(slow, resp, sizeof(resp) - 1);
    close(slow);
    stop_manager();
}

static void test_N_concurrent(void) {
    if (start_manager() != 0) {
        test_fail("N_concurrent", "start");
        return;
    }
    int ok = 1;
    for (int i = 0; i < 6; i++) {
        int fd = test_connect_sock();
        char req[128];
        char resp[1024];
        snprintf(req, sizeof(req),
                 "{\"ipc_version\":1,\"id\":\"n%d\",\"method\":\"PING\",\"params\":{}}\n", i);
        if (fd < 0 || ipc_exchange(fd, req, resp, sizeof(resp)) < 0) {
            ok = 0;
        }
        close(fd);
    }
    if (ok) {
        test_pass("N_concurrent");
    } else {
        test_fail("N_concurrent", "one failed");
    }
    stop_manager();
}

static void test_O_shutdown_clients(void) {
    if (start_manager() != 0) {
        test_fail("O_shutdown_clients", "start");
        return;
    }
    int fd = test_connect_sock();
  const char *req = "{\"ipc_version\":1,\"id\":\"o\",\"method\":\"PING\",\"params\":{}}\n";
    write(fd, req, strlen(req));
    kill(g_mgr_pid, SIGTERM);
    int status = 0;
    waitpid(g_mgr_pid, &status, 0);
    g_mgr_pid = -1;
    if (WIFEXITED(status) && WEXITSTATUS(status) == 0) {
        test_pass("O_shutdown_clients");
    } else {
        test_fail("O_shutdown_clients", "bad exit");
    }
    close(fd);
}

static void test_P_sigkill_restart(void) {
    if (start_manager() != 0) {
        test_fail("P_sigkill_restart", "start");
        return;
    }
    kill(g_mgr_pid, SIGKILL);
    waitpid(g_mgr_pid, NULL, 0);
    g_mgr_pid = -1;
    usleep(200000);
    if (start_manager() != 0) {
        test_fail("P_sigkill_restart", "restart");
        return;
    }
    int fd = test_connect_sock();
    char resp[1024];
    const char *req = "{\"ipc_version\":1,\"id\":\"p\",\"method\":\"PING\",\"params\":{}}\n";
    if (ipc_exchange(fd, req, resp, sizeof(resp)) > 0) {
        test_pass("P_sigkill_restart");
    } else {
        test_fail("P_sigkill_restart", "ping after restart");
    }
    close(fd);
    stop_manager();
}

static void test_list_ports_provision_true(void) {
    if (start_manager() != 0) {
        test_fail("LIST_PORTS_provision_true", "start");
        return;
    }
    int fd = test_connect_sock();
    char resp[2048];
    const char *req =
        "{\"ipc_version\":1,\"id\":\"pt\",\"method\":\"LIST_PORTS\",\"params\":{"
        "\"provision\":true,\"provision_batch\":\"batch-abc\"}}\n";
    ipc_exchange(fd, req, resp, sizeof(resp));
    if (strstr(resp, "\"ports\":[]") != NULL && strstr(resp, "\"provision_batch\":\"batch-abc\"") != NULL) {
        test_pass("LIST_PORTS_provision_true");
    } else {
        test_fail("LIST_PORTS_provision_true", resp);
    }
    close(fd);
    stop_manager();
}

int main(int argc, char **argv) {
    test_set_manager_bin_from_argv(argc > 0 ? argv[0] : NULL);
    if (test_prepare_run_dir() != 0) {
        fprintf(stderr, "setup failed\n");
        return 1;
    }
    test_A_ping();
    test_B_get_status();
    test_C_list_ports();
    test_D_correlation();
    test_E_invalid_json();
    test_F_missing_fields();
    test_G_unknown_command();
    test_H_unsupported_version();
    test_I_oversized();
    test_J_partial_read();
    test_K_partial_write();
    test_L_disconnect();
    test_M_slow_client();
    test_N_concurrent();
    test_O_shutdown_clients();
    test_P_sigkill_restart();
    test_list_ports_provision_true();

    if (g_failures > 0) {
        fprintf(stderr, "%d A6-B test(s) failed\n", g_failures);
        return 1;
    }
    fprintf(stderr, "all A6-B IPC tests passed\n");
    return 0;
}