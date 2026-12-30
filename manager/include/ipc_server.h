#ifndef ANDROID_USB_SERIAL_IPC_SERVER_H
#define ANDROID_USB_SERIAL_IPC_SERVER_H

#include <signal.h>

/**
 * Run IPC event loop until *stop is set or fatal error.
 * Accepts clients on listen_fd (should be non-blocking).
 */
int ipc_server_run(int listen_fd, volatile const sig_atomic_t *stop);

/** Close all clients; call before removing socket on shutdown. */
void ipc_server_close_all(void);

#endif