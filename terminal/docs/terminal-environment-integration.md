# Terminal Environment Integration

## 1. Source of truth

Terminal uses `com.zerostudio.idea.utils.Environment` from `:core:common` as the single source for IDE-managed host toolchain locations and environment variables.

The shared environment includes:

- Core compiler/build variables: `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_USER_HOME`, `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT`, `ANDROID_NDK`, `NDK_HOME`, `CMAKE_HOME`, `CMAKE_ROOT`, `CMAKE_BIN`, `PROTOC_HOME`, `PROTOC_BIN`, `KOTLINC_HOME`, `KOTLIN_LSP_HOME`, `GRADLE_USER_HOME`.
- Project/storage variables: `PROJECTS`, `PROJECTS_DIR`, `ANDROIDIDE_ROOT`, `ANDROIDIDE_PREFIX`, `ANDROIDIDE_HOME_DIR`, `ANDROIDIDE_TMPDIR`, `ANDROIDIDE_BIN_DIR`, `ANDROIDIDE_LIB_DIR`, `REALM_DB_DIR`, `MAVEN_REPOSITORY`, `PROJECTS_JAVA2KOTLIN_BAK`.
- IDE/runtime paths: `ANDROIDIDE_HOME`, `ANDROIDIDE_UI`, `COMPOSE_HOME`, `PLUGIN_HOME`, `ANDROID_JAR`, `TOOLING_API_JAR`, `INIT_SCRIPT`, `AAPT2`, `JAVA`, `BASH_SHELL`, `LOGIN_SHELL`, Kotlin LSP launcher/library/configuration paths, `ANDROIDIDE_PROPERTIES`, `FORMAT_KOTLIN_KTFMT`, and `PLUGIN_API_JAR`.
- Host-only aliases: `ANDROIDIDE_HOST_HOME`, `ANDROIDIDE_HOST_TMPDIR`, `ANDROIDIDE_HOST_LD_LIBRARY_PATH`. `LD_LIBRARY_PATH` remains scoped to the Android host/PRoot helper and is cleared inside Linux guests.

Call `Environment.init(applicationContext)` before reading these paths. `Environment.putEnvironment(map, failsafe)` copies the canonical values into a per-process environment map. It does not mutate the Android process environment with `setenv`.

## 2. Runtime layering

### Android shell

`AndroidShellEnvironment.getEnvironment()` initializes and imports the core environment first. Android shell defaults are then applied for `HOME`, `PATH`, `TMPDIR`, `TERM`, locale and Android runtime variables.

This ordering is intentional: core toolchain variables are inherited, while Android shell semantics retain control over colliding shell variables.

### Termux shell

`TermuxShellEnvironment` extends the Android environment and retains Termux-owned `HOME`, `PREFIX`, `TMPDIR` and binary search order.

For non-failsafe sessions, PATH order is:

1. Termux `$PREFIX/bin`
2. Core `JAVA_HOME/bin`
3. Core Android SDK `cmdline-tools/latest/bin`

On Android 7 and later, `LD_LIBRARY_PATH` remains unset for normal Termux sessions so Termux binaries can use their ELF RUNPATH.

### Terminal app sessions

`MkSession` in `terminal:app` is the authoritative integration point for terminal sessions. It starts from `Environment.putEnvironment()`, then overlays the existing Terminal/PRoot runtime contract. The final map is serialized to the `TerminalSession` process environment and also written to `dev-environment/env.d/terminal-session.sh` for the guest login shell:

- Android runtime and package metadata
- Terminal `PREFIX`, local helper binary directory and PRoot linker
- per-session `PROOT_TMP_DIR`
- Terminal-specific `HOME`, `TMPDIR`, `TERM`, `LANG`
- RootFS identity and pending-command overrides

The final environment is serialized from a keyed map, so a later layer replaces an earlier value instead of creating duplicate `NAME=value` entries.

### RootFS propagation

- Alpine, Alpine Root, Arch, Arch Root and Ubuntu sessions all mount the same app-owned `dev-environment` directory at `/opt/zerostudio`.
- `MkSession` regenerates `env.d/terminal-session.sh` for each new session from the complete Environment-backed session map, using shell-safe single-quote escaping.
- Alpine and Arch source that file from their guest init scripts. Ubuntu's existing `activate.sh` loads every `env.d/*.sh` file, so it consumes the same generated file without a distro-specific copy.
- The init scripts are refreshed from the APK assets on each session creation; an older on-disk launcher cannot silently bypass the new environment integration.
- The generated file imports all core variables, then restores guest-native `HOME=/root`, `TMPDIR=/tmp`, and guest `LD_LIBRARY_PATH` behavior. The original host paths remain available as toolchain variables; Android loader paths are not allowed to replace the Linux guest loader path.

## 3. Host / guest isolation

The core environment describes Android-host toolchain locations. It must not replace a Linux distribution's own runtime:

- Ubuntu startup sets guest `HOME=/root`, guest system `PATH` and guest libc behavior; its activation script can retain the injected IDE toolchain paths.
- PRoot helper libraries remain in Terminal's `local/lib` loader path. The core host `LD_LIBRARY_PATH` is deliberately not forwarded as the guest loader path.
- Alpine and Arch retain their own guest initialization and shell behavior.
- Root and non-root modes continue to select their existing startup scripts and privilege paths.

Host paths exposed to a guest are usable only where the corresponding host directory is already reachable through the existing PRoot bind mounts. This integration does not claim that an uninstalled JDK/SDK/NDK is present or that every guest distribution supports every host binary.

## 4. Build wiring

- `:terminal:shared` already depends on `:core:common` and can import the shared Environment from Android/Termux shell implementations.
- `:terminal:app` declares a direct `:core:common` dependency because `MkSession` now imports and uses the same API directly.

## 5. Verification checklist

- Compile `:terminal:shared` and `:terminal:app` for Debug and Release.
- Verify Android shell receives core JDK/SDK/NDK/CMake/Kotlin/Gradle variables.
- Verify Termux PATH ordering and that normal Android 7+ sessions do not receive `LD_LIBRARY_PATH`.
- Verify failsafe Termux sessions do not receive the non-failsafe PATH/TMPDIR overrides.
- Verify Android mode PATH includes available IDE toolchain binaries.
- Verify every RootFS (Alpine/Arch/Ubuntu, root and non-root) loads `env.d/terminal-session.sh`, retains all core toolchain variables, and restores guest `HOME`, `TMPDIR`, PATH and loader semantics.
- Verify Alpine/Arch startup scripts still execute and pending command variables override defaults exactly once.
