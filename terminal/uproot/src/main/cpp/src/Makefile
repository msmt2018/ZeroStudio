# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

ifeq ($(origin CC),default)
    CC := clang
endif
ifeq ($(origin LD),default)
    LD := lld
endif

HOST_ARCH := $(shell uname -m)
ifeq ($(HOST_ARCH),arm64)
    HOST_ARCH := aarch64
else ifeq ($(HOST_ARCH),amd64)
    HOST_ARCH := x86_64
else ifeq ($(HOST_ARCH),armv8l)
    HOST_ARCH := armv7l
endif

ARCH    ?= $(HOST_ARCH)
TARGET  := ../uproot
C_SRCS  := util.c elf_loader.c vfs_cache.c vfs.c vmount.c vproc.c vdrm.c vshm.c vnet.c seccomp_bpf.c seccomp_chain.c sigsys.c ovl_diff.c main.c

ifeq ($(ARCH),aarch64)
    START_SRC   := start.S
    ARCH_S_SRCS := svc_bridge.S
    ARCH_C_SRCS := svc_patch.c
    LINKER_SCR  := link.ld
    ARCH_CFLAGS := -mgeneral-regs-only -ffixed-x28
    ARCH_ASFLAGS:=
    ARCH_LDFLAGS:=
    ifneq ($(HOST_ARCH),aarch64)
        ARCH_CFLAGS  += --target=aarch64-unknown-linux-gnu
        ARCH_ASFLAGS += --target=aarch64-unknown-linux-gnu
        ARCH_LDFLAGS += --target=aarch64-unknown-linux-gnu
    endif
else ifeq ($(ARCH),x86_64)
    START_SRC   := start_x86_64.S
    ARCH_S_SRCS :=
    ARCH_C_SRCS :=
    LINKER_SCR  := link_x86_64.ld
    ARCH_CFLAGS := --target=x86_64-unknown-linux-gnu -mcmodel=large
    ARCH_ASFLAGS:= --target=x86_64-unknown-linux-gnu
    ARCH_LDFLAGS:= --target=x86_64-unknown-linux-gnu
else ifeq ($(ARCH),armv7l)
    START_SRC   := start_armv7.S
    ARCH_S_SRCS :=
    ARCH_C_SRCS :=
    LINKER_SCR  := link_armv7.ld
    ARCH_CFLAGS := --target=armv7a-unknown-linux-gnueabihf -marm -mfloat-abi=soft
    ARCH_ASFLAGS:= --target=armv7a-unknown-linux-gnueabihf -marm
    ARCH_LDFLAGS:= --target=armv7a-unknown-linux-gnueabihf
else
    $(error Unsupported ARCH=$(ARCH); expected aarch64, x86_64, or armv7l)
endif

ALL_S_SRCS := $(START_SRC) $(ARCH_S_SRCS)
ALL_C_SRCS := $(C_SRCS) $(ARCH_C_SRCS)
SRCS       := $(ALL_S_SRCS) $(ALL_C_SRCS)
OBJS       := $(patsubst %.S,%.o,$(patsubst %.c,%.o,$(SRCS)))

CFLAGS  := -O2 -Wall -Wextra -Wno-unused-parameter \
           -nostdlib -ffreestanding -fno-pie -fno-stack-protector \
           -fno-asynchronous-unwind-tables -fno-unwind-tables \
           -fno-builtin -fomit-frame-pointer $(ARCH_CFLAGS)
ASFLAGS := -nostdlib -fno-pie $(ARCH_ASFLAGS)
LDFLAGS := -nostdlib -static -fno-pie -fuse-ld=$(LD) \
           -Wl,--build-id=none -Wl,-z,max-page-size=0x10000 \
           -T $(LINKER_SCR) $(ARCH_LDFLAGS)

PREBUILT_ARCHS := aarch64 x86_64 armv7l

.PHONY: all clean prebuilt

all: $(TARGET)

%.o: %.c ulexec.h
	$(CC) $(CFLAGS) -c $< -o $@

%.o: %.S ulexec.h
	$(CC) $(ASFLAGS) -c $< -o $@

$(TARGET): $(OBJS) $(LINKER_SCR)
	$(CC) $(LDFLAGS) $(OBJS) -o $@

prebuilt:
	@for a in $(PREBUILT_ARCHS); do \
		echo "=== Building ../prebuilt/$$a/uproot ==="; \
		mkdir -p "../prebuilt/$$a" "build/$$a"; \
		$(MAKE) --no-print-directory ARCH="$$a" \
			TARGET="../prebuilt/$$a/uproot" \
			_prebuilt_one || exit 1; \
	done
	@rm -rf build

_prebuilt_one:
	@mkdir -p "$(dir $(TARGET))" "build/$(ARCH)"
	@for f in $(ALL_S_SRCS); do \
		$(CC) $(ASFLAGS) -c "$$f" -o "build/$(ARCH)/$${f%.S}.o" || exit 1; \
	done
	@for f in $(ALL_C_SRCS); do \
		$(CC) $(CFLAGS) -c "$$f" -o "build/$(ARCH)/$${f%.c}.o" || exit 1; \
	done
	$(CC) $(LDFLAGS) -Wl,--strip-all $(patsubst %.S,build/$(ARCH)/%.o,$(ALL_S_SRCS)) $(patsubst %.c,build/$(ARCH)/%.o,$(ALL_C_SRCS)) -o $(TARGET)
	@chmod 0755 $(TARGET)

clean:
	rm -rf *.o $(TARGET) build
