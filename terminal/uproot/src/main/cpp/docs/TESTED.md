<!--
  This Source Code Form is subject to the terms of the Mozilla Public
  License, v. 2.0. If a copy of the MPL was not distributed with this
  file, You can obtain one at https://mozilla.org/MPL/2.0/.
-->

# Tested Environments

Factual record of Android/Linux hosts and guest distributions verified with `uProot`, what workloads were tested on each, and known platform limits.

---

## 1. Tested Hosts

| Host | Arch / GPU | Kernel (`uname -a` / release) | What Was Tested |
|---|---|---|---|
| **Samsung Galaxy Note10+** (`SM-N975F`, Exynos 9825, Android 12, non-root Termux) | `aarch64` (`4 KB`) · **ARM Mali-G76 MP12** | `Linux 4.14.113` | Core runtime, OverlayFS, browsers without `--no-sandbox`, 10 distros, and `--gpu` / `--gpu=memfd` / `--gpu=drm` (GLES 3.2, Vulkan 1.1, Mesa Zink, Wayland, VA-API/`AMediaCodec`, `glibc`/`musl`/Bionic) |
| **Xiaomi Redmi 14C** (`2409BRN2CY`, MediaTek `mt6768`, Android 14, non-root Termux) | `aarch64` (`4 KB`) · **ARM Mali-G52 MC2** | `Linux 5.10.209` | Core runtime, OverlayFS, `/sdcard` execution, toolchains, desktops & browsers, `install.sh` + `uproot-distro`, and `--gpu` / `--gpu=memfd` (GLES 3.2, Vulkan 1.1, Mesa Zink, Wayland, VA-API/`AMediaCodec`) |
| **Xiaomi Redmi 10C** (Qualcomm Snapdragon 680, Android 11, non-root Termux) | `aarch64` (`4 KB`) · **Qualcomm Adreno 610** | `Linux 4.19.157` | Core runtime, OverlayFS, `uproot-bench`, and `--gpu` / `--gpu=memfd` / `--gpu=drm` (GLES 3.2, Vulkan 1.1, VirGL, Qualcomm `AMediaCodec` H.264/HEVC, `musl` & Bionic) |
| **GitHub Actions CI (`ubuntu-latest`)** | `x86_64` (`4 KB` pages) | Linux `6.x` | Clean 3-arch builds (`x86_64`, `armv7l`, `aarch64`), `aarch64` NEON/`x28`/frame invariants, and native `x86_64` runtime checks |

---

## 2. Tested Guest Distributions

### Deep Workload Verification

| Distribution | Libc / Userland | What Was Tested |
|---|---|---|
| **Debian 12 (Bookworm)** | `glibc 2.36` | `apt-get` (`_apt` user drop), `dpkg-deb`, `tar`, `curl` TLS, `useradd`/`groupadd`/`su`, POSIX VFS/hardlinks/DAC/`SUID`, signals/timers, `UNIX`/`TCP`/`Netlink`/DNS, `GCC 12` (+ ASan/LSan), `Go`, `Rust`/`cargo` backtraces, `Node 18`/`npm`, `D-Bus`/`PulseAudio`/`PipeWire`, `Openbox`/`XFCE4`/`LXQt`/`Xtigervnc`/`Weston`, `GTK3`/`GTK4`/`Qt5`/`Tkinter`/`SDL2`, `Firefox-ESR`, `Chromium` WebGL, `--gpu` (on tested Mali devices), & `uproot-distro` |
| **Debian 13 (Trixie)** | `glibc 2.41` | Core VFS/credentials/signals/PTY, `apt`, multi-layer OverlayFS, virtual namespaces (Chromium & Firefox without `--no-sandbox`), `--gpu` & `--gpu=memfd` (EGL/GLES 3.2, Vulkan, Mesa Zink, GTK 4.18, Weston, VA-API on tested Mali devices), & `uproot-distro` |
| **Ubuntu 26.04.1 LTS (Resolute)** | `glibc 2.43` + Rust `uutils` | Core VFS/credentials/PTY (`TCGETS2`/`ttyname`), `openat2` + GNU `tar` `0555`, `dpkg-deb -b`, `curl` TLSv1.3, `ld.so` / `memfd` exec, & `/proc/<pid>/maps` |
| **Kali Linux Rolling (`2026.3`)** | `glibc 2.43` | Core `fd`/`/proc`/signals/PTY (`TCGETS2` & `ttyname`), `openat2` + `tar`, `nmap`, `gobuster`, & `sqlmap` smoke checks |
| **Alpine Linux (`3.21` / `3.24`)** | `musl 1.2.5` / `1.2.6` | Shell, `apk`, OverlayFS `--upper`, AArch64 fast-path & `--no-fast-svc` fallback, static `Go`, `PRoot` CLI flags, `--gpu` `musl` ICDs (EGL/Vulkan/MediaCodec on tested Mali devices), & `uproot-distro` |

### Boot & Smoke Verification

| Distribution | Libc | What Was Tested |
|---|---|---|
| **Devuan 6 (Excalibur)** | `glibc 2.41` | Boot, shell, PTY/`openat2`/OverlayFS/cgroups & cross-PID `/proc` checks on `4.14.113` |
| **Ubuntu 24.04.5 LTS (Noble)** | `glibc 2.39` | Boot, DNS, `apt-get`, toolchain, and `ldconfig` wrapper execution on `4.14.113` |
| **Void Linux** | `glibc 2.39 -> 2.41` | Boot and live in-guest `glibc` package upgrade on `4.14.113` |
| **openSUSE Tumbleweed** | `glibc 2.44` | Boot and basic command execution on `glibc 2.44` (`4.14.113`) |
| **Arch Linux ARM** | `glibc 2.43` | Boot, `pacman 7` sync with `alpm` UID switch on `4.14.113` (with `DisableSandboxFilesystem` on Linux `< 5.13`) |

---

## 3. Known Limitations & Hardware Gaps

### Kernel & Android Host Constraints
- **GPU testing coverage:** `--gpu` has been verified on **ARM Mali (`G52`, `G76`)** and **Qualcomm Adreno (`610` / Snapdragon 680)**. Newer Adreno, Mali, PowerVR, and Xclipse GPUs remain untested. On proprietary Vulkan 1.1 drivers that lack timeline semaphores (such as Adreno 610), desktop OpenGL uses `--gpu=drm` (VirGL) instead of Zink.
- **39-bit user VA (tested ARM64 phones):** `GCC 14` ASan (`libasan8`) expects 48-bit VA and fails with `ENOMEM` on 39-bit kernels (`GCC 12` ASan works fine).
- **Linux `< 5.13` (no Landlock):** Arch `pacman 7` needs `DisableSandboxFilesystem` in `/etc/pacman.conf` on pre-5.13 kernels.
- **Unprivileged Android limits:** Real host `CAP_SYS_ADMIN` / `CAP_NET_RAW` operations remain blocked by the Android kernel.

### Not Yet Hardware-Verified
- **Broader Android GPUs** (newer Adreno / Turnip, newer Mali / Valhall, PowerVR, Xclipse)
- **Android <= 10 (`Linux 3.5–4.9`) & native 32-bit `armv7l` devices**
- **Android 15–16 (`16 KB` kernel page size)**
- **ARMv9 BTI hardware & `48-bit` VA ARM64 Android kernels**
- **RPM / Fedora (`dnf` / `rpm`)**
