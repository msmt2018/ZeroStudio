# Terminal Environment Integration

## Runtime ownership

The legacy `:terminal:app` module has been removed. Its `MkSession`-based
integration description and app-owned instrumentation task are historical and
must not be used by current builds.

The maintained integration boundary is:

- `:core:common` owns the canonical IDE host environment contract through
  `Environment.init(applicationContext)` and `Environment.putEnvironment(map, failsafe)`.
- `:terminal:runtime` owns Rootfs deployment, session creation, PTY process
  lifecycle, per-session environment composition and guest startup.
- `:terminal:shared` provides shared terminal environment/runtime primitives.
- `:terminal:ui` and `:terminal:standalone` consume Runtime contracts; they do
  not own an independent Termux session stack.

## Environment contract

The shared environment may expose IDE-managed host toolchain locations such as
`JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_NDK_HOME`,
`CMAKE_HOME`, `GRADLE_USER_HOME`, `KOTLINC_HOME`, and the canonical host
`PATH`, together with project and IDE storage locations.

Call `Environment.init(applicationContext)` before reading those values.
`Environment.putEnvironment(map, failsafe)` copies canonical values into a
per-process map; it does not mutate the Android process environment with
`setenv`.

Runtime session construction must overlay guest-specific values after importing
the host contract. In particular, guest `HOME`, `TMPDIR`, `PATH`, and
`LD_LIBRARY_PATH` must retain the selected distribution's semantics. Android
Bionic loader paths must never replace the Linux guest loader path.

## Host and guest isolation

- Host paths are visible to a guest only through explicitly approved Runtime
  bind mappings.
- App-private data must not be exposed wholesale to a guest.
- Rootless PRoot/PRORoot sessions continue to execute under the Android
  application UID and granted permissions; guest fake-root does not grant host
  root.
- Per-session environment files must be isolated by session ID so concurrent
  terminal sessions cannot overwrite one another.

## Verification

The former `:terminal:app:connectedDebugAndroidTest` task no longer exists.
Runtime-owned instrumentation coverage for Debian/Ubuntu guest environment
propagation and session startup remains a required device-validation item.