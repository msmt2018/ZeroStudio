# Ubuntu / Debian Rootfs source and runtime compatibility

## 1. Source policy

The default Android ARM64 environment uses the official Ubuntu 24.04 LTS WSL
standard userland:

- `https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz`

Ubuntu 22.04 WSL is also available as a standard profile. Ubuntu Base archives
remain available as explicit minimal profiles; they are not the default for
daily development.

Debian sources use Linux Containers LXC archives:
- Debian 13 Trixie `default` and `cloud`
- Debian 12 Bookworm `default` and `cloud`
- Debian 14 Forky `default` and `cloud`

The Terminal selector exposes Ubuntu and Debian as separate environments, including Debian 12/13/14 LXC `default` and `cloud` profiles. The catalog currently resolves Debian archives for ARM64; unsupported device ABIs are rejected before download.
The CSV importer in `tools/rootfs/import_merged_catalog.py` is the canonical
way to materialize the complete source index, including all dated URLs and
supporting metadata files.

## 2. Source-index semantics

The uploaded `merged_ubuntu_base_all_files.csv` contains 5,445 file records.
The supported Rootfs archive families identified in it are:

| Source family | Archive | Profile |
|---|---|---|
| Ubuntu Base | `.tar.gz` | minimal |
| Ubuntu WSL Cloud Images | `.rootfs.tar.gz` | standard |
| Debian Linux Containers | `rootfs.tar.xz` | default / cloud |

The importer retains every URL from the CSV. It marks only the three archive
families above as `installable`. SHA256SUMS, signatures, manifests, zsync files,
QCOW2 disks and squashfs images are retained as source-index entries but are not
fed to the tar extractor.

QCOW2 and squashfs require separate storage/mount backends. They are not tar
Rootfs archives and must not be renamed to `rootfs.tar.gz`.

## 3. Custom Rootfs URL rules

Both Workspace and Terminal expose a custom-source toggle. Selecting it reveals
a URL input field. The URL must be a direct HTTPS archive URL with one of these
suffixes:

- `.tar.gz`
- `.tar.xz`
- `.tgz`
- `.txz`
- `.wsl`

A directory listing, HTML page, package URL, `.qcow2`, `.squashfs`, or local
filesystem path is not a valid custom Rootfs URL.

When a sibling `SHA256SUMS` manifest is published, the Workspace installer
verifies the archive against it. Custom mirrors without a checksum manifest
remain importable, but do not receive cryptographic checksum verification.

## 4. Minimal Rootfs bootstrap

Ubuntu Base and minimal Debian archives are not ready-to-use development
environments after extraction. The bootstrap phase runs inside PRoot, after
DNS and the rootfs filesystem layout are prepared.

The bootstrap performs:

1. Read `/etc/os-release`, `VERSION_CODENAME` and `dpkg --print-architecture`.
2. Repair interrupted dpkg configuration and ensure APT list/temp directories.
3. Preserve existing classic or deb822 APT sources; create a distro-appropriate
   source only when no source is configured.
4. Run `apt-get update` and `apt-get -f install`.
5. Install certificates, locales, timezone data, Bash, shell completion,
   coreutils, findutils, grep, sed, gawk, tar, gzip, xz, bzip2, zip/unzip,
   curl, wget, Git, SSH client, rsync, procps, networking tools, editors,
   build-essential, pkg-config, Python 3 and pip/venv.
6. Ensure the distribution-owned `libc6`, `libc-bin`, `libstdc++6`,
   `libgcc-s1` and `zlib1g` packages are configured.
7. Run `ldconfig`, verify the GNU libc version and validate the architecture's
   dynamic loader path.

The bootstrap does not install or start systemd. PRoot is not a VM and does not
provide a guest kernel, real init, unrestricted mount operations or kernel
services.

## 5. libc / loader isolation

Android uses Bionic in the host process. Ubuntu and Debian use their own glibc
inside the guest Rootfs. These libraries must not be mixed.

- Never copy Android `libc.so` or linker binaries into the guest.
- Keep the guest's `/lib`, `/lib64`, `/usr/lib` and
  `/etc/ld.so.cache` owned by the guest package manager.
- Restore usr-merge links only when the link is absent and the `/usr` target
  exists.
- Clear the Android host `LD_LIBRARY_PATH` from the guest environment.
- Use the guest's `/lib/ld-linux-aarch64.so.1` on ARM64, the matching ARMHF
  loader on ARMHF, and the x86-64 loader on AMD64.
- Do not create speculative compatibility symlinks between Bionic and glibc.

Validation commands inside Ubuntu/Debian:

```sh
cat /etc/os-release
dpkg --print-architecture
getconf GNU_LIBC_VERSION
ldconfig -p
readlink -f /lib/ld-linux-aarch64.so.1
command -v bash apt-get python3 git curl
```

## 6. Runtime layout and environment

The guest should retain the distribution's standard layout:

- `/etc`: os-release, apt, hosts, resolv.conf, locale and hostname
- `/bin`, `/sbin`, `/lib`, `/lib64`: distribution-owned files or usr-merge
  symlinks
- `/usr/bin`, `/usr/sbin`, `/usr/lib`: executables and shared libraries
- `/var/lib/dpkg`, `/var/lib/apt`: package database and package indexes
- `/root`, `/tmp`, `/run`: runtime and temporary state

PRoot sessions should start with a clean guest environment:
`HOME=/root`, guest `PATH`, `LANG=C.UTF-8`, `TERM`, and no inherited
Android native-library search path. Do not rely on Android host binaries being
present in the guest's PATH.

## 7. Install transaction and validation

Workspace installation extracts to a staging directory, validates the Linux
rootfs layout, preserves the previous rootfs, activates the new tree, patches
runtime files, runs the bootstrap, and only then removes the backup. A failed
bootstrap restores the previous rootfs.

A successful install requires:
- `etc/os-release`
- an executable `/bin/sh` or `/usr/bin/sh`
- a supported Ubuntu/Debian APT bootstrap result where applicable
- successful guest glibc and loader validation

The Terminal initializer uses a separate bootstrap marker so older Ubuntu Base
installs can be initialized on their next install/repair pass.

## 8. Terminal distribution dispatch and Environment contract

Terminal exposes Ubuntu and Debian as separate environment choices. Debian has
dedicated `WorkingMode.DEBIAN` and `WorkingMode.DEBIAN_ROOT` modes and
uses the `init-debian-host.sh` entrypoint. That entrypoint delegates to the
shared glibc/PRoot engine after the distribution has been resolved from the
artifact metadata; the common engine handles extraction and APT bootstrap by
reading `/etc/os-release`. The shared implementation avoids duplicating
PRoot hardening while keeping Debian dispatch explicit and testable.

All IDE/toolchain variables originate in `core/common` `Environment.putEnvironment()`.
`terminal:app` adds only per-session runtime values (session ID, selected
RootFS identity, PRoot temporary directory, linker and terminal settings). It
writes a shell-escaped snapshot to a session-specific file under
`dev-environment/env.d/sessions/` and mounts the shared directory at
`/opt/zerostudio` in Alpine, Arch, Ubuntu and Debian guests.

The snapshot preserves host `HOME`, `TMPDIR`, `LD_LIBRARY_PATH` and `PATH` under
`ANDROIDIDE_HOST_*` aliases. `Environment` exposes `ANDROIDIDE_TOOLCHAIN_PATH`
separately from the Android host `PATH`, so guest shells can resolve JDK, SDK command-
line tools, CMake, Protobuf, Kotlin compiler and Kotlin LSP paths without adding
Bionic-only `/system/bin` or host PRoot launcher directories. Path visibility does
not itself guarantee that every host executable is ABI-compatible with the guest;
that must be checked on-device before treating a tool as executable in Linux. Guest shells restore
`HOME=/root`, `TMPDIR=/tmp` and their own dynamic-linker scope; the host
toolchain paths are appended to the guest PATH. This prevents Android Bionic
loader paths from contaminating Ubuntu/Debian glibc processes while keeping
JDK, SDK, NDK, CMake, Kotlin, Protobuf, Gradle and IDE paths accessible through
the app-private bind mount.
