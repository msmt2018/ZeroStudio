# proroot Runtime Integration

## Upstream and packaging

- Upstream: https://github.com/coderredlab/proroot
- Pinned release: \`v1.2.8\`
- Supported ABI: \`arm64-v8a\` only
- Minimum Android version: API 26 (Android 8.0)
- Runtime model: rootless userspace translation; it does not grant Android root privileges.
- The upstream project does not publish its implementation source. ZeroStudio treats these binaries as opaque third-party artifacts.

The five unmodified release artifacts are fetched by \`terminal/runtime/build.gradle.kts\` during the Android build and SHA-256 checked before entering the generated JNI library source set. No opaque binaries are committed to this repository.

| Component | SHA-256 |
|---|---|
| \`libproroot.so\` | \`a4e74d75b66cdc02b080adfe863dbf9951c3b30610d77beddc95488d5fe5de01\` |
| \`libproroot-runtime.so\` | \`8c47a0a7db32d84c179ebb5bf3640f655a3181860ece5886ae44d92858730c34\` |
| \`libproroot-bridge.so\` | \`1c5bc9537a270e8bf8b1c70222813f57b60b828bfb5503ddf8fe37685092de2f\` |
| \`libproroot-linker.so\` | \`51a0ec5bfed00e572a0de09e22d9057e2befc386b78e426613d3e0ab03f4ecee\` |
| \`libproroot-stub-loader.so\` | \`06c6624db3bdc45b9ced151cd781df439a37b47731d244b93e9d6a58cd48cde0\` |

## Runtime installation

At session startup, \`ProRootRuntime.installFromPackage()\` copies the five packaged artifacts from Android's native library directory to the app-private directory:

\`files/runtime/proroot/v1.2.8/\`

Every copied component is SHA-256 verified again and made executable. All five components remain in one directory because the launcher auto-discovers its companions there.

## Backend selection

PRoot is the default backend for new installations and existing preferences without a valid backend value.

- `proot`: default; runs as the Android application UID and does not require device root.
- `proroot`: optional ARM64 backend; requires API 26+ and the pinned, verified v1.2.8 package.
- `chroot`: reserved in the UI but disabled. A production implementation must first provide root detection, mount-namespace isolation, validated bind mappings, deterministic unmount/cleanup, and an auditable permission boundary. It must not be selected or silently treated as PRoot before those pieces are implemented and device-tested.

During Ubuntu/Debian Rootfs installation, the user chooses PRoot or proroot. The choice is persisted as the default backend. It can later be changed from Terminal Settings without reinstalling the Rootfs. PRoot remains selected by default unless the user explicitly chooses proroot.

The current integration intentionally limits the proroot launcher to Ubuntu/Debian sessions. Alpine and Arch continue using their existing PRoot launchers until equivalent compatibility testing is complete.

## CLI compatibility

The upstream proroot CLI documents \`-r\`, \`-w\`, \`-b\`, \`-0\`, and \`--link2symlink\`. PRoot-specific options such as \`--kill-on-exit\`, \`--sysvipc\`, \`-E\`, and \`-L\` are not passed to proroot. Runtime-specific launch branches are used for extraction, bootstrap and the interactive shell.

Bind mounts are restricted to paths needed by the terminal session: \`/dev\`, \`/proc\`, \`/sys\`, app-visible storage, the ZeroStudio prefix, shared development tools and the guest temporary directory.

## Security and audit boundaries

- The runtime is not chroot, a VM, or a kernel security boundary. Guest processes still execute under the Android application UID and inherit the app's granted access.
- Fake-root (\`-0\`) changes guest-visible identity only; it does not grant host root.
- Do not bind the entire Android filesystem or expose unrelated app-private data.
- Do not pass user-provided shell fragments into launcher argument construction. Bind source/destination paths must be validated and quoted as individual arguments.
- The proprietary upstream binaries are unmodified. The upstream license permits redistribution only as part of a complete application package, requires this license notice and requires attribution to “proroot” in an app description, About/Settings screen or third-party notices.

## Validation status

Build-time artifact integrity is enforced by SHA-256. This does not replace runtime validation. Device validation is still required for:
- shell startup and terminal PTY interaction;
- Ubuntu 22.04/24.04 and Debian 12/13 ARM64;
- apt/dpkg bootstrap, glibc loader resolution and shared libraries;
- bind mount visibility, \`/proc/self/fd\`, \`/dev/shm\` and temporary-file semantics;
- child process creation, signals, job control and package-manager workloads.

PR CI status must be checked before treating this integration as release-ready.
