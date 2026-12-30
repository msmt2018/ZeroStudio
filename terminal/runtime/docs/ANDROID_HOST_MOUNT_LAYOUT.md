# Android Host Mount Layout

## Scope

The PRoot and PRORoot backends are both user-space Rootfs execution backends. They share
`RuntimeGuestMountArguments` and use the same `-b host:guest` bind-translation contract.
These mappings are not kernel mounts and do not grant the guest additional Android
privileges.

The Android application process remains the security principal. The operating system
continues to enforce the process UID, primary GID, supplementary groups, DAC mode bits,
SELinux policy, mount flags, filesystem behavior and Android storage permissions.

## Path policy

| Android host path | Guest path | Required | Policy |
| --- | --- | ---: | --- |
| `/system` | `/system` | Yes | Preserve the original host path; Android system filesystem policy applies. |
| `/apex` | `/apex` | No | Optional Android runtime partition. |
| `/odm` | `/odm` | No | Optional vendor device partition. |
| `/product` | `/product` | No | Optional product partition. |
| `/system_ext` | `/system_ext` | No | Optional system extension partition. |
| `/vendor` | `/vendor` | No | Optional vendor partition. |
| `/storage` | `/storage` | No | Available only to the extent granted to the app by Android. |
| `/sdcard` | `/sdcard` | No | Preserve this alias; scoped-storage and runtime permission rules still apply. |
| `/proc` | `/proc` | No | Optional process pseudo-filesystem bind; Android process visibility restrictions apply. |
| `/sys` | `/sys` | No | Optional kernel-interface pseudo-filesystem bind; host policy applies. |
| `/dev` | `/dev` | No | Optional device namespace bind; device-node permissions remain enforced. |
| Android linker/property config paths | Same absolute paths | No | Optional runtime metadata paths; never required for Rootfs startup. |
| App data children | Their original absolute paths | No | Expose this app's own data entries, excluding `files/LinuxSystem`. |
| App data directory | `/opt/zerostudio/app` | No | Compatibility alias; not an alias for all of Android `/data`. |

The Android root directory `/` is never bound into the guest. The app cannot assume it
can enumerate or read the entire Android filesystem.

The complete Android `/data` partition is never mounted. The provider derives the
application data directory from the supplied Android `filesDir` path and maps its
existing immediate children at their original absolute paths. For the `files` child,
it maps individual entries but excludes `LinuxSystem`, because that directory contains
the active Rootfs. This avoids binding the directory that contains the guest Rootfs
back into the guest. The compatibility alias at `/opt/zerostudio/app` remains optional.

## Pseudo-filesystems

Host `/proc`, `/sys` and `/dev` are optional explicit user-space binds to the same
guest paths. They are not kernel mount operations and do not bypass Android process or
device-node permissions. Their absence must not block Rootfs startup. PRoot/PRORoot
process, device and descriptor adaptations remain explicit and may add narrower binds
such as the random-device compatibility mapping. These pseudo-filesystems must not be
treated as ordinary writable Android directories.

## Identity and permissions

- The PRoot/PRORoot child process inherits the Android app process credentials from the
  operating system. The mount layer does not call `setuid`, `setgid`, `setgroups`,
  `chmod` or `chown` on host paths.
- Supplementary groups are not fabricated by the guest mount layer. They remain those
  assigned to the app process by Android.
- Guest `-0` behavior is a user-space root identity emulation for the Linux guest. It
  does not make the Android process UID 0 and does not bypass Android DAC or SELinux.
- A guest read or write succeeds only when the corresponding host operation is allowed
  for the Android app process and the filesystem permits it.
- A read-only Android system partition remains read-only because of host filesystem
  policy; the bind mapping does not turn it writable.
- Scoped Storage, URI grants and runtime permissions are not bypassed by PRoot-style
  path translation. SAF document URIs are not ordinary filesystem paths and need a
  separate descriptor/document-provider integration.
- A host source that is unavailable or unreadable is skipped when optional. A required
  source fails launch with an explicit error. The append result reports skipped paths
  and reasons for callers that want to surface diagnostics.

## Path handling

Host source paths are made absolute and lexically normalized, but are not canonicalized.
This preserves Android path aliases such as `/system` and `/sdcard` instead of
silently replacing them with a symlink target such as `/` or another storage path.
Guest destinations must be absolute, cannot be `/`, cannot contain NUL or `..`, and
must resolve inside the selected Rootfs directory.

## Shell and executable compatibility

Mapping Android `/system` makes host files visible; it does not make Android executables
interchangeable with Linux guest executables. Android binaries commonly depend on
Bionic, Android linker configuration, Android-specific libraries and platform
interfaces. The default guest command search path should therefore resolve Linux guest
binaries first. A host Android shell or `su` command must be exposed through an explicit
host-command capability and must not be inferred from a successful directory bind.
