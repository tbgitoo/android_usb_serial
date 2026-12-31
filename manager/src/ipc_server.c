#include "ipc_server.h"

#include "bridge_registry.h"
#include "ipc_json.h"
#include "ipc_v1.h"
#include "provision.h"
#include "stage1_refresh.h"
/* stage1_refresh_shutdown on *stop */

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

typedef struct {
    int fd;
    int active;
    char read_buf[IPC_MAX_LINE + 2];
    size_t read_len;
    char write_buf[IPC_MAX_LINE + 512];
    size_t write_len;
    size_t write_off;
    time_t activity_at;
    int close_when_drained;
    int bridge_mode; /* 0 undecided, 1 client, 2 bridge */
    int slot_index;
} client_slot_t;

static client_slot_t g_clients[IPC_MAX_CLIENTS];

static int set_nonblock(int fd) {
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags < 0) {
        return -1;
    }
    return fcntl(fd, F_SETFL, flags | O_NONBLOCK);
}

static void client_reset(client_slot_t *c) {
    if (c->bridge_mode == 2) {
        bridge_registry_on_disconnect(c->slot_index);
    }
    if (c->fd >= 0) {
        close(c->fd);
    }
    memset(c, 0, sizeof(*c));
    c->fd = -1;
    c->slot_index = -1;
}

static int client_alloc(int fd) {
    for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
        if (!g_clients[i].active) {
            g_clients[i].active = 1;
            g_clients[i].fd = fd;
            g_clients[i].read_len = 0;
            g_clients[i].activity_at = time(NULL);
            g_clients[i].close_when_drained = 0;
            g_clients[i].bridge_mode = 0;
            g_clients[i].slot_index = i;
            return i;
        }
    }
    return -1;
}

void ipc_server_close_all(void) {
    for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
        if (g_clients[i].active) {
            client_reset(&g_clients[i]);
        }
    }
}

static void queue_response(client_slot_t *c, const char *data, size_t len, int close_after) {
    if (len > sizeof(c->write_buf)) {
        client_reset(c);
        return;
    }
    memcpy(c->write_buf, data, len);
    c->write_len = len;
    c->write_off = 0;
    c->close_when_drained = close_after;
}

static void bridge_try_queue_push(client_slot_t *c) {
    if (c->bridge_mode != 2 || c->write_len > 0) {
        return;
    }
    char push[512];
    int n = bridge_registry_connection_writable(c->slot_index, push, sizeof(push));
    if (n > 0) {
        queue_response(c, push, (size_t)n, 0);
    }
}

static void handle_complete_line(client_slot_t *c) {
    char line[IPC_MAX_LINE + 2];
    memcpy(line, c->read_buf, c->read_len);
    line[c->read_len] = '\0';

    char out[IPC_MAX_LINE + 512];
    ipc_request_t req;
    int close_after = 0;
    int n;

    if (c->bridge_mode == 2) {
        n = bridge_registry_dispatch_line(c->slot_index, line, c->read_len, out, sizeof(out));
        if (n < 0) {
            client_reset(c);
            return;
        }
        if (n > 0) {
            queue_response(c, out, (size_t)n, 0);
        } else {
            bridge_try_queue_push(c);
        }
        c->read_len = 0;
        c->activity_at = time(NULL);
        return;
    }

    if (ipc_parse_request_line(line, c->read_len, &req) != 0) {
        n = ipc_format_error(out, sizeof(out), IPC_VERSION, "", "invalid_json", "malformed json");
        close_after = 1;
    } else if (c->bridge_mode == 0 &&
               (req.is_bridge_hello || ipc_json_is_type(line, "hello"))) {
        int bridge_pid = 0;
        int64_t bridge_st = 0;
        ipc_json_param_int(line, "bridge_pid", &bridge_pid);
        ipc_json_param_int64(line, "bridge_starttime", &bridge_st);
        bridge_registry_activate_slot(c->slot_index, c->fd);
        bridge_registry_on_hello(c->slot_index, (pid_t)bridge_pid, bridge_st);
        c->bridge_mode = 2;
        n = snprintf(out, sizeof(out),
                     "{\"ipc_version\":1,\"ok\":true,\"result\":{\"accepted\":true}}\n");
        close_after = 0;
    } else {
        c->bridge_mode = 1;
        n = ipc_dispatch_client_request(&req, out, sizeof(out), &close_after);
        if (n < 0) {
            client_reset(c);
            return;
        }
    }
    if (n > 0) {
        queue_response(c, out, (size_t)n, close_after);
    } else if (close_after) {
        client_reset(c);
    }
    c->read_len = 0;
    c->activity_at = time(NULL);
}

static void client_consume_read(client_slot_t *c) {
    ssize_t nr =
        read(c->fd, c->read_buf + c->read_len, sizeof(c->read_buf) - c->read_len - 1);
    if (nr < 0) {
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            return;
        }
        client_reset(c);
        return;
    }
    if (nr == 0) {
        client_reset(c);
        return;
    }
    c->read_len += (size_t)nr;
    c->activity_at = time(NULL);

    for (;;) {
        char *nl = memchr(c->read_buf, '\n', c->read_len);
        if (nl == NULL) {
            if (c->read_len > IPC_MAX_LINE) {
                char out[512];
                int n = ipc_format_error(out, sizeof(out), IPC_VERSION, "", "message_too_large",
                                         "line exceeds 65536 bytes");
                queue_response(c, out, (size_t)n, 1);
                return;
            }
            return;
        }
        size_t line_len = (size_t)(nl - c->read_buf);
        if (line_len > IPC_MAX_LINE) {
            char out[512];
            int n = ipc_format_error(out, sizeof(out), IPC_VERSION, "", "message_too_large",
                                     "line exceeds 65536 bytes");
            queue_response(c, out, (size_t)n, 1);
            return;
        }
        size_t total = c->read_len;
        size_t rest = total - line_len - 1;
        c->read_len = line_len;
        handle_complete_line(c);
        if (!c->active) {
            return;
        }
        if (rest > 0) {
            memmove(c->read_buf, nl + 1, rest);
        }
        c->read_len = rest;
    }
}

static void client_drain_write(client_slot_t *c) {
    while (c->write_off < c->write_len) {
        ssize_t nw = write(c->fd, c->write_buf + c->write_off, c->write_len - c->write_off);
        if (nw < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK) {
                return;
            }
            client_reset(c);
            return;
        }
        c->write_off += (size_t)nw;
        c->activity_at = time(NULL);
    }
    c->write_len = 0;
    c->write_off = 0;
    if (c->close_when_drained) {
        client_reset(c);
        return;
    }
    bridge_try_queue_push(c);
}

static void accept_one(int listen_fd) {
    int fd = accept(listen_fd, NULL, NULL);
    if (fd < 0) {
        return;
    }
    if (set_nonblock(fd) != 0) {
        close(fd);
        return;
    }
    if (client_alloc(fd) < 0) {
        close(fd);
    }
}

static int bridges_pending_shutdown_push(void) {
    for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
        client_slot_t *c = &g_clients[i];
        if (!c->active || c->bridge_mode != 2) {
            continue;
        }
        if (c->write_len > c->write_off) {
            return 1;
        }
        char push[512];
        if (bridge_registry_connection_writable(c->slot_index, push, sizeof(push)) > 0) {
            return 1;
        }
    }
    return 0;
}

static void check_timeouts(void) {
    time_t now = time(NULL);
    for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
        client_slot_t *c = &g_clients[i];
        if (!c->active) {
            continue;
        }
        if (c->write_len > 0) {
            continue;
        }
        if (c->read_len > 0 && (now - c->activity_at) >= IPC_REQUEST_TIMEOUT_SEC) {
            char out[512];
            int n = ipc_format_error(out, sizeof(out), IPC_VERSION, "", "timeout",
                                     "request handling timed out");
            queue_response(c, out, (size_t)n, 1);
        }
    }
}

int ipc_server_run(int listen_fd, volatile const sig_atomic_t *stop) {
    if (set_nonblock(listen_fd) != 0) {
        return -1;
    }

    int shutdown_phase = 0;
    time_t shutdown_started = 0;

    for (;;) {
        if (*stop && !shutdown_phase) {
            bridge_registry_shutdown_all("manager_shutdown");
            provision_shutdown();
            stage1_refresh_shutdown();
            shutdown_phase = 1;
            shutdown_started = time(NULL);
        }
        if (shutdown_phase) {
            for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
                if (g_clients[i].active && g_clients[i].bridge_mode == 2) {
                    bridge_try_queue_push(&g_clients[i]);
                }
            }
            if (!bridges_pending_shutdown_push()) {
                int any_bridge = 0;
                for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
                    if (g_clients[i].active && g_clients[i].bridge_mode == 2) {
                        any_bridge = 1;
                    }
                }
                if (!any_bridge) {
                    break;
                }
            }
            if ((time(NULL) - shutdown_started) >= 30) {
                break;
            }
        } else if (*stop) {
            break;
        }

        struct pollfd pfds[IPC_MAX_CLIENTS + 1];
        int slot_index[IPC_MAX_CLIENTS + 1];
        int nfds = 0;
        slot_index[nfds] = -1;
        pfds[nfds].fd = listen_fd;
        pfds[nfds].events = POLLIN;
        nfds++;
        for (int i = 0; i < IPC_MAX_CLIENTS; i++) {
            if (!g_clients[i].active || g_clients[i].fd < 0) {
                continue;
            }
            short ev = 0;
            if (g_clients[i].write_len > g_clients[i].write_off) {
                ev |= POLLOUT;
            }
            if (g_clients[i].write_len == g_clients[i].write_off && !g_clients[i].close_when_drained) {
                ev |= POLLIN;
            }
            if (ev == 0) {
                if (g_clients[i].close_when_drained) {
                    client_reset(&g_clients[i]);
                }
                continue;
            }
            slot_index[nfds] = i;
            pfds[nfds].fd = g_clients[i].fd;
            pfds[nfds].events = ev;
            nfds++;
        }

        int pr = poll(pfds, (nfds_t)nfds, 500);
        if (pr < 0) {
            if (errno == EINTR) {
                continue;
            }
            return -1;
        }
        check_timeouts();
        stage1_refresh_tick();
        provision_tick();
        bridge_registry_tick();
        if (pr == 0) {
            continue;
        }
        for (int idx = 0; idx < nfds; idx++) {
            if (pfds[idx].revents == 0) {
                continue;
            }
            if (slot_index[idx] < 0) {
                if (pfds[idx].revents & POLLIN) {
                    accept_one(listen_fd);
                }
                continue;
            }
            int i = slot_index[idx];
            client_slot_t *c = &g_clients[i];
            if (!c->active) {
                continue;
            }
            if (pfds[idx].revents & (POLLERR | POLLHUP | POLLNVAL)) {
                client_reset(c);
                continue;
            }
            if (pfds[idx].revents & POLLOUT) {
                client_drain_write(c);
            }
            if (c->active && (pfds[idx].revents & POLLIN)) {
                client_consume_read(c);
            }
        }
    }
    ipc_server_close_all();
    return 0;
}