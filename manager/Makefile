MAKEFLAGS += --no-builtin-rules

BUILD-DIR ?= build
TARGET-DIR := bin
INCLUDES := include

CC := clang

MANAGER := $(TARGET-DIR)/android_usb_serial_manager
TEST_A6A := $(TARGET-DIR)/manager_a6a_test
TEST_A6B := $(TARGET-DIR)/manager_a6b_test

RUNTIME_OBJS := $(BUILD-DIR)/runtime_paths.o
IPC_OBJS := $(BUILD-DIR)/ipc_v1.o $(BUILD-DIR)/ipc_server.o
MANAGER_OBJS := $(BUILD-DIR)/main.o $(RUNTIME_OBJS) $(IPC_OBJS)
TEST_COMMON_OBJ := $(BUILD-DIR)/test_common.o

CPPFLAGS += $(addprefix -I,$(INCLUDES)) -Wall -Wextra -O0 -g -std=gnu11

.PHONY: all clean test test-a6a test-a6b

all: $(MANAGER) $(TEST_A6A) $(TEST_A6B)

$(TARGET-DIR) $(BUILD-DIR):
	mkdir -p $@

$(BUILD-DIR)/runtime_paths.o: src/runtime_paths.c include/manager_runtime.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/runtime_paths.c

$(BUILD-DIR)/ipc_v1.o: src/ipc_v1.c include/ipc_v1.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/ipc_v1.c

$(BUILD-DIR)/ipc_server.o: src/ipc_server.c include/ipc_server.h include/ipc_v1.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/ipc_server.c

$(BUILD-DIR)/main.o: src/main.c include/manager_runtime.h include/ipc_server.h include/ipc_v1.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/main.c

$(MANAGER): $(MANAGER_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(MANAGER_OBJS)

$(BUILD-DIR)/a6a_integration_test.o: tests/a6a_integration_test.c include/manager_runtime.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a6a_integration_test.c

$(TEST_A6A): $(BUILD-DIR)/a6a_integration_test.o $(RUNTIME_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a6a_integration_test.o $(RUNTIME_OBJS)

$(BUILD-DIR)/test_common.o: tests/test_common.c tests/test_common.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/test_common.c

$(BUILD-DIR)/a6b_ipc_test.o: tests/a6b_ipc_test.c tests/test_common.h include/ipc_v1.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a6b_ipc_test.c

$(TEST_A6B): $(BUILD-DIR)/a6b_ipc_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a6b_ipc_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS)

test: $(TEST_A6A) $(TEST_A6B)
	./$(TEST_A6A)
	./$(TEST_A6B)

test-a6a: $(TEST_A6A)
	./$(TEST_A6A)

test-a6b: $(TEST_A6B)
	./$(TEST_A6B)

clean:
	rm -rf $(BUILD-DIR) $(TARGET-DIR)