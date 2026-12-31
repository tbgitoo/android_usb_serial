#ifndef MANAGER_TEST_COMMON_H
#define MANAGER_TEST_COMMON_H

#include <sys/types.h>

extern char g_run_dir[4096];
extern int g_failures;

void test_fail(const char *name, const char *detail);
void test_pass(const char *name);
int test_prepare_run_dir(void);
int test_path_join(char *buf, size_t n, const char *name);
pid_t test_spawn_manager(void);
int test_wait_manager_ready(pid_t pid, int timeout_ms);
int test_connect_sock(void);
void test_stop_manager_graceful(pid_t pid);
void test_set_manager_bin_from_argv(const char *argv0);
void test_resolve_fixture_dir(char *buf, size_t buflen);

#endif