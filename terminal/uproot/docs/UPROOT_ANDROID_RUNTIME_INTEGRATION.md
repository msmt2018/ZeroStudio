# ZeroStudio uProot Runtime Integration

## Backend contract

The persisted backend id is `uproot`. It is an unprivileged, interactive Rootfs backend and is registered by `:terminal:runtime`. The backend starts the ABI-matched static ELF directly from Android's extracted `nativeLibraryDir`; it does not use PRoot, a dynamic-linker launcher, `System.loadLibrary()`, or a second PTY implementation.

`libuproot.so` is an executable ET_EXEC payload whose filename is chosen to make AGP extract it per ABI. It is not a JNI shared library. Runtime validates its ELF class and machine before launch.

## CLI option contract

The Runtime session API carries uProot options in `backendArguments`, separately from the guest command. The native option set is preserved. Runtime-owned Rootfs/workdir options are verified and removed; short options are normalized only where needed for safe path ownership and value parsing.

| Upstream option family | Runtime behavior |
| --- | --- |
| `-r`, `--rootfs` | Runtime owns the selected Rootfs. A caller may repeat the option only when its canonical path equals the selected Rootfs; the duplicate is removed before launch. |
| `-w`, `--workdir`, `--cwd`, `--pwd` | Runtime owns the guest working directory. A repeated option is accepted only when it resolves to the selected guest directory. |
| `-b`, `--bind`, `-m`, `--mount` | Passed through as bind specifications. Attached and bundled short forms are normalized; Android host mappings are appended as additional binds. |
| `-0`, `--root-id`, `-i`, `--change-id` | Passed through. Attached/bundled `-i` values normalize to `--change-id`. Runtime defaults to virtual root identity unless the session explicitly selects a non-root identity. |
| `-k`, `--kernel-release`, `--hostname` | Passed through. Attached/bundled `-k` values normalize to `--kernel-release`. |
| `-e`, `--env`, `--keep-env` | Passed through; attached/bundled `-e` is normalized. Runtime session environment entries are added as repeatable `--env` values. Host GPU variables remain host-side. |
| `-l`, `--link2symlink`, `--no-link2symlink`, `--sysvipc`, `--no-sysvipc`, `--ashmem-memfd`, `--shm-helper`, `--kill-on-exit`, `-H`, `-L` | Passed through. Runtime enables `--kill-on-exit` by default to keep child processes within the session lifecycle. |
| `-p`, `--port`, `--port-offset`, `-n`, `--netcoop`, `--host-abstract`, `--no-host-abstract`, `--pid1` | Passed through. Short optional port and verbosity values support attached, separate and bundled forms. |
| `--upper`, `--lower`, `--ephemeral`, `--diff`, `--export-diff` | Passed through for OverlayFS, ephemeral sessions, diff inspection, and diff export. |
| `--anti-lmkd`, `--oom-adj`, `--fake-ram`, `--hard-ram`, `--fake-cpus`, `--cpu-pin`, `--max-procs`, `--bg`, `--low-prio` | Passed through for resource virtualization and scheduling controls. |
| `--gpu[=auto|1|on|gles|uproot|memfd|turnip|panvk|drm|vdrm|virgl|venus|off|0|none]` | Passed through after ABI/libc asset validation. `off`, `0` and `none` do not require GPU assets. VDRM modes do not require the guest EGL ICD. |
| `--gpu-sock`, `--gpu-lib`, `--gpu-vk-icd` | Passed through. `--gpu-sock` alone enables automatic GPU mode and can bypass the sidecar; effective mode follows native option order. `--gpu-lib` and `--gpu-vk-icd` are rejected when no GPU mode is selected and ignored when the final mode is off. Relative custom paths resolve against the session working directory. |
| `--no-recvmsg-trap`, `--no-fast-svc`, `-v`, `--verbose`, `-V`, `--version`, `--about`, `-h`, `--help`, `--usage` | Passed through. Help/version options intentionally exit the session after printing their output. |

The `--` delimiter and guest command are owned by Runtime. Supply the guest command through the separate `command` field; Runtime appends exactly one delimiter and then the command. Unknown options fail closed before starting the process. Rootfs/workdir overrides that do not match the session are rejected. Runtime enforces native limits of 64 total bind mounts (including Android mounts), 64 extra environment entries, and 16 lower directories.

## Android host mounts

uProot initializes `/dev`, `/proc`, `/sys`, and `/dev/shm` itself; Runtime does not add duplicate binds for them.

Runtime reuses the existing Android host mount contract. System partitions such as `/system`, `/apex`, `/vendor`, `/product`, `/odm`, and `/system_ext` are read-only. `/storage` and `/sdcard` retain the Android app UID's actual access rights. Under `/data`, only app-accessible directories already described by the shared mount provider are exposed; Runtime does not recursively bind the entire Android `/data` tree, which would expose unrelated app data and the installed Rootfs recursively.

For a Bionic guest Rootfs, the guest's own system partitions are retained rather than being over-mounted by the Android host's `/system` and `/apex`.

## GPU artifact matrix

The uProot GPU Makefile remains the source of truth for all GPU outputs. Gradle invokes its targets for each Android ABI and packages every output in the matching `lib/<abi>/` directory.

| Source output | APK ABI payload | Guest role |
| --- | --- | --- |
| `uproot-gpud` | `libuproot-gpud.so` | Android/Bionic sidecar executable. It is executed by uProot; it is never loaded with `System.loadLibrary()`. |
| `libEGL_uproot.so.0` | `libEGL_uproot.so` | glibc guest EGL/GLES ICD. |
| `libEGL_uproot_musl.so.0` | `libEGL_uproot_musl.so` | musl guest EGL/GLES ICD. |
| `libEGL_uproot_bionic.so.0` | `libEGL_uproot_bionic.so` | Bionic guest EGL/GLES ICD. |
| `libvulkan_uproot.so` | `libvulkan_uproot.so` | glibc guest Vulkan ICD. |
| `libvulkan_uproot_musl.so` | `libvulkan_uproot_musl.so` | musl guest Vulkan ICD. |
| `libvulkan_uproot_bionic.so` | `libvulkan_uproot_bionic.so` | Bionic guest Vulkan ICD. |
| `libuproot_mediacodec.so` | `libuproot_mediacodec.so` | glibc guest MediaCodec API library. |
| `libuproot_mediacodec_musl.so` | `libuproot_mediacodec_musl.so` | musl guest MediaCodec API library. |
| `libuproot_mediacodec_bionic.so` | `libuproot_mediacodec_bionic.so` | Bionic guest MediaCodec API library. |
| `uproot_drv_video.so` | `uproot_drv_video.so` | glibc VA-API driver. |
| `uproot_drv_video_musl.so` | `uproot_drv_video_musl.so` | musl VA-API driver. |
| `uproot_drv_video_bionic.so` | `uproot_drv_video_bionic.so` | Bionic VA-API driver. |

The `.so.0` EGL SONAMEs are stored in APK as `.so` files because Android's JNI library packaging extracts `.so` names. The uProot asset resolver probes the matching `.so` alias when the upstream `.so.0` name is absent. The sidecar is similarly packaged as `libuproot-gpud.so` and discovered by the updated asset probe.

Runtime identifies musl guests from their `ld-musl-*.so.1` interpreter and Bionic guests from their guest linker/system markers; other Linux Rootfs images use the glibc variant. The selected MediaCodec library is bound under its canonical guest loader name (`/usr/lib/libuproot_mediacodec.so`, or the Bionic system library directory). The selected VA-API driver is bound at `/usr/lib/.uproot/uproot_drv_video.so`, matching the environment path exported by uProot.

The uProot core starts `uproot-gpud` itself, passes the readiness and parent-watch descriptors, and reaps the sidecar on exit. It also exports the exact private socket path as guest `UPROOT_GPU_SOCK`; the MediaCodec bridge, EGL/Vulkan ICDs and VA-API driver therefore connect to the same sidecar socket that VFS redirects. Runtime's existing PTY process-group cleanup and uProot's `--kill-on-exit` policy own session termination; no independent sidecar service or process pool is created.

## Build and verification

`:terminal:uproot:buildUprootAndroidBinaries` uses the NDK version supplied by the existing `com.zerostudio.idea.android-sdk` convention plugin and its `BuildConfig.ndkVersion`. NDK Clang/LLD builds the static uProot executable and Bionic sidecar/ICDs; the upstream GPU Makefile builds glibc and musl guest ICD variants through Zig cross-compiler wrappers. Gradle validates ELF type and machine before adding artifacts to generated JNI libraries.

The `uProot Android NDK and GPU` workflow verifies the core ELF, every GPU artifact for arm64-v8a/armeabi-v7a/x86_64, Runtime unit tests, and the final APK contents. CI success is required before treating the integration as verified.
