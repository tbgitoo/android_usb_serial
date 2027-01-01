#ifndef ANDROID_USB_SERIAL_PROVISION_H
#define ANDROID_USB_SERIAL_PROVISION_H

#include <stddef.h>

/** A2 authorization dialog / pending window (seconds). */
#define PROVISION_AUTH_TIMEOUT_SEC 120
/** A2 bridge_starting without REGISTER_BRIDGE (A7 partial). */
#define PROVISION_BRIDGE_STARTING_TIMEOUT_SEC 180
/** Max time LIST_PORTS may stay provision-armed waiting for stage1 / replug (seconds). */
#define PROVISION_BATCH_ARM_TIMEOUT_SEC 130

void provision_init(const char *state_dir);

/** Resolve termux-usb, ptyserial, bridge bin dir from environment. */
void provision_configure_paths(void);

/**
 * Enqueue async provision for CDC-ACM candidates (LIST_PORTS provision=true).
 * Returns immediately; work in provision_tick().
 * If target_usb_path is non-empty, only that path is considered (I5-G1).
 */
void provision_request_batch(const char *provision_batch);
void provision_request_batch_target(const char *provision_batch, const char *target_usb_path);

/** 0 if LIST_PORTS provision:true may target usb_path; else sets *error_code (static literal). */
int provision_precheck_target(const char *usb_path, const char **error_code);

void provision_tick(void);

/** Stop new launches; kill manager-owned launcher process groups. */
void provision_shutdown(void);

/** Kill manager-owned launcher for usb_path (disconnect / shutdown). */
void provision_kill_launcher_for_path(const char *usb_path);

/** User disconnect: stop bridge + launcher; return device to {@code candidate} when still plugged. */
void provision_disconnect_usb_path(const char *usb_path);

int provision_active_launchers(void);

/** Test hook: path to executable replacing termux-usb (receives usb_path as argv[1]). */
void provision_set_launcher_override(const char *path);

#endif