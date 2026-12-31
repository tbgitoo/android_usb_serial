#ifndef ANDROID_USB_SERIAL_IPC_JSON_H
#define ANDROID_USB_SERIAL_IPC_JSON_H

#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>

int ipc_json_param_string(const char *line, const char *key, char *out, size_t outlen);
int ipc_json_param_int(const char *line, const char *key, int *out);
int ipc_json_param_int64(const char *line, const char *key, int64_t *out);
int ipc_json_is_type(const char *line, const char *type);
int ipc_json_has_method(const char *line, const char *method);

void ipc_generate_uuid(char *out, size_t outlen);

int64_t ipc_linux_proc_starttime(pid_t pid);

/** Send signal only if /proc starttime matches. Returns 0 sent, -1 identity rejected (no signal), -2 no such process. */
int ipc_linux_signal_if_identity(pid_t pid, int64_t starttime, int sig);

#endif