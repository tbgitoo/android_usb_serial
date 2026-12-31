# Makefile - USBUART library + ptyserial (vendored from tbgitoo/Termux-serial-tty @ 2fad53d)
# A3 adjustment: BUILD-DIR is relative to this directory (not ~/usbuart-termux).

MAKEFLAGS += --no-builtin-rules
TARGET-DIR := bin
BUILD-DIR ?= build
BOLD:=$(shell tput bold 2>/dev/null)
NORM:=$(shell tput sgr0 2>/dev/null)

CC  := $(if $(V),,@)$(PREFIX)/bin/clang$(SUFFIX)
CXX := $(if $(V),,@)$(PREFIX)/bin/clang++$(SUFFIX)
LD  := $(if $(V),,@)$(PREFIX)/bin/clang++$(SUFFIX)

SRC-DIRS := src

INCLUDES := include

.PHONY: all clean ptyserial

all : $(TARGET-DIR)/libusbuart.so

OBJS :=																		\
  capi.o 																	\
  ch34x.o																	\
  core.o																	\
  ftdi.o																	\
  generic.o																	\
  pl2303.o																	\
  log.o																		\
  cdc_acm.o

CPPFLAGS += 																\
  $(addprefix -I,$(INCLUDES)) -Iexamples									\
  $(shell pkg-config --cflags libusb-1.0)                                   \
  $(addprefix -D,$(CXX-DEFS))												\
  $(if $(V),-v,)															\
  -Wall -Wextra -fPIC -O0 -std=c++1y

CFLAGS += 																	\
  $(addprefix -I,$(INCLUDES))												\
  $(shell pkg-config --cflags libusb-1.0)                                   \
  $(addprefix -D,$(CXX-DEFS))												\
  $(if $(V),-v,)															\
  -Wall -fPIC -O0

LDFLAGS += -s

vpath %.cpp $(subst $(eval) ,:,$(SRC-DIRS))
vpath %.c   $(subst $(eval) ,:,$(SRC-DIRS))

$(BUILD-DIR)/%.o: %.c | $(BUILD-DIR)
	@echo "     $(BOLD)cc$(NORM)" $(notdir $<)
	$(CC) $(CFLAGS) -c -o $@ $<

$(BUILD-DIR)/%.o: %.cpp | $(BUILD-DIR)
	@echo "    $(BOLD)c++$(NORM)" $(notdir $<)
	$(CXX) $(CPPFLAGS) -c -o $@ $<

$(TARGET-DIR)/libusbuart.so: $(addprefix $(BUILD-DIR)/,$(OBJS)) | $(TARGET-DIR)
	@echo "    $(BOLD)ld$(NORM) " $(notdir $@)
	$(LD) $(LDFLAGS) -shared -o $@ $^

$(BUILD-DIR) $(TARGET-DIR)::
	@mkdir -p $@

clean:
	@rm -f $(BUILD-DIR)/*.o examples/*.o ptyserial $(TARGET-DIR)/*.so
	@rm -f examples/manager_ipc.o

vpath %.cpp examples

examples/%.o: %.cpp
	@echo "    $(BOLD)c++$(NORM)" $(notdir $<)
	$(CXX) $(CPPFLAGS) -c -o $@ $<

examples/manager_ipc.o: examples/manager_ipc.c examples/manager_ipc.h
	@echo "     $(BOLD)cc$(NORM)" manager_ipc.c
	$(CC) $(CFLAGS) -c -o $@ examples/manager_ipc.c

ptyserial: examples/ptyserial.o examples/manager_ipc.o $(TARGET-DIR)/libusbuart.so
	@echo "    $(BOLD)ld$(NORM) " $(notdir $@)
	$(LD) $(LDFLAGS) -o $@ examples/ptyserial.o examples/manager_ipc.o -L./bin -lusbuart -lusb-1.0 $(shell pkg-config --libs libusb-1.0)