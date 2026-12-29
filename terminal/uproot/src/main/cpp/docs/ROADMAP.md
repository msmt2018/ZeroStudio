<!--
  This Source Code Form is subject to the terms of the Mozilla Public
  License, v. 2.0. If a copy of the MPL was not distributed with this
  file, You can obtain one at https://mozilla.org/MPL/2.0/.
-->

# uProot Roadmap

Focused milestones for `uProot` (`MPL-2.0`): a tiny freestanding core (`src/`) plus an optional, modular GPU sidecar (`gpu/`).

## Completed
- **Core Runtime (`src/`):** Rootless userspace Linux runtime for `aarch64`, `x86_64`, and `armv7l` (`glibc` & `musl`), with live non-root CPU telemetry and zero runtime dependencies.
- **Layered Storage & Sandboxing:** Multi-layer OverlayFS (`--lower`, `--upper`, `--ephemeral`, `--diff`), dynamic mounts, browser sandbox support (stock Chromium & Firefox), and resource controls.
- **Distro Manager (`uproot-distro`):** One-command installs (`--minimal` / `--complete`), non-root `--user`, and direct `--from-proot-distro` container reuse (incl. `.l2s` links).
- **Experimental GPU Sidecar (`gpu/`):** Optional out-of-process OpenGL ES 3.2, Vulkan 1.1+, desktop OpenGL (Zink / VirGL `--gpu=drm`), and hardware video (`AMediaCodec` / VA-API) for `glibc`, `musl`, and Termux Bionic *(verified on ARM Mali G52/G76 and Qualcomm Adreno 610)*.

## Next Up
1. **Broader GPU Hardware Testing:** Test newer Adreno (incl. `--gpu=turnip`), newer Mali, PowerVR, and Xclipse devices.
2. **Standalone `uproot-gpu` Helper:** Simple wrapper (`uproot-gpu <cmd>`) and diagnostic check for Termux Bionic and `proot-distro` users.
3. **CLI Parity Phase 2:** High-count bind mounts (`>32`), `-R`/`-S` presets, host relocation (`-r /`), and `termux-chroot` parity.
4. **Device & Distro Coverage:** Physical checks on `Android <= 10` / `armv7l`, `Android 15–16` (`16 KB` pages), `ARMv9`, and RPM/Fedora (`dnf`).

See [Architecture](ARCHITECTURE.md) and [Tested Environments](TESTED.md).
