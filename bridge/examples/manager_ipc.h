#ifndef ANDROID_USB_SERIAL_MANAGER_IPC_H
#define ANDROID_USB_SERIAL_MANAGER_IPC_H

#include <sys/types.h>

int manager_ipc_available(void);
int manager_ipc_session_start(pid_t bridge_pid);
int manager_ipc_register_bridge(int fd, const char *usb_path, const char *pty_path, const char *vid,
                                const char *pid, pid_t bridge_pid);
int manager_ipc_bridge_ready(int fd);
void manager_ipc_goodbye(int fd, const char *reason);
const char *manager_ipc_registration_id(void);
/** Non-blocking read; returns 1 if SHUTDOWN_BRIDGE event seen. */
int manager_ipc_poll_shutdown(int fd);

#endif