MAKEFLAGS += --no-builtin-rules

BUILD-DIR ?= build
TARGET-DIR := bin
INCLUDES := include

CC := clang

MANAGER := $(TARGET-DIR)/android_usb_serial_manager
TEST_A6A := $(TARGET-DIR)/manager_a6a_test
TEST_A6B := $(TARGET-DIR)/manager_a6b_test
TEST_A6C := $(TARGET-DIR)/manager_a6c_test
TEST_A7 := $(TARGET-DIR)/manager_a7_test
TEST_A7I5 := $(TARGET-DIR)/manager_a7i5_test
TEST_A8 := $(TARGET-DIR)/manager_a8_test
TEST_G1R := $(TARGET-DIR)/manager_g1r_test
MOCK_G1R_BRIDGE := $(TARGET-DIR)/mock_g1r_bridge

STAGE1_OBJS := $(BUILD-DIR)/usb_enumeration.o $(BUILD-DIR)/cdc_acm_classifier.o \
	$(BUILD-DIR)/device_state.o $(BUILD-DIR)/stage1_refresh.o $(BUILD-DIR)/provision.o \
	$(BUILD-DIR)/bridge_registry.o $(BUILD-DIR)/ipc_json.o
RUNTIME_OBJS := $(BUILD-DIR)/runtime_paths.o
IPC_OBJS := $(BUILD-DIR)/ipc_v1.o $(BUILD-DIR)/ipc_server.o
MANAGER_OBJS := $(BUILD-DIR)/main.o $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS)
TEST_COMMON_OBJ := $(BUILD-DIR)/test_common.o

CPPFLAGS += $(addprefix -I,$(INCLUDES)) -Wall -Wextra -O0 -g -std=gnu11

REPO_ROOT := $(abspath ..)
REPO_FIXTURES := $(REPO_ROOT)/tests/fixtures/usb_enumeration
export ANDROID_USB_SERIAL_FIXTURE_DIR := $(REPO_FIXTURES)

.PHONY: all clean test test-a6a test-a6b test-a6c test-a7 test-a8 test-g1r fixtures

all: $(MANAGER) $(TEST_A6A) $(TEST_A6B) $(TEST_A6C) $(TEST_A7) $(TEST_A7I5) $(TEST_A8) $(TEST_G1R) $(MOCK_G1R_BRIDGE)

$(TARGET-DIR) $(BUILD-DIR):
	mkdir -p $@

$(BUILD-DIR)/runtime_paths.o: src/runtime_paths.c include/manager_runtime.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/runtime_paths.c

$(BUILD-DIR)/usb_enumeration.o: src/usb_enumeration.c include/usb_enumeration.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/usb_enumeration.c

$(BUILD-DIR)/cdc_acm_classifier.o: src/cdc_acm_classifier.c include/cdc_acm_classifier.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/cdc_acm_classifier.c

$(BUILD-DIR)/device_state.o: src/device_state.c include/device_state.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/device_state.c

$(BUILD-DIR)/stage1_refresh.o: src/stage1_refresh.c include/stage1_refresh.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/stage1_refresh.c

$(BUILD-DIR)/provision.o: src/provision.c include/provision.h include/device_state.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/provision.c

$(BUILD-DIR)/bridge_registry.o: src/bridge_registry.c include/bridge_registry.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/bridge_registry.c

$(BUILD-DIR)/ipc_json.o: src/ipc_json.c include/ipc_json.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/ipc_json.c

$(BUILD-DIR)/ipc_v1.o: src/ipc_v1.c include/ipc_v1.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/ipc_v1.c

$(BUILD-DIR)/ipc_server.o: src/ipc_server.c include/ipc_server.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/ipc_server.c

$(BUILD-DIR)/main.o: src/main.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/main.c

$(MANAGER): $(MANAGER_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(MANAGER_OBJS)

$(BUILD-DIR)/a6a_integration_test.o: tests/a6a_integration_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a6a_integration_test.c

$(TEST_A6A): $(BUILD-DIR)/a6a_integration_test.o $(RUNTIME_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a6a_integration_test.o $(RUNTIME_OBJS)

$(BUILD-DIR)/test_common.o: tests/test_common.c tests/test_common.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/test_common.c

$(BUILD-DIR)/a6b_ipc_test.o: tests/a6b_ipc_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a6b_ipc_test.c

$(TEST_A6B): $(BUILD-DIR)/a6b_ipc_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a6b_ipc_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS)

$(BUILD-DIR)/a6c_stage1_test.o: tests/a6c_stage1_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a6c_stage1_test.c

$(TEST_A6C): $(BUILD-DIR)/a6c_stage1_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a6c_stage1_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS)

$(BUILD-DIR)/a7_provision_test.o: tests/a7_provision_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a7_provision_test.c

$(TEST_A7): $(BUILD-DIR)/a7_provision_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a7_provision_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS)

$(BUILD-DIR)/a7i5_targeted_provision_test.o: tests/a7i5_targeted_provision_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a7i5_targeted_provision_test.c

$(TEST_A7I5): $(BUILD-DIR)/a7i5_targeted_provision_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a7i5_targeted_provision_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS)

$(BUILD-DIR)/a8_bridge_test.o: tests/a8_bridge_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a8_bridge_test.c

$(TEST_A8): $(BUILD-DIR)/a8_bridge_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a8_bridge_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS)

$(BUILD-DIR)/mock_g1r_bridge.o: tests/mock_g1r_bridge.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/mock_g1r_bridge.c

$(MOCK_G1R_BRIDGE): $(BUILD-DIR)/mock_g1r_bridge.o | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/mock_g1r_bridge.o

$(BUILD-DIR)/g1r_lifecycle_test.o: tests/g1r_lifecycle_test.c | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/g1r_lifecycle_test.c

$(TEST_G1R): $(BUILD-DIR)/g1r_lifecycle_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/g1r_lifecycle_test.o $(TEST_COMMON_OBJ) $(RUNTIME_OBJS) $(IPC_OBJS) $(STAGE1_OBJS)

test: $(TEST_A6A) $(TEST_A6B) $(TEST_A6C) $(TEST_A7) $(TEST_A7I5) $(TEST_A8) $(TEST_G1R) $(MOCK_G1R_BRIDGE)
	chmod +x tests/mock_serialusb_empty.sh tests/mock_serialusb_cpx.sh tests/mock_provision_launcher.sh 2>/dev/null || true
	./$(TEST_A6A)
	./$(TEST_A6B)
	./$(TEST_A6C)
	./$(TEST_A7)
	./$(TEST_A7I5)
	./$(TEST_A8)
	./$(TEST_G1R)

test-a6a: $(TEST_A6A)
	./$(TEST_A6A)

test-a6b: $(TEST_A6B)
	./$(TEST_A6B)

test-a6c: $(TEST_A6C)
	./$(TEST_A6C)

test-a7: $(TEST_A7)
	./$(TEST_A7)

test-a8: $(TEST_A8)
	./$(TEST_A8)

test-g1r: $(TEST_G1R) $(MOCK_G1R_BRIDGE)
	./$(TEST_G1R)

clean:
	rm -rf $(BUILD-DIR) $(TARGET-DIR)