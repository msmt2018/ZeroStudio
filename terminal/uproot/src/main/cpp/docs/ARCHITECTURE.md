<!--
  This Source Code Form is subject to the terms of the Mozilla Public
  License, v. 2.0. If a copy of the MPL was not distributed with this
  file, You can obtain one at https://mozilla.org/MPL/2.0/.
-->

# uProot Architecture

**License:** Mozilla Public License 2.0 ([`LICENSE`](../LICENSE))  
**Scope:** Freestanding userspace syscall & container runtime ([`src/`](../src/Makefile)) with an optional out-of-process GPU acceleration sidecar ([`gpu/`](../gpu/Makefile)).

---

## 1. High-Level Overview

`uProot` separates its architecture into two strictly decoupled layers so the core runtime stays tiny, portable, and zero-dependency while optional hardware graphics remain isolated out-of-process:

```mermaid
flowchart TB
    Guest["Guest Process (Linux glibc / musl or Termux Bionic)"]

    subgraph Core["Core Runtime (src/ — Freestanding Static ELF, 0 libc)"]
        direction TB
        CoreExec["Syscall Interception & ELF Loader"]
        CoreSubs["VFS · Multi-Layer OverlayFS · Virtual Namespaces · Net · /proc"]
        CoreExec --> CoreSubs
    end

    subgraph GPU["Optional Modular GPU Sidecar (gpu/ — Strictly Decoupled)"]
        direction TB
        GuestICD["Guest ICDs (EGL/GLES · Vulkan/Zink · VA-API · MediaCodec · WSI)"]
        HostSidecar["Out-of-Process Host Sidecar (uproot-gpud)"]
        GuestICD <--> HostSidecar
    end

    HostKernel["Host Linux Kernel (Unprivileged)"]
    HostGPU["Host Android GPU & Hardware Codec Drivers"]

    Guest -->|"Syscalls / VFS / NS / Net"| CoreExec
    CoreSubs --> HostKernel

    Guest -.->|"Optional (--gpu)"| GuestICD
    HostSidecar -.->|"Dynamic Runtime dlopen()"| HostGPU
```

### Design Principles
- **Freestanding core (`src/`):** Single static binary (`aarch64`, `x86_64`, `armv7l`) with zero `libc`, Python, or `ptrace` dependencies and clean `4 KB` / `16 KB` page alignment.
- **Modular GPU (`gpu/`):** Built and distributed separately from `src/` so core-only users stay lightweight and unaffected.
- **Clean-room MPL-2.0:** Both `src/` and `gpu/` are MPL-2.0; optional host/guest system libraries are loaded dynamically at runtime via `dlopen()`.
- **Graceful fallback:** Optional GPU and video features probe device capabilities at startup and fall back cleanly without modifying the guest rootfs.

---

## 2. Core Runtime Modules (`src/`)

| Module | Role |
|---|---|
| `src/main.c` | CLI, option parsing, process supervisor, and optional GPU sidecar lifecycle |
| `src/seccomp_bpf.c`, `src/seccomp_chain.c` | Syscall filtering and guest seccomp stacking |
| `src/sigsys.c`, `src/svc_patch.c`, `src/svc_bridge.S` | Syscall dispatcher, credentials, signals, and virtual namespaces |
| `src/elf_loader.c` | Freestanding ELF loader (incl. `noexec` mounts and `16 KB` page support) |
| `src/vfs.c`, `src/vfs_cache.c`, `src/vmount.c` | Path translation, multi-layer OverlayFS, dynamic mounts, and hardlinks |
| `src/ovl_diff.c` | OverlayFS change inspection (`--diff`) and tar export (`--export-diff`) |
| `src/vproc.c`, `src/vshm.c`, `src/vnet.c` | Virtual `/proc`, `/sys`, `/dev`, IPC, and networking |
| `src/vdrm.c` | Optional virtual `/dev/dri/renderD128` device for `--gpu=drm` |
| `src/ulexec.h`, `src/util.c`, `start*.S`, `link*.ld` | Shared definitions, freestanding helpers, entry stubs, and linker scripts |

---

## 3. Optional GPU Acceleration Sidecar (`gpu/`)

The `gpu/` tree is built and distributed separately from core `src/` and is only activated when the user passes `--gpu` (or runs standalone against `uproot-gpud`):

```mermaid
flowchart LR
    Launch["uproot Launch"] --> Opt{"--gpu flag?"}
    Opt -->|"No (default)"| CoreOnly["Core Runtime Only (Zero GPU Overhead)"]
    Opt -->|"Yes"| Probe["Probe Sidecar & Host Capabilities"]

    Probe -->|"--gpu (auto)"| ZeroCopy["Default Zero-Copy Path"]
    Probe -->|"--gpu=memfd / fallback"| Memfd["Universal memfd Path"]
    Probe -->|"--gpu=drm / venus"| VDRM["Virtual /dev/dri/renderD128"]
    Probe -.->|"Sidecar missing or unavailable"| SoftFB["Graceful Software Fallback (Rootfs Untouched)"]

    ZeroCopy --> Sidecar["Out-of-Process uproot-gpud"]
    Memfd --> Sidecar
    VDRM --> Sidecar
```

| Directory | Role |
|---|---|
| `gpu/host/` | Host `uproot-gpud` sidecar executing GLES 3.x, Vulkan 1.1+ (with compressed texture emulation & desktop shims), optional VirGL/Venus DRM bridge, and Android `AMediaCodec` hardware video |
| `gpu/guest/` | Guest ICD libraries for `glibc`, `musl` (Alpine), and Android `Bionic`: EGL/GLES (`libEGL_uproot.so.0`), Vulkan (`libvulkan_uproot.so` + Auto-Zink desktop OpenGL), VA-API (`uproot_drv_video.so`), MediaCodec (`libuproot_mediacodec.so`), and X11/Wayland WSI backends |
| `gpu/common/` | Shared protocol definitions and lock-free ring transport |
| `gpu/codegen/` | Build-time dispatch table and compute-shader generators |

> **Current GPU hardware coverage:** Verified on **ARM Mali (`Mali-G52 MC2`, `Mali-G76 MP12`)** and **Qualcomm Adreno (`Adreno 610` / Snapdragon 680)**. Other GPUs/SoCs remain untested.

---

See [`README.md`](../README.md), [Tested Environments](TESTED.md), [Roadmap](ROADMAP.md), and [`CHANGELOG.md`](../CHANGELOG.md).
