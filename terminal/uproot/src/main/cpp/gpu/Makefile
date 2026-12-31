# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Out-of-process GPU Sidecar build (Phase 6 Tahap 1-2 + Phase 6.5).
# Strictly separated from freestanding zero-libc core src/.
#
# Third-Party API Headers & Optional Runtime Dependencies (NONE bundled/statically linked):
#   Build-time headers:
#     - Khronos EGL / GLES2 / GLES3 headers (<EGL/*>, <GLES2/*>, <GLES3/*>)  [Apache-2.0 / MIT]
#     - Khronos Vulkan headers (<vulkan/vulkan_core.h>, <vulkan/vk_icd.h>)   [Apache-2.0]
#     - Standard POSIX / Linux kernel UAPI headers                           [Linux-syscall-note]
#   Runtime dlopen() libraries (loaded dynamically from host/guest OS if present):
#     - Host Android NDK: libEGL, libGLESv3/v2, libvulkan, libandroid, libmediandk [Apache-2.0 NDK ABI]
#     - Host optional VDRM (--gpu=drm/--gpu=venus): libvirglrenderer, libepoxy     [MIT]
#     - Guest WSI: libxcb, libxcb-shm, libxcb-dri3, libX11, libwayland-client      [MIT]
#     - Guest ICD loaders (caller): libglvnd (EGL), Vulkan-Loader, libva (VA-API)  [MIT / Apache-2.0]
#     - Optional native SoC bypass (--gpu=turnip/panvk): user-installed Mesa ICDs  [MIT]

HOST_CC  ?= cc
TEST_CC  ?= cc
BIONIC_CC ?= clang
GUEST_CC ?= gcc
MUSL_CC  ?= musl-gcc
CFLAGS   := -std=c11 -O2 -Wall -Wextra -Werror
GFLAGS   := -std=gnu11 -O2 -Wall -Wextra -Werror -fPIC -fvisibility=hidden -shared

PREFIX     ?= /data/data/com.termux/files/usr
UPROOT     ?= ../uproot
ROOTFS     ?= $(PREFIX)/var/lib/proot-distro/containers/debian/rootfs
MUSL_ROOTFS ?=

# Refuse to silently build Android Bionic binaries under Linux glibc ICD names when
# ROOTFS/UPROOT is unavailable on Termux (where GUEST_CC=gcc is Clang targeting Bionic).
CHECK_GLIBC_CC = if $(GUEST_CC) -dM -E -x c /dev/null 2>/dev/null | grep -q '^[^ ]* __ANDROID__ '; then \
  echo "ERROR: ROOTFS='$(ROOTFS)' not found (or UPROOT='$(UPROOT)' not executable) and GUEST_CC='$(GUEST_CC)' targets Android Bionic (__ANDROID__), not Linux glibc." >&2; \
  echo "       Pass ROOTFS=<glibc-rootfs> UPROOT=<uproot-bin> for glibc guest ICDs, or run 'make -C gpu bionic' for Termux Bionic ICDs." >&2; \
  exit 1; \
fi

.PHONY: all host guest guest-musl guest-bionic vk vk-musl vk-bionic mc mc-musl mc-bionic vaapi vaapi-musl vaapi-bionic bionic test codegen bcn-shaders install install-bionic clean

all: host guest vk mc vaapi

# Standalone Termux Native Bionic guest ICDs (compiled with the Android NDK BIONIC_CC).
bionic: guest-bionic vk-bionic mc-bionic vaapi-bionic

codegen:
	python3 codegen/gen_gles.py

bcn-shaders:
	python3 codegen/gen_bcn_shaders.py

host: uproot-gpud

uproot-gpud: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/gles_opcodes_gen.h \
             common/vk_proto.h common/vdrm_proto.h common/mc_proto.h common/uproot_gpu_ring.c \
             host/uproot_gpud.h host/uproot_gpud.c host/gles_host_exec.c host/gles_host_gen.inc \
             host/vk_host_exec.c host/vk_bcn_emu.h host/vk_bcn_emu.c host/vk_bcn_shaders.h \
             host/soc_bypass.h host/soc_bypass.c host/vdrm_host.h host/vdrm_host.c \
             host/mc_host.h host/mc_host.c
	$(HOST_CC) $(CFLAGS) -fPIE -pie -pthread \
	  common/uproot_gpu_ring.c host/uproot_gpud.c host/gles_host_exec.c host/vk_host_exec.c \
	  host/vk_bcn_emu.c host/soc_bypass.c host/vdrm_host.c host/mc_host.c -ldl -o $@ && chmod 0755 $@

# Build guest libEGL_uproot.so.0 (glibc) using host guest-compiler or inside Debian rootfs via uproot.
guest: libEGL_uproot.so.0

libEGL_uproot.so.0: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/gles_opcodes_gen.h \
                    common/uproot_gpu_ring.c guest/gles_egl_types.h guest/uproot_egl.h \
                    guest/uproot_egl.c guest/uproot_gles.c guest/gles_guest_gen.inc \
                    guest/gles_direct_exports.inc guest/wsi.h guest/wsi_x11.c guest/wsi_wayland.c
	@if [ -d "$(ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- \
	    $(GUEST_CC) $(GFLAGS) -Wl,-soname,libEGL_uproot.so.0 \
	      common/uproot_gpu_ring.c guest/uproot_egl.c guest/uproot_gles.c \
	      guest/wsi_x11.c guest/wsi_wayland.c -lpthread -ldl -o libEGL_uproot.so.0 && chmod 0755 $@; \
	else \
	  $(CHECK_GLIBC_CC); \
	  $(GUEST_CC) $(GFLAGS) -Wl,-soname,libEGL_uproot.so.0 \
	    common/uproot_gpu_ring.c guest/uproot_egl.c guest/uproot_gles.c \
	    guest/wsi_x11.c guest/wsi_wayland.c -lpthread -ldl -o libEGL_uproot.so.0 && chmod 0755 $@; \
	fi

# Build universal musl guest ICD (Alpine / Void-musl / Chimera; DT_NEEDED=libc.so + direct EGL/GLESv2 + __egl_Main).
guest-musl: libEGL_uproot_musl.so.0

libEGL_uproot_musl.so.0: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/gles_opcodes_gen.h \
                         common/uproot_gpu_ring.c guest/gles_egl_types.h guest/uproot_egl.h \
                         guest/uproot_egl.c guest/uproot_gles.c guest/gles_guest_gen.inc \
                         guest/gles_direct_exports.inc guest/wsi.h guest/wsi_x11.c guest/wsi_wayland.c
	@if [ -n "$(MUSL_ROOTFS)" ] && [ -d "$(MUSL_ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(MUSL_ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- /bin/sh -c '\
	    set -e; \
	    STUB="/tmp/.uproot_musl_stub_egl_$$$$"; \
	    trap "rm -rf \"$$STUB\"" EXIT; \
	    mkdir -p "$$STUB"; \
	    gcc -shared -nostdlib -Wl,-soname,libc.so -x c /dev/null -o "$$STUB/libc.so"; \
	    gcc $(GFLAGS) -DUGPU_EXPORT_DIRECT_API=1 -Wl,-soname,libEGL_uproot.so.0 \
	      common/uproot_gpu_ring.c guest/uproot_egl.c guest/uproot_gles.c \
	      guest/wsi_x11.c guest/wsi_wayland.c \
	      -nodefaultlibs -L"$$STUB" -Wl,--no-as-needed -lc -lgcc \
	      -o libEGL_uproot_musl.so.0' && chmod 0755 $@; \
	elif [ -d "$(ROOTFS)" ] && [ -x "$(ROOTFS)/usr/bin/musl-gcc" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- \
	    musl-gcc $(GFLAGS) -DUGPU_EXPORT_DIRECT_API=1 -Wl,-soname,libEGL_uproot.so.0 \
	      common/uproot_gpu_ring.c guest/uproot_egl.c guest/uproot_gles.c \
	      guest/wsi_x11.c guest/wsi_wayland.c -o libEGL_uproot_musl.so.0 && chmod 0755 $@; \
	elif command -v $(MUSL_CC) >/dev/null 2>&1; then \
	  $(MUSL_CC) $(GFLAGS) -DUGPU_EXPORT_DIRECT_API=1 -Wl,-soname,libEGL_uproot.so.0 \
	    common/uproot_gpu_ring.c guest/uproot_egl.c guest/uproot_gles.c \
	    guest/wsi_x11.c guest/wsi_wayland.c -o libEGL_uproot_musl.so.0 && chmod 0755 $@; \
	else \
	  echo "ERROR: No musl toolchain found. Set MUSL_ROOTFS=<alpine-rootfs> or install musl-tools." >&2; \
	  exit 1; \
	fi

# Build guest Vulkan 1.1 ICD (glibc) — Phase 6 Tahap 3A.
vk: libvulkan_uproot.so

libvulkan_uproot.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/vk_proto.h \
                     common/uproot_gpu_ring.c guest/uproot_vk.c guest/wsi.h \
                     guest/wsi_x11.c guest/wsi_wayland.c
	@if [ -d "$(ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  VK_BIND=""; \
	  if [ -d "$(PREFIX)/include/vulkan" ] && [ ! -f "$(ROOTFS)/usr/include/vulkan/vk_icd.h" ]; then \
	    VK_BIND="-b $(PREFIX)/include/vulkan:/usr/include/vulkan"; \
	    if [ -d "$(PREFIX)/include/vk_video" ]; then VK_BIND="$$VK_BIND -b $(PREFIX)/include/vk_video:/usr/include/vk_video"; fi; \
	  fi; \
	  $(UPROOT) -0 -r "$(ROOTFS)" -b "$(CURDIR):/gpu_build" $$VK_BIND -w /gpu_build -- \
	    $(GUEST_CC) $(GFLAGS) -Wl,-soname,libvulkan_uproot.so \
	      common/uproot_gpu_ring.c guest/uproot_vk.c \
	      guest/wsi_x11.c guest/wsi_wayland.c -lpthread -ldl -o libvulkan_uproot.so && chmod 0755 $@; \
	else \
	  $(CHECK_GLIBC_CC); \
	  $(GUEST_CC) $(GFLAGS) -Wl,-soname,libvulkan_uproot.so \
	    common/uproot_gpu_ring.c guest/uproot_vk.c \
	    guest/wsi_x11.c guest/wsi_wayland.c -lpthread -ldl -o libvulkan_uproot.so && chmod 0755 $@; \
	fi

# Build universal musl Vulkan 1.1 ICD (Alpine / Void-musl / Chimera; DT_NEEDED=libc.so).
vk-musl: libvulkan_uproot_musl.so

libvulkan_uproot_musl.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/vk_proto.h \
                          common/uproot_gpu_ring.c guest/uproot_vk.c guest/wsi.h \
                          guest/wsi_x11.c guest/wsi_wayland.c
	@if [ -n "$(MUSL_ROOTFS)" ] && [ -d "$(MUSL_ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  VK_BIND=""; \
	  if [ -d "$(PREFIX)/include/vulkan" ] && [ ! -f "$(MUSL_ROOTFS)/usr/include/vulkan/vk_icd.h" ]; then \
	    VK_BIND="-b $(PREFIX)/include/vulkan:/usr/include/vulkan"; \
	    if [ -d "$(PREFIX)/include/vk_video" ]; then VK_BIND="$$VK_BIND -b $(PREFIX)/include/vk_video:/usr/include/vk_video"; fi; \
	  fi; \
	  $(UPROOT) -0 -r "$(MUSL_ROOTFS)" -b "$(CURDIR):/gpu_build" $$VK_BIND -w /gpu_build -- /bin/sh -c '\
	    set -e; \
	    STUB="/tmp/.uproot_musl_stub_vk_$$$$"; \
	    trap "rm -rf \"$$STUB\"" EXIT; \
	    mkdir -p "$$STUB"; \
	    gcc -shared -nostdlib -Wl,-soname,libc.so -x c /dev/null -o "$$STUB/libc.so"; \
	    gcc $(GFLAGS) -Wl,-soname,libvulkan_uproot.so \
	      common/uproot_gpu_ring.c guest/uproot_vk.c \
	      guest/wsi_x11.c guest/wsi_wayland.c \
	      -nodefaultlibs -L"$$STUB" -Wl,--no-as-needed -lc -lgcc \
	      -o libvulkan_uproot_musl.so' && chmod 0755 $@; \
	elif command -v $(MUSL_CC) >/dev/null 2>&1; then \
	  $(MUSL_CC) $(GFLAGS) -Wl,-soname,libvulkan_uproot.so \
	    common/uproot_gpu_ring.c guest/uproot_vk.c \
	    guest/wsi_x11.c guest/wsi_wayland.c -o libvulkan_uproot_musl.so && chmod 0755 $@; \
	else \
	  echo "ERROR: No musl toolchain found. Set MUSL_ROOTFS=<alpine-rootfs> or install musl-tools." >&2; \
	  exit 1; \
	fi

# Phase 8 — Direct AMediaCodec guest library (glibc & universal musl)
mc: libuproot_mediacodec.so

libuproot_mediacodec.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/mc_proto.h \
                         common/uproot_gpu_ring.c guest/uproot_mediacodec.h guest/uproot_mediacodec.c
	@if [ -d "$(ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- \
	    $(GUEST_CC) $(GFLAGS) -Wl,-soname,libuproot_mediacodec.so \
	      common/uproot_gpu_ring.c guest/uproot_mediacodec.c -lpthread -o $@ && chmod 0755 $@; \
	else \
	  $(CHECK_GLIBC_CC); \
	  $(GUEST_CC) $(GFLAGS) -Wl,-soname,libuproot_mediacodec.so \
	    common/uproot_gpu_ring.c guest/uproot_mediacodec.c -lpthread -o $@ && chmod 0755 $@; \
	fi

mc-musl: libuproot_mediacodec_musl.so

libuproot_mediacodec_musl.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/mc_proto.h \
                              common/uproot_gpu_ring.c guest/uproot_mediacodec.h guest/uproot_mediacodec.c
	@if [ -n "$(MUSL_ROOTFS)" ] && [ -d "$(MUSL_ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(MUSL_ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- /bin/sh -c '\
	    set -e; \
	    STUB="/tmp/.uproot_musl_stub_mc_$$$$"; \
	    trap "rm -rf \"$$STUB\"" EXIT; \
	    mkdir -p "$$STUB"; \
	    gcc -shared -nostdlib -Wl,-soname,libc.so -x c /dev/null -o "$$STUB/libc.so"; \
	    gcc $(GFLAGS) -Wl,-soname,libuproot_mediacodec.so \
	      common/uproot_gpu_ring.c guest/uproot_mediacodec.c \
	      -nodefaultlibs -L"$$STUB" -Wl,--no-as-needed -lc -lgcc -o $@' && chmod 0755 $@; \
	elif command -v $(MUSL_CC) >/dev/null 2>&1; then \
	  $(MUSL_CC) $(GFLAGS) -Wl,-soname,libuproot_mediacodec.so \
	    common/uproot_gpu_ring.c guest/uproot_mediacodec.c -o $@ && chmod 0755 $@; \
	else \
	  echo "ERROR: No musl toolchain found." >&2; exit 1; \
	fi

# Phase 8 — Universal Linux VA-API driver backed by AMediaCodec (glibc & universal musl)
vaapi: uproot_drv_video.so

uproot_drv_video.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/mc_proto.h \
                     common/uproot_gpu_ring.c guest/uproot_mediacodec.h guest/uproot_mediacodec.c \
                     guest/va_abi.h guest/uproot_vaapi.c
	@if [ -d "$(ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- \
	    $(GUEST_CC) $(GFLAGS) -DUMC_NO_PUBLIC_EXPORTS -Wl,-soname,uproot_drv_video.so \
	      common/uproot_gpu_ring.c guest/uproot_mediacodec.c guest/uproot_vaapi.c -lpthread -o $@ && chmod 0755 $@; \
	else \
	  $(CHECK_GLIBC_CC); \
	  $(GUEST_CC) $(GFLAGS) -DUMC_NO_PUBLIC_EXPORTS -Wl,-soname,uproot_drv_video.so \
	    common/uproot_gpu_ring.c guest/uproot_mediacodec.c guest/uproot_vaapi.c -lpthread -o $@ && chmod 0755 $@; \
	fi

vaapi-musl: uproot_drv_video_musl.so

uproot_drv_video_musl.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/mc_proto.h \
                          common/uproot_gpu_ring.c guest/uproot_mediacodec.h guest/uproot_mediacodec.c \
                          guest/va_abi.h guest/uproot_vaapi.c
	@if [ -n "$(MUSL_ROOTFS)" ] && [ -d "$(MUSL_ROOTFS)" ] && [ -x "$(UPROOT)" ]; then \
	  $(UPROOT) -0 -r "$(MUSL_ROOTFS)" -b "$(CURDIR):/gpu_build" -w /gpu_build -- /bin/sh -c '\
	    set -e; \
	    STUB="/tmp/.uproot_musl_stub_vaapi_$$$$"; \
	    trap "rm -rf \"$$STUB\"" EXIT; \
	    mkdir -p "$$STUB"; \
	    gcc -shared -nostdlib -Wl,-soname,libc.so -x c /dev/null -o "$$STUB/libc.so"; \
	    gcc $(GFLAGS) -DUMC_NO_PUBLIC_EXPORTS -Wl,-soname,uproot_drv_video.so \
	      common/uproot_gpu_ring.c guest/uproot_mediacodec.c guest/uproot_vaapi.c \
	      -nodefaultlibs -L"$$STUB" -Wl,--no-as-needed -lc -lgcc -o $@' && chmod 0755 $@; \
	elif command -v $(MUSL_CC) >/dev/null 2>&1; then \
	  $(MUSL_CC) $(GFLAGS) -DUMC_NO_PUBLIC_EXPORTS -Wl,-soname,uproot_drv_video.so \
	    common/uproot_gpu_ring.c guest/uproot_mediacodec.c guest/uproot_vaapi.c -o $@ && chmod 0755 $@; \
	else \
	  echo "ERROR: No musl toolchain found." >&2; exit 1; \
	fi

# Termux Native Bionic guest ICDs (standalone uproot-gpud without container / libhybris)
guest-bionic: libEGL_uproot_bionic.so.0

libEGL_uproot_bionic.so.0: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/gles_opcodes_gen.h \
                           common/uproot_gpu_ring.c guest/gles_egl_types.h guest/uproot_egl.h \
                           guest/uproot_egl.c guest/uproot_gles.c guest/gles_guest_gen.inc \
                           guest/gles_direct_exports.inc guest/wsi.h guest/wsi_x11.c guest/wsi_wayland.c
	$(BIONIC_CC) $(GFLAGS) -DUGPU_EXPORT_DIRECT_API=1 -Wl,-soname,libEGL_uproot.so.0 \
	  common/uproot_gpu_ring.c guest/uproot_egl.c guest/uproot_gles.c \
	  guest/wsi_x11.c guest/wsi_wayland.c -pthread -ldl -o $@ && chmod 0755 $@

vk-bionic: libvulkan_uproot_bionic.so

libvulkan_uproot_bionic.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/vk_proto.h \
                            common/uproot_gpu_ring.c guest/uproot_vk.c guest/wsi.h \
                            guest/wsi_x11.c guest/wsi_wayland.c
	$(BIONIC_CC) $(GFLAGS) -Wl,-soname,libvulkan_uproot.so \
	  common/uproot_gpu_ring.c guest/uproot_vk.c \
	  guest/wsi_x11.c guest/wsi_wayland.c -pthread -ldl -o $@ && chmod 0755 $@

mc-bionic: libuproot_mediacodec_bionic.so

libuproot_mediacodec_bionic.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/mc_proto.h \
                                common/uproot_gpu_ring.c guest/uproot_mediacodec.h guest/uproot_mediacodec.c
	$(BIONIC_CC) $(GFLAGS) -Wl,-soname,libuproot_mediacodec.so \
	  common/uproot_gpu_ring.c guest/uproot_mediacodec.c -pthread -o $@ && chmod 0755 $@

vaapi-bionic: uproot_drv_video_bionic.so

uproot_drv_video_bionic.so: common/uproot_gpu_proto.h common/uproot_gpu_ring.h common/mc_proto.h \
                            common/uproot_gpu_ring.c guest/uproot_mediacodec.h guest/uproot_mediacodec.c \
                            guest/va_abi.h guest/uproot_vaapi.c
	$(BIONIC_CC) $(GFLAGS) -DUMC_NO_PUBLIC_EXPORTS -Wl,-soname,uproot_drv_video.so \
	  common/uproot_gpu_ring.c guest/uproot_mediacodec.c guest/uproot_vaapi.c -pthread -o $@ && chmod 0755 $@

test: tests/test_tahap1_transport
	./tests/test_tahap1_transport

tests/test_tahap1_transport: common/uproot_gpu_ring.c tests/test_tahap1_transport.c
	$(TEST_CC) $(CFLAGS) -pthread common/uproot_gpu_ring.c tests/test_tahap1_transport.c -ldl -o $@

install: host guest vk mc vaapi
	install -d "$(PREFIX)/bin" "$(PREFIX)/lib/uproot"
	install -m 755 uproot-gpud "$(PREFIX)/bin/uproot-gpud.new" && mv -f "$(PREFIX)/bin/uproot-gpud.new" "$(PREFIX)/bin/uproot-gpud"
	@for f in libEGL_uproot.so.0 libEGL_uproot_musl.so.0 libEGL_uproot_bionic.so.0 \
	          libvulkan_uproot.so libvulkan_uproot_musl.so libvulkan_uproot_bionic.so \
	          libuproot_mediacodec.so libuproot_mediacodec_musl.so libuproot_mediacodec_bionic.so \
	          uproot_drv_video.so uproot_drv_video_musl.so uproot_drv_video_bionic.so; do \
	  if [ -f "$$f" ]; then \
	    install -m 755 "$$f" "$(PREFIX)/lib/uproot/$${f}.new" && mv -f "$(PREFIX)/lib/uproot/$${f}.new" "$(PREFIX)/lib/uproot/$$f"; \
	  fi; \
	done

install-bionic: host bionic
	install -d "$(PREFIX)/bin" "$(PREFIX)/lib/uproot"
	install -m 755 uproot-gpud "$(PREFIX)/bin/uproot-gpud.new" && mv -f "$(PREFIX)/bin/uproot-gpud.new" "$(PREFIX)/bin/uproot-gpud"
	@for f in libEGL_uproot_bionic.so.0 libvulkan_uproot_bionic.so \
	          libuproot_mediacodec_bionic.so uproot_drv_video_bionic.so; do \
	  if [ -f "$$f" ]; then \
	    install -m 755 "$$f" "$(PREFIX)/lib/uproot/$${f}.new" && mv -f "$(PREFIX)/lib/uproot/$${f}.new" "$(PREFIX)/lib/uproot/$$f"; \
	  fi; \
	done

clean:
	rm -f uproot-gpud libEGL_uproot.so.0 libEGL_uproot_musl.so.0 libEGL_uproot_bionic.so.0 \
	      libvulkan_uproot.so libvulkan_uproot_musl.so libvulkan_uproot_bionic.so \
	      libuproot_mediacodec.so libuproot_mediacodec_musl.so libuproot_mediacodec_bionic.so \
	      uproot_drv_video.so uproot_drv_video_musl.so uproot_drv_video_bionic.so tests/test_tahap1_transport
