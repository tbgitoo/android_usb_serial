#ifndef ANDROID_USB_SERIAL_MANAGER_RUNTIME_H
#define ANDROID_USB_SERIAL_MANAGER_RUNTIME_H

#include <stddef.h>

#define MANAGER_LOCK_NAME "manager.lock"
#define MANAGER_PID_NAME "manager.pid"
#define MANAGER_SOCK_NAME "manager.sock"

/** Default relative to $HOME when env override unset. */
#define MANAGER_DEFAULT_RUN_REL ".android_usb_serial/run"
#define MANAGER_DEFAULT_STATE_REL ".android_usb_serial/state"

/**
 * Resolve run directory: ANDROID_USB_SERIAL_RUN_DIR or $HOME/MANAGER_DEFAULT_RUN_REL.
 * Returns 0 on success; writes truncated path into buf.
 */
int manager_resolve_run_dir(char *buf, size_t buflen);

/** ANDROID_USB_SERIAL_STATE_DIR or $HOME/.android_usb_serial/state */
int manager_resolve_state_dir(char *buf, size_t buflen);

/**
 * Ensure run_dir exists with mode 0700.
 */
int manager_ensure_run_dir(const char *run_dir);

/**
 * Try exclusive flock on manager.lock (creates file). *lock_fd set on success.
 * Returns 0 if this process is the singleton; 1 if another manager holds lock;
 * -1 on error.
 */
int manager_acquire_singleton_lock(const char *run_dir, int *lock_fd);

/**
 * Write current pid to manager.pid atomically (temp + rename).
 */
int manager_write_pid_file(const char *run_dir);

/**
 * Remove manager.pid and manager.sock if present (graceful shutdown).
 * Does not remove manager.lock (released by closing lock_fd).
 */
int manager_cleanup_runtime_files(const char *run_dir);

/**
 * Remove stale manager.sock after lock acquired (not if lock not held).
 */
int manager_remove_stale_socket(const char *run_dir);

/**
 * Create listening Unix stream socket at manager.sock. Returns listen fd or -1.
 */
int manager_listen_socket(const char *run_dir);

/**
 * Accept one client connection (blocking). Returns client fd or -1.
 */
int manager_accept_client(int listen_fd);

#endif