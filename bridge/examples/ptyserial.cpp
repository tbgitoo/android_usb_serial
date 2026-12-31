/*
 *  @file ptyserial.cpp
 *  This example attaches a pseudo-tty to a given USB-UART device
 */
/* This file is part of USBUART Library. http://hutorny.in.ua/projects/usbuart
 *
 * Copyright (C) 2016 Eugene Hutorny <eugene@hutorny.in.ua>
 *
 * The USBUART Library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public License v2
 * as published by the Free Software Foundation;
 *
 * The USBUART Library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with the USBUART Library; if not, see
 * <http://www.gnu.org/licenses/gpl-2.0.html>.
 */

#include "usbuart.h"
#include <chrono>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <iostream>
#include <pty.h>
#include <signal.h>
#include <stdlib.h>
#include <string>
#include <cerrno>
#include <sys/wait.h>
#include <unistd.h>

extern "C" {
#include "manager_ipc.h"
}

static bool terminated = false;

static void doexit(int signal) { terminated = true; }

void show_err(int err) { fprintf(stderr, "err(%d)==%s\n", err, strerror(err)); }
using namespace usbuart;
using namespace std::chrono;

static inline bool is_good(int status) noexcept {
  return status == status_t::alles_gute;
}

static inline bool is_usable(int status) noexcept {
  return status == (status_t::usb_dev_ok | status_t::read_pipe_ok) ||
         status == (status_t::usb_dev_ok | status_t::write_pipe_ok) ||
         status == status_t::alles_gute;
}

int main(int argc, char **argv) {
  channel chnl = bad_channel;
  int master = -1;

  if (argc < 2) {
    fprintf(stderr,
            "Usage: termux-usb -e '%s  <command> [command arguments]' <usb "
            "device address>\n",
            argv[0]);
    return -1;
  }
  const char *usb_fd_arg_str = argv[argc - 1];
  int usb_dev_fd = -1;
  try {
    usb_dev_fd = std::stoi(usb_fd_arg_str);
  } catch (const std::invalid_argument &ia) {
    fprintf(stderr,
            "Error: Invalid USB file descriptor argument %s. Not a number.\n",
            usb_fd_arg_str);
    return EXIT_FAILURE;
  } catch (const std::out_of_range &oor) {
    fprintf(stderr, "Error: USB file descriptor argument %s out of range.\n",
            usb_fd_arg_str);
    return EXIT_FAILURE;
  }

  if (usb_dev_fd < 0) {
    fprintf(stderr,
            "Error: Invalid USB file descriptor value parsed: %d (must be "
            "non-negative).\n",
            usb_dev_fd);
    return EXIT_FAILURE;
  }

  char ptyname[256];
  pid_t pid = forkpty(&master, ptyname, NULL, NULL);
  if (pid < 0) {
    perror("Could not create pty");
    return EXIT_FAILURE;
  }
  if (pid == 0) {
    // child process
    close(master);
    if (argc > 2) {
      argv[argc - 1] = NULL;
      execvp(argv[1], const_cast<char *const *>(argv + 1));
    }
    wait(NULL);
    exit(0);
  }
  // Termux path: argc == 2 (ptyserial + USB fd). Child exits immediately; reap
  // before USB work so SIGCHLD does not set terminated and no zombie persists.
  if (argc <= 2) {
    int child_status = 0;
    pid_t w;
    while ((w = waitpid(pid, &child_status, 0)) == -1) {
      if (errno == EINTR)
        continue;
      perror("waitpid forkpty child");
      kill(pid, SIGKILL);
      (void)waitpid(pid, NULL, 0);
      return EXIT_FAILURE;
    }
    if (w != pid) {
      fprintf(stderr, "waitpid forkpty child: unexpected pid %d\n", (int)w);
      return EXIT_FAILURE;
    }
    pid = -1;
  }
  // Parent process (ptyname is the PTY slave path from forkpty)
  fprintf(stderr, "PTY_SLAVE=%s\n", ptyname);

  int manager_fd = -1;
  const char *usb_path_env = getenv("ANDROID_USB_SERIAL_USB_PATH");
  const char *vid_env = getenv("ANDROID_USB_SERIAL_USB_VID");
  const char *pid_env = getenv("ANDROID_USB_SERIAL_USB_PID");
  if (manager_ipc_available() && usb_path_env != NULL && usb_path_env[0] != '\0') {
    manager_fd = manager_ipc_session_start(getpid());
    if (manager_fd >= 0) {
      const char *vid = (vid_env != NULL && vid_env[0] != '\0') ? vid_env : "0x0000";
      const char *pid_hex = (pid_env != NULL && pid_env[0] != '\0') ? pid_env : "0x0000";
      if (manager_ipc_register_bridge(manager_fd, usb_path_env, ptyname, vid, pid_hex,
                                      getpid()) != 0) {
        fprintf(stderr, "manager_ipc_register_bridge failed\n");
        close(manager_fd);
        manager_fd = -1;
      }
    }
  }
  int slave_fd = open(ptyname, O_RDWR | O_NOCTTY);
  if (slave_fd < 0) {
    perror("open slave pty");
    if (pid > 0) {
      kill(pid, SIGKILL);
      (void)waitpid(pid, NULL, 0);
    }
    return EXIT_FAILURE;
  }
  chnl.fd_read = master;
  chnl.fd_write = master;

  context::setloglevel(loglevel_t::info);

  context ctx;
  int res, status = 0;
  res = ctx.attach(usb_dev_fd, 0, chnl, _115200_8N1r);
  // close(slave_fd);
  if (res) {
    fprintf(stderr, "Error %d attaching fd %x\n", -res, usb_dev_fd);
    if (manager_fd >= 0) {
      manager_ipc_goodbye(manager_fd, "usb_attach_failed");
      manager_fd = -1;
    }
    if (pid > 0) {
      kill(pid, SIGKILL);
      (void)waitpid(pid, NULL, 0);
    }
    return -res;
  }

  if (manager_fd >= 0 && manager_ipc_bridge_ready(manager_fd) != 0) {
    fprintf(stderr, "manager_ipc_bridge_ready failed\n");
  }

  signal(SIGINT, doexit);
  signal(SIGQUIT, doexit);
  signal(SIGCHLD, doexit);

  int count_down = 10;
  int timeout = 0;

  while (!terminated && (res = ctx.loop(timeout)) >= -error_t::no_channel) {
    if (manager_fd >= 0 && manager_ipc_poll_shutdown(manager_fd)) {
      terminated = true;
      break;
    }
    if (!is_usable(status = ctx.status(chnl)))
      break;
    if (res == -error_t::no_channel || !is_good(status)) {
      timeout = 100;
      fprintf(stderr, "Channel error:%d. Status=%d.\n", res, status);
      if (--count_down <= 0)
        break;
    }
  }
  signal(SIGINT, SIG_DFL);
  signal(SIGQUIT, SIG_DFL);
  signal(SIGCHLD, SIG_DFL);
  if (pid > 0) {
    kill(pid, SIGTERM);
    (void)waitpid(pid, NULL, 0);
  }
  close(slave_fd);

  if (manager_fd >= 0) {
    manager_ipc_goodbye(manager_fd, "shutdown");
    manager_fd = -1;
  }

  fprintf(stderr, "USB status %d res %d\n", status, res);
  ctx.close(chnl);
  res = ctx.loop(1000);
  if (res < -error_t::no_channel) {
    fprintf(stderr, "Terminated with error %d\n", -res);
  } else
    res = 0;

  close(master);

  return res;
}
