MAKEFLAGS += --no-builtin-rules

BUILD-DIR ?= build
TARGET-DIR := bin
SRC-DIRS := src
INCLUDES := include

CC := clang

MANAGER := $(TARGET-DIR)/android_usb_serial_manager
TEST_BIN := $(TARGET-DIR)/manager_a6a_test

RUNTIME_OBJS := $(BUILD-DIR)/runtime_paths.o

CPPFLAGS += $(addprefix -I,$(INCLUDES)) -Wall -Wextra -O0 -g -std=c11

.PHONY: all clean test

all: $(MANAGER) $(TEST_BIN)

$(TARGET-DIR):
	mkdir -p $(TARGET-DIR)

$(BUILD-DIR):
	mkdir -p $(BUILD-DIR)

$(BUILD-DIR)/runtime_paths.o: src/runtime_paths.c include/manager_runtime.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/runtime_paths.c

$(BUILD-DIR)/main.o: src/main.c include/manager_runtime.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ src/main.c

$(MANAGER): $(BUILD-DIR)/main.o $(RUNTIME_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/main.o $(RUNTIME_OBJS)

$(BUILD-DIR)/a6a_integration_test.o: tests/a6a_integration_test.c include/manager_runtime.h | $(BUILD-DIR)
	$(CC) $(CPPFLAGS) -c -o $@ tests/a6a_integration_test.c

$(TEST_BIN): $(BUILD-DIR)/a6a_integration_test.o $(RUNTIME_OBJS) | $(TARGET-DIR)
	$(CC) -o $@ $(BUILD-DIR)/a6a_integration_test.o $(RUNTIME_OBJS)

test: $(TEST_BIN)
	./$(TEST_BIN)

clean:
	rm -rf $(BUILD-DIR) $(TARGET-DIR)