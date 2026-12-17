# Terminal Environment Integration

## 1. Source of truth

Terminal uses `com.zerostudio.idea.utils.Environment` from `:core:common` as the single source for IDE-managed host toolchain locations and environment variables.

The shared environment includes:

- Core compiler/build variables: `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_USER_HOME`, `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT`, `ANDROID_NDK`, `NDK_HOME`, `CMAKE_HOME`, `CMAKE_ROOT`, `CMAKE_BIN`, `PROTOC_HOME`, `PROTOC_BIN`, `KOTLINC_HOME`, `KOTLIN_LSP_HOME`, `GRADLE_USER_HOME`, `ANDROIDIDE_TOOLCHAIN_PATH`, `ANDROIDIDE_GUEST_SYSTEM_PATH`, the canonical host `PATH`, and Terminal runtime paths (`ANDROIDIDE_TERMINAL_PREFIX`, `ANDROIDIDE_TERMINAL_BIN_DIR`, `ANDROIDIDE_TERMINAL_LIB_DIR`, `ANDROIDIDE_TERMINAL_LD_LIBRARY_PATH`, `ANDROIDIDE_TERMINAL_INSTALLER_LD_LIBRARY_PATH`).
- Project/storage variables: `PROJECTS`, `PROJECTS_DIR`, `ANDROIDIDE_ROOT`, `ANDROIDIDE_PREFIX`, `ANDROIDIDE_HOME_DIR`, `ANDROIDIDE_TMPDIR`, `ANDROIDIDE_BIN_DIR`, `ANDROIDIDE_LIB_DIR`, `REALM_DB_DIR`, `MAVEN_REPOSITORY`, `PROJECTS_JAVA2KOTLIN_BAK`.
- IDE/runtime paths: `ANDROIDIDE_HOME`, `ANDROIDIDE_UI`, `COMPOSE_HOME`, `PLUGIN_HOME`, `ANDROID_JAR`, `TOOLING_API_JAR`, `INIT_SCRIPT`, `AAPT2`, `JAVA`, `BASH_SHELL`, `LOGIN_SHELL`, Kotlin LSP launcher/library/configuration paths, `ANDROIDIDE_PROPERTIES`, `FORMAT_KOTLIN_KTFMT`, and `PLUGIN_API_JAR`.
- Host-only aliases: `ANDROIDIDE_HOST_HOME`, `ANDROIDIDE_HOST_TMPDIR`, `ANDROIDIDE_HOST_LD_LIBRARY_PATH`. `LD_LIBRARY_PATH` remains scoped to the Android host/PRoot helper and is cleared inside Linux guests.

Call `Environment.init(applicationContext)` before reading these paths. `Environment.putEnvironment(map, failsafe)` copies the canonical values into a per-process environment map. It does not mutate the Android process environment with `setenv`.

## 2. Runtime layering

### Terminal app sessions

`MkSession` in `terminal:app` is the authoritative integration point for terminal sessions. It starts from `Environment.putEnvironment()`, then overlays the existing Terminal/PRoot runtime contract. The final map is serialized to the `TerminalSession` process environment and also written to `dev-environment/env.d/sessions/<session-id>.sh` for the guest login shell:

- Android runtime and package metadata
- Terminal runtime `PREFIX`, local helper binary/library directories and PRoot linker are resolved from the `ANDROIDIDE_TERMINAL_*` values emitted by `Environment`
- per-session `PROOT_TMP_DIR`
- Terminal-specific `HOME`, `TMPDIR`, `TERM`, `LANG`
- RootFS identity and pending-command overrides

The final environment is serialized from a keyed map, so a later layer replaces an earlier value instead of creating duplicate `NAME=value` entries.

### RootFS propagation

- Alpine, Alpine Root, Arch, Arch Root, Ubuntu, Ubuntu Root, Debian and Debian Root sessions all mount the same app-owned `dev-environment` directory at `/opt/zerostudio`.
- `MkSession` regenerates `env.d/sessions/<session-id>.sh` for each new session from the complete Environment-backed session map, using shell-safe single-quote escaping.
- Alpine and Arch source the session-specific file through `TERMIX_ENV_FILE` for both interactive shells and command-mode init invocations. Ubuntu sources the same path after its existing `activate.sh` and guest login-profile setup. Debian host/root launchers source it after the guest login profile has initialized. Session-specific files prevent concurrent terminal tabs from overwriting one another.
- The init scripts are refreshed from the APK assets on each session creation; an older on-disk launcher cannot silently bypass the new environment integration.
- The generated file imports all core variables, then restores guest-native `HOME=/root`, `TMPDIR=/tmp`, and guest `LD_LIBRARY_PATH` behavior. The original host paths remain available as toolchain variables; Android loader paths are not allowed to replace the Linux guest loader path.

## 3. Host / guest isolation

The core environment describes Android-host toolchain locations. It must not replace a Linux distribution's own runtime:

- Ubuntu startup sets guest `HOME=/root`, guest system `PATH` and guest libc behavior; its activation script can retain the injected IDE toolchain paths.
- PRoot helper libraries remain in Terminal's `local/lib` loader path. The core host `LD_LIBRARY_PATH` is deliberately not forwarded as the guest loader path.
- Alpine and Arch retain their own guest initialization and shell behavior.
- Debian Bookworm uses the archive URLs and SHA-256 values declared by the [Termux proot-distro Debian plugin at v4.17.3](https://github.com/termux/proot-distro/blob/v4.17.3/distro-plugins/debian.sh); that plugin pins the Bookworm v4.7.0 rootfs release archives for ARM64, ARMv7 and x86_64. The downloader and installer both verify the upstream SHA-256 before installation. XZ decompression is streamed directly into PRoot's `tar` process to avoid a second uncompressed archive on device storage.
- Root and non-root modes continue to select their existing startup scripts and privilege paths.

Host paths exposed to a guest are usable only where the corresponding host directory is already reachable through the existing PRoot bind mounts. This integration does not claim that an uninstalled JDK/SDK/NDK is present or that every guest distribution supports every host binary.

## 4. Build wiring

- `:terminal:app` declares a direct `:core:common` dependency. Its `MkSession` is the sole integration point for the app's RootFS terminal sessions.
- `terminal:shared` shell environment implementations are intentionally unchanged; this integration does not assume that `terminal:app` routes sessions through them.

## 5. Verification checklist

- Compile `:terminal:app` for Debug and Release.
- Verify every RootFS (Alpine/Arch/Ubuntu/Debian, root and non-root) loads `env.d/sessions/<session-id>.sh`, retains all core toolchain variables, and restores guest `HOME`, `TMPDIR`, PATH and loader semantics.
- Verify Alpine/Arch/Ubuntu/Debian startup scripts still execute and pending command variables override defaults exactly once.
