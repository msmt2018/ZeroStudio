# Contributing to ZeroStudio

Thank you for contributing to ZeroStudio. This guide describes the supported development environment, the repository's current APK CI workflow, local build and test procedures, device validation, and common troubleshooting steps.

Before making a change, read the [Code of Conduct](./CODE_OF_CONDUCT.md), the repository [README](./README.md), and the relevant documentation under [docs/](./docs/).

> **Keep this guide aligned with the repository.** The authoritative build inputs are the Gradle wrapper, version catalog, build logic, native build scripts, and [Build Android APK workflow](./.github/workflows/build-apk.yml). When one of those changes, update this guide in the same change. Values below describe the current `main` branch; do not copy them into module build files as new independent version declarations.

## 1. Quick start

The recommended host is **Ubuntu 24.04 LTS, x86_64**. The CI workflow uses Ubuntu 24.04, Zulu JDK 21, Gradle 9.6.0, Android SDK Platform 37.1, Android Build Tools 37.0.0, NDK 29.0.14206865, CMake 3.22.1 and 3.31.1, Node.js 22, and Bun.

At a minimum, install:

- Git (including Git LFS if a dependency or checked-out asset requires it).
- JDK 21.
- Android SDK command-line tools and Android Platform/Build Tools listed in [the CI toolchain](#2-current-build-toolchain).
- The exact NDK and CMake versions listed below.
- Python 3, `protoc`, Node.js 22, Bun, and pnpm for the web UI and native build workflow.

Clone the repository with its submodules:

```bash
git clone --recurse-submodules https://github.com/msmt2018/ZeroStudio.git
cd ZeroStudio

git submodule update --init --recursive
```

Check the wrapper and Java runtime:

```bash
java -version
./gradlew --version
```

On Linux, if the wrapper is not executable:

```bash
chmod +x ./gradlew
```

Open the repository root (the directory containing `settings.gradle.kts`) in Android Studio, allow Gradle sync to finish, then build:

```bash
./gradlew assembleDebug --stacktrace
```

The main application module is `:core:app`. For a focused build:

```bash
./gradlew :core:app:assembleDebug --stacktrace
```

The full repository build can be resource-intensive. Start with a focused task when diagnosing an issue.

## 2. Current build toolchain

The following table is taken from the current APK workflow and repository configuration. CI is the reference for the complete reproducible APK build environment.

| Component | Current value / requirement | Notes |
|---|---|---|
| CI operating system | Ubuntu 24.04 | GitHub-hosted `ubuntu-24.04` runner |
| Host architecture | Linux x86_64 | Recommended for the Android SDK and NDK host tools |
| JDK for normal build | Zulu JDK 21 | Same major version as APK CI |
| Legacy test runtime | JDK 17 | Used by legacy Gradle Tooling API fixtures in the tests job |
| Gradle wrapper | 9.6.0 | Use `./gradlew`, not an arbitrary system Gradle |
| Android Gradle Plugin | 9.5.0 | Declared in `gradle/libs.versions.toml` |
| Android SDK platform | API 37.1 | CI installs `platforms;android-37.1` |
| Android Build Tools | 37.0.0 | CI installs `build-tools;37.0.0` |
| NDK | 29.0.14206865 | Exact revision; do not substitute another NDK |
| Android SDK CMake | 3.22.1 and 3.31.1 | Both are installed by CI |
| Native helper CMake | 3.31.1 | The PuppyGit native build script uses this version |
| Protocol Buffers compiler | System `protoc` | Installed from Ubuntu packages |
| Python | Python 3 | Used by build helpers and CMake installation |
| Node.js | 22 | Used by the web UI and verification workflow |
| Bun | CI installs the current `latest` channel | Used for `core/chatai/web-ui` dependency installation in the APK job |
| pnpm | Installed globally by CI | Used by Gradle web UI tasks and the tests job |

The project build logic centralizes Android SDK/NDK settings. The current project configuration uses compile SDK 37, minimum SDK 26, target SDK 37, and NDK 29.0.14206865. CI additionally installs the API 37.1 platform package because the current build has an API 37.1/AAR metadata requirement. Do not “fix” this difference by independently changing SDK versions in individual modules; update the central build configuration and CI together if a toolchain migration is intended.

### 2.1 Recommended workstation hardware

These are practical development recommendations, not hard-coded Gradle requirements:

| Resource | Practical baseline | Recommended for full builds |
|---|---|---|
| CPU | 4 modern 64-bit cores | 8 or more cores |
| RAM | 16 GB | 32 GB or more |
| Free disk | 40 GB | 80–120 GB SSD space |
| Storage | SSD | NVMe SSD |
| Network | Stable broadband access | Reliable access to Google Maven, Maven Central, GitHub, and npm registries |

A 8 GB machine may open the project and run small tasks, but a full Android + Kotlin + C/C++ build can exhaust memory or spend substantial time swapping. Reduce Gradle workers and build one target at a time on constrained machines. Do not blindly increase heap sizes beyond physical memory.

### 2.2 Android Studio

Install a current stable Android Studio release that supports the repository's AGP 9.5.0 and Gradle 9.6.0 combination. Use the JDK 21 runtime for Gradle. Android Studio's bundled JetBrains Runtime is convenient only when it is JDK 21; otherwise set the Gradle JDK explicitly.

1. Download Android Studio from the [official Android Studio page](https://developer.android.com/studio).
2. Complete the first-run setup and install Android SDK Command-line Tools.
3. Open **Settings / Preferences → Build, Execution, Deployment → Build Tools → Gradle**.
4. Set **Gradle JDK** to JDK 21.
5. In **SDK Manager → SDK Platforms**, install Android API 37.1.
6. In **SDK Manager → SDK Tools**, install Android SDK Build-Tools 37.0.0, NDK (Side by side) 29.0.14206865, CMake 3.22.1 and CMake 3.31.1.
7. Accept the Android SDK licenses.
8. Sync the project from the repository root.

Do not set the Gradle JDK to an older Java runtime simply because an older Android Studio installation bundles it. A JDK mismatch commonly appears as an unsupported class-file version, an unsupported Java version, or a Gradle daemon startup failure.

### 2.3 Android SDK environment variables on Ubuntu

The examples below assume the SDK is installed under `$HOME/Android/Sdk`. If Android Studio chose another location, use that actual path.

Add to `~/.bashrc` (or the corresponding file for your shell):

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
```

Reload the shell and verify:

```bash
source ~/.bashrc
printf 'ANDROID_HOME=%s\\n' "$ANDROID_HOME"
command -v adb
command -v sdkmanager
```

Install the CI SDK packages:

```bash
sdkmanager --licenses
sdkmanager \
  "platforms;android-37.1" \
  "build-tools;37.0.0" \
  "ndk;29.0.14206865" \
  "cmake;3.22.1" \
  "cmake;3.31.1"
```

Verify the exact NDK revision:

```bash
grep -F "Pkg.Revision = 29.0.14206865" \
  "$ANDROID_HOME/ndk/29.0.14206865/source.properties"
test -f "$ANDROID_HOME/platforms/android-37.1/android.jar"
```

If `sdkmanager` is missing, install **Android SDK Command-line Tools (latest)** from Android Studio's SDK Manager. Do not download an unrelated old tools ZIP and place it in a directory named `latest`.

### 2.4 Ubuntu host packages

On Ubuntu 24.04, install the system tools used by the workflow:

```bash
sudo apt-get update
sudo apt-get install -y \
  git git-lfs zip unzip protobuf-compiler \
  python3 python3-pip python3-venv \
  wget curl build-essential pkg-config
git lfs install
```

Some native build dependencies are downloaded by the repository's build script. Keep the network available during the first native build.

### 2.5 Python CMake helper

The APK workflow installs CMake 3.31.1 through pip and writes its CMake package directory to `local.properties`. Reproduce that setup when the native build script cannot locate the SDK CMake binary:

```bash
python3 -m pip install --user cmake==3.31.1
CMAKE_DATA_DIR="$(python3 -c 'import cmake, os; print(os.path.join(os.path.dirname(cmake.__file__), "data"))')"
printf 'cmake.dir=%s\\n' "$CMAKE_DATA_DIR" >> local.properties
cmake --version
protoc --version
python3 --version
```

On Ubuntu 24.04, pip may reject system-wide installation into the externally managed Python environment. Prefer a virtual environment or the user installation shown above. If you use a virtual environment, activate it before running the native build script and write the corresponding CMake data path to `local.properties`.

Do not commit `local.properties`; it is machine-specific.

### 2.6 Node.js, Bun, and pnpm

The APK workflow uses Node.js 22, installs the current Bun release, and runs `bun install --frozen-lockfile` in `core/chatai/web-ui`. The tests job installs Node.js 22 and pnpm, then runs the frozen pnpm lockfile install because Gradle web UI tasks invoke pnpm.

Install Node.js 22 using a trusted Node version manager or the official Node.js distribution. Install Bun from [bun.sh](https://bun.sh/), then install pnpm:

```bash
node --version
bun --version
npm install --global pnpm
pnpm --version
```

Use the package manager and lockfile expected by the specific task. Do not regenerate or replace a lockfile merely to make a local install pass.

## 3. Configure and import the project in Android Studio

1. Clone the repository with recursive submodules.
2. Launch Android Studio and choose **Open**.
3. Select the repository root, not `core/app` or an individual module.
4. Wait for Gradle project import and dependency resolution.
5. If prompted, use the configured JDK 21 Gradle runtime.
6. Install missing SDK components through SDK Manager.
7. Resolve any local-only configuration (for example `local.properties`) without committing machine paths or credentials.
8. Select the `app` run configuration or create an Android App configuration for `:core:app`.
9. Select a connected Android device or a compatible emulator and run the app.

If Android Studio reports that the project uses an unsupported Gradle or AGP version, first update Android Studio to a release compatible with the versions declared by this repository. Do not downgrade the wrapper or AGP as a local workaround.

### 3.1 Local properties

`local.properties` is for local SDK and machine-specific paths. It is not a shared project configuration file. A typical SDK entry is:

```properties
sdk.dir=/home/your-user/Android/Sdk
```

The native helper may also need the pip CMake package path:

```properties
cmake.dir=/home/your-user/.local/lib/python3.x/site-packages/cmake/data
```

Use the actual path returned by Python on your machine. Never commit personal home directories, access tokens, signing keys, or other secrets.

## 4. Build from the command line

Always use the checked-in Gradle wrapper. It pins the Gradle distribution expected by the repository.

### 4.1 Common tasks

```bash
# List tasks
./gradlew tasks

# Build all default assemble variants
./gradlew assemble

# Debug APKs
./gradlew assembleDebug

# Release APKs
./gradlew assembleRelease

# Build only the main application module
./gradlew :core:app:assembleDebug

# Run JVM and Android local unit-test task selectors
./gradlew test testDebugUnitTest

# Run a module's lint task
./gradlew :core:app:lintDebug

# Inspect dependencies for a configuration
./gradlew :core:app:dependencies
```

A root task may configure or build many modules. When investigating a failure, prefer the narrowest task that reproduces it, then expand to the full build.

### 4.2 Memory-constrained builds

The repository's Gradle configuration allows a large JVM heap and disables parallel project execution. A workstation with less memory should reduce the number of workers and heap size for that invocation:

```bash
./gradlew :core:app:assembleDebug \
  --no-daemon \
  --max-workers=2 \
  -Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=768m" \
  --stacktrace
```

The command-line JVM argument overrides are temporary. Do not commit machine-specific performance tuning to shared Gradle files without measurements and review.

### 4.3 Build outputs

The application module is `:core:app`. Typical Android Gradle Plugin output locations are:

- Debug: `core/app/build/outputs/apk/debug/`
- Release: `core/app/build/outputs/apk/release/`

The CI workflow expects the following APK filenames:

- `app-arm64-v8a-debug.apk`
- `app-armeabi-v7a-debug.apk`
- `app-x86_64-debug.apk`
- `app-arm64-v8a-release.apk`
- `app-armeabi-v7a-release.apk`
- `app-x86_64-release.apk`

The exact output depends on the selected variant and ABI configuration. Verify that the expected files exist before distributing an APK. A successful Gradle task does not by itself prove that an APK is installable on every device.

### 4.4 Release builds and signing

A release build may require signing configuration or credentials that are intentionally unavailable in public CI. Never commit a keystore, passwords, signing properties, API keys, or private credentials. Use the project's documented local signing mechanism and GitHub Actions secrets where applicable. If signing is not configured, a release build may fail at the signing stage even when compilation succeeds.

## 5. Native code and PuppyGit dependencies

The `:core:git` module contains native components used by PuppyGit. The current APK workflow builds OpenSSL, libssh2, and libgit2 for the app's supported ABIs before invoking Gradle.

Run the repository helper from the root:

```bash
bash core/git/lib_build_scripts/build_native_libs.sh
```

The script currently uses:

- NDK 29.0.14206865.
- CMake 3.31.1.
- OpenSSL 4.1.1 (with the openssl-cmake integration pinned separately).
- libssh2 1.11.1.
- libgit2 1.9.7.
- Android API level 21 for these native library builds.
- ABI output directories `arm64-v8a`, `armeabi-v7a`, and `x86_64`.

The script downloads upstream source archives into a temporary build workspace under `$HOME/puppylibsbuild`, builds each ABI, and copies shared libraries into `core/git/src/main/jniLibs/`.

Useful checks:

```bash
find core/git/src/main/jniLibs -type f -name '*.so' -print | sort
file core/git/src/main/jniLibs/arm64-v8a/*.so
```

If native compilation fails:

1. Confirm `ANDROID_HOME` and `ANDROID_SDK_ROOT` point to the same SDK installation.
2. Confirm the exact NDK directory exists.
3. Confirm CMake 3.31.1 is selected by the script.
4. Check that the host has enough memory and free disk space.
5. Check network access to GitHub release/archive endpoints.
6. Remove only the affected temporary build directory if its cache is corrupt; do not delete source-controlled files or all Gradle caches as a first step.
7. Re-run the script and preserve the complete log.

Do not copy a shared library built for one ABI into another ABI directory. Check ELF architecture with `file` or `readelf -h`.

## 6. Web UI build

The ChatAI web UI is located at `core/chatai/web-ui`.

For the APK workflow, install dependencies using Bun and the committed lockfile:

```bash
cd core/chatai/web-ui
bun install --frozen-lockfile
cd ../../..
```

The repository's Gradle web UI tasks and the CI verification job also use pnpm. When a task invokes pnpm, install from the same directory with the frozen lockfile:

```bash
cd core/chatai/web-ui
pnpm install --frozen-lockfile
cd ../../..
```

Do not mix package managers in one dependency update. If package metadata changes, update the intended lockfile and explain why in the pull request.

## 7. GitHub Actions: Build Android APK

The workflow is [`.github/workflows/build-apk.yml`](./.github/workflows/build-apk.yml).

### 7.1 Triggers

- **Push to `main`:** runs the workflow for changes pushed to the main branch.
- **Pull request to `main`:** runs when one of the paths listed in the workflow's PR path filter changes. If you change build logic or a build-critical file, confirm that it is included in that filter; update the workflow when necessary.
- **Manual dispatch:** supports a selected build type, an optional custom Gradle task/argument string, and an optional separate verification task/argument string.

### 7.2 Jobs

**`build` job**

1. Checks out the repository and recursive submodules.
2. Validates Terminal launcher shell scripts with `bash -n`.
3. Installs Ubuntu build dependencies.
4. Configures Zulu JDK 21 and Gradle 9.6.0.
5. Installs Bun, Node.js 22, and pnpm.
6. Installs ChatAI web UI dependencies using Bun's frozen lockfile mode.
7. Installs Android API 37.1, Build Tools 37.0.0, NDK 29.0.14206865, and the required CMake versions.
8. Installs CMake 3.31.1 through pip and records `cmake.dir` in the runner's local properties.
9. Builds PuppyGit native libraries.
10. Runs the selected Gradle build command and uploads the Gradle diagnostic log even when the build fails.
11. Uploads the expected APK artifacts for supported default build modes.

**`tests` job**

Runs independently for normal push/PR builds and manual runs without a custom Gradle command. It configures JDK 21 and JDK 17 for the legacy Tooling API fixtures, installs Node.js/pnpm and Android native build dependencies, builds the native test dependencies, then runs JVM/Android unit-test selectors and checks for the composite build roots. A custom verification command can replace the default verification command.

The tests job is not the same as a full Android Lint pass. Run the relevant lint task explicitly when a change requires lint validation.

### 7.3 Manually dispatch a build

1. Open [Actions → Build Android APK](https://github.com/msmt2018/ZeroStudio/actions/workflows/build-apk.yml).
2. Select **Run workflow** and choose the intended branch (normally `main` for a main-branch verification).
3. Select `assembleDebug`, `assembleRelease`, or `assemble`.
4. Optionally enter a Gradle task/argument string, for example:
   - `:core:app:assembleDebug`
   - `:core:git:lintDebug`
   - `:java:lsp:testDebugUnitTest --tests com.example.MyTest`
5. Optionally set a focused verification command in the verification field.
6. Start the run and inspect both jobs and their logs.

A non-empty custom Gradle command overrides the selected build type. It is parsed as a whitespace-separated Gradle argument list, not executed as an arbitrary shell script. When a custom build command is supplied, the workflow skips the separate tests job and the standard named-APK upload conditions may not apply. If you need the normal APK artifacts, leave the custom command empty and select the intended build type.

### 7.4 Artifact behavior

- Push builds upload the three expected Debug APK artifacts.
- Manual `assembleDebug` uploads the three expected Debug APK artifacts.
- Manual `assembleRelease` uploads the three expected Release APK artifacts.
- Manual `assemble` attempts to upload both Debug and Release APK sets.
- The Gradle diagnostic log is uploaded with an `always()` condition, including on failure.

If the build succeeds but an APK upload fails, inspect the exact output path and filename. Do not treat a missing artifact as a successful release.

## 8. Testing and validation expectations

Run the smallest relevant test set first, then the broader checks needed by the change.

| Change area | Minimum validation to consider |
|---|---|
| Kotlin/JVM module | Relevant unit tests and compilation |
| Android library or app | Relevant compile task, unit tests, and lint where applicable |
| Compose UI | Compile, Compose/UI tests where available, and manual interaction checks |
| C/C++ or JNI | Native build for each affected ABI; inspect ELF architecture and linkage |
| Gradle build logic or version catalog | Gradle configuration/build-logic checks and at least one affected consumer build |
| Terminal scripts | `bash -n` plus relevant runtime/install test |
| ChatAI web UI | Frozen-lockfile dependency install and the relevant web UI build/test |
| Multi-module or cross-cutting change | Root build/test tasks and CI workflow |

For a device-facing change, record:

- Device manufacturer/model and Android version/API level.
- CPU ABI (`arm64-v8a`, `armeabi-v7a`, or `x86_64`).
- Build variant and commit SHA.
- Exact reproduction steps.
- Relevant logcat output, crash trace, and build logs.
- Whether the issue reproduces on a second device or emulator.

Do not report a test as passed if it was not run. Clearly separate static inspection, local compilation, CI results, and physical-device validation.

## 9. Device and emulator requirements

ZeroStudio is an Android application and the minimum Android platform level is API 26 (Android 8.0) in the current centralized build configuration. This is the app's declared minimum platform level, not a guarantee that every feature works identically on every API 26 device.

The APK workflow produces ABI-specific outputs for:

| ABI | Typical target |
|---|---|
| `arm64-v8a` | Modern 64-bit ARM Android phones and tablets; primary real-device validation target |
| `armeabi-v7a` | Compatible 32-bit ARM devices |
| `x86_64` | x86_64 Android emulators and compatible devices |

For useful validation, maintain access to at least one current ARM64 physical device. Where possible, also test an API 26+ device and an x86_64 emulator. Some native libraries, shell behavior, filesystem operations, terminal features, and vendor-specific Android restrictions differ across devices.

### 9.1 USB debugging

1. Enable Developer options on the device.
2. Enable USB debugging.
3. Connect the device and accept the RSA authorization prompt.
4. Verify the connection:

```bash
adb devices -l
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abi
```

If the device is not listed, check the USB cable and port, select File Transfer or the appropriate USB mode, authorize the host, and inspect Linux udev permissions. Restart the ADB server only after checking the connection:

```bash
adb kill-server
adb start-server
adb devices -l
```

Wireless debugging is also available on supported Android versions; follow the pairing flow shown by Android's Developer options.

### 9.2 Emulator acceleration

Use an x86_64 system image on an x86_64 Linux host where possible. Hardware acceleration depends on host CPU virtualization support and KVM availability. Check host virtualization support and the emulator's diagnostic output rather than assuming that every Linux machine can run an accelerated emulator.

A physical ARM64 device remains necessary for validating ARM64 native code and vendor-specific behavior.

## 10. Troubleshooting

### Gradle uses the wrong Java version

Symptoms include unsupported class-file versions, Gradle daemon startup errors, or an AGP Java requirement error.

- Run `java -version` and `./gradlew --version`.
- Set Android Studio's **Gradle JDK** to JDK 21.
- Set `JAVA_HOME` to a JDK 21 installation for terminal builds.
- Stop stale daemons with `./gradlew --stop`, then retry.

### Gradle cannot download dependencies

Possible causes include DNS failures, TLS interception, proxy configuration, repository outages, or rate limiting (HTTP 429).

- Check access to Google Maven, Maven Central, Gradle Plugin Portal, and the dependency's actual hosting domain.
- Configure the proxy in the operating system/Gradle environment if required; do not hard-code credentials in the repository.
- Retry transient 429/5xx errors after the rate limit or service issue clears.
- Keep the Gradle wrapper distribution cache and dependency cache unless logs indicate corruption.
- Do not remove repositories or disable required plugins just to hide a network failure. CI-only optional behavior must be explicit and must preserve local developer behavior.

### Android SDK platform or build-tools not found

- Verify `ANDROID_HOME` and `ANDROID_SDK_ROOT`.
- Run `sdkmanager --list_installed`.
- Install the exact API 37.1 platform and Build Tools 37.0.0 packages.
- Recheck SDK licenses.
- In Android Studio, verify the SDK location matches the terminal environment.

### NDK not found or wrong NDK revision

- Confirm `$ANDROID_HOME/ndk/29.0.14206865/source.properties` exists.
- Check `Pkg.Revision` in that file.
- Install the exact side-by-side NDK revision with `sdkmanager "ndk;29.0.14206865"`.
- Do not use an arbitrary NDK found on the system PATH.

### CMake not found or wrong CMake selected

- Check `cmake --version`.
- Check SDK CMake paths under `$ANDROID_HOME/cmake/`.
- Confirm the pip CMake installation is active.
- Regenerate the local `cmake.dir` entry using the Python package path.
- Re-run the native helper and inspect which CMake executable it prints.

### CMake/Ninja or C++ build runs out of memory

- Close memory-heavy applications and reduce Gradle workers.
- Set `CMAKE_BUILD_PARALLEL_LEVEL=1` or `2`.
- Build only the affected ABI while diagnosing the failure.
- Avoid running several native ABI builds concurrently on a low-memory host.
- Preserve the first compiler error; later errors are often cascading failures.

### Native library has the wrong ABI or cannot be loaded

- Run `file path/to/library.so` and `readelf -h path/to/library.so`.
- Verify the library is in the matching `jniLibs/<abi>/` directory.
- Inspect dependencies with `readelf -d`.
- Confirm all required shared libraries are packaged for the same ABI.
- Do not rename or copy an ELF binary to disguise an ABI mismatch.

### Gradle sync fails after a branch switch

- Check for uncommitted changes with `git status --short`.
- Confirm submodules are initialized.
- Re-import or sync the root project.
- Run `./gradlew help --stacktrace` to isolate configuration errors.
- Avoid deleting all caches before capturing the error. If a specific artifact is corrupt, remove only that artifact/cache entry and retry.

### Kotlin, KSP, or generated source errors

- Verify the Kotlin/KSP plugin versions in `gradle/libs.versions.toml`.
- Ensure generated sources are produced by their owning Gradle task.
- Run the failing module's compile task with `--stacktrace --info`.
- Do not manually edit generated output as a permanent fix; update its source schema, generator, or task configuration.

### Android Studio reports a missing module or stale project model

- Open the repository root, not a nested module directory.
- Confirm the module is included in `settings.gradle.kts`.
- Sync after changing included builds or version catalogs.
- Check composite build paths and their own settings files.
- If command-line Gradle works but the IDE model is stale, restart the IDE and re-sync before changing project configuration.

### APK builds but does not install

- Check the device API level and ABI.
- Verify the APK was built for the intended variant.
- Inspect package/signature/version conflicts in the install output.
- Capture the full `adb install` error and `adb logcat` output.
- Do not assume a successful compile guarantees runtime compatibility.

### App crashes or a feature behaves differently on a device

Capture a reproducible report with:

```bash
adb logcat -c
# Reproduce the problem on the device.
adb logcat -d -v threadtime > device-logcat.txt
adb shell getprop ro.build.fingerprint
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abi
```

Remove personal data, tokens, private URLs, and other sensitive information before attaching logs to a public issue.

### Terminal or Rootfs installation/runtime problems

Terminal functionality depends on Android version, ABI, filesystem behavior, permissions, and the selected Rootfs/runtime. Report the exact distribution/image type, architecture, installation stage, and command that failed. Distinguish a Rootfs download/extraction issue from bootstrap, package-manager, PRoot, and shell startup failures. Do not describe PRoot as a full virtual machine or assume that every Linux service requiring kernel features is supported.

## 11. Repository layout and where to make changes

The repository is a multi-module Gradle project with included composite builds. Start by locating the owning module and its tests; avoid duplicating a feature in a neighboring module.

| Area | Responsibility |
|---|---|
| `core/app` | Main Android application |
| `core/git` | PuppyGit integration and native Git dependencies |
| `core/actions`, `core/shortcuts`, `core/resources` | Shared UI/action/resource functionality |
| `core/chatai` | ChatAI modules and web UI |
| `editor-core`, `editor` | Editor/document/runtime/language functionality |
| `event`, `flow-event` | Event and Flow-based event modules |
| `terminal` | Terminal application, emulator, shell, and PRoot modules |
| `composite-builds/build-logic` | Shared Gradle build logic and conventions |
| `composite-builds/build-deps` | Composite dependency build |
| `gradle/libs.versions.toml` | Central dependency and plugin version catalog |
| `.github/workflows` | CI and automation workflows |

Before creating a new module, check whether an existing module or shared API already owns the behavior. Keep public APIs small, document threading/lifecycle behavior, and add tests at the layer that owns the contract.

## 12. Code style and implementation expectations

- Kotlin: follow the repository's Kotlin style and existing formatter conventions. Keep APIs explicit and avoid unnecessary public surface.
- Java: follow the existing Java formatting conventions in the touched module.
- XML: use Android Studio's formatter and consistent two-space indentation where applicable.
- Gradle Kotlin DSL: use the version catalog and shared convention/build-logic plugins where available.
- Dependencies: add versions to `gradle/libs.versions.toml` rather than scattering version literals across modules.
- Android SDK/NDK: use centralized project configuration. Do not introduce module-local SDK/NDK version overrides without a reviewed migration.
- Compose: use the project's established Compose and Material 3 patterns; preserve accessibility, state restoration, and lifecycle correctness.
- Native code: validate every affected ABI and preserve upstream license/copyright notices.
- Generated files: modify the generator/input source rather than hand-editing generated output unless the file is explicitly maintained as source.
- Errors: include actionable context, preserve causes, and avoid swallowing exceptions.
- Performance: avoid blocking the main thread, unnecessary allocations in hot paths, and unbounded caches.
- Security: do not log secrets or include credentials in source, test fixtures, screenshots, or issue reports.

## 13. Pull request workflow

The recommended contribution flow is:

1. Open or locate an issue and agree on the intended behavior for substantial changes.
2. Fork the repository and create a focused topic branch.
3. Keep the branch based on a recent `main`.
4. Make a coherent change with tests and documentation.
5. Run formatting, compilation, tests, and lint relevant to the changed modules.
6. Inspect `git diff` and remove generated build outputs, local properties, secrets, and unrelated changes.
7. Commit with a clear message and push the branch.
8. Open a pull request against `main`, complete the template, describe behavior changes, and attach validation evidence.
9. Resolve review feedback and wait for required CI checks before merge.

The repository may enforce branch protection, signed commits, linear history, or required status checks. Follow the rules displayed by GitHub for the target branch. Do not force-push over shared work or bypass required review/checks.

### 13.1 Pull request description checklist

Include:

- **Purpose:** what problem the change solves.
- **Scope:** modules and public APIs affected.
- **Implementation:** important design decisions and trade-offs.
- **Compatibility:** Android API levels, ABIs, migration impact, and behavior changes.
- **Tests:** exact commands executed and their results.
- **Device validation:** model, Android version, ABI, and reproduction steps where relevant.
- **Screenshots/logs:** for UI or device-facing changes, with sensitive data removed.
- **Documentation:** updated user/developer docs and migration notes.

### 13.2 Bug reports

A useful bug report contains:

1. ZeroStudio version and commit/build identifier.
2. Device model, Android version/API level, and ABI.
3. Expected behavior and actual behavior.
4. Minimal reproduction steps.
5. Full relevant stack trace or build log in a code block or attached text file.
6. Whether the issue is reproducible after a clean app restart or on another device.

For build failures, include the exact Gradle task, JDK/Gradle/AGP versions, the first meaningful error, and the CI run URL if applicable. Redact credentials and personal information.

## 14. Keeping this guide current

When changing any of the following, update this guide and the relevant workflow/configuration in the same pull request:

- JDK, Gradle wrapper, AGP, Kotlin, SDK, Build Tools, NDK, or CMake versions.
- ABI filters, APK names, output paths, or build variants.
- CI triggers, job steps, custom workflow inputs, or artifact conditions.
- Native dependency versions or native build scripts.
- Node.js, Bun, pnpm, or web UI build commands.
- Minimum Android API level or device compatibility policy.

Useful source-of-truth files:

- [APK workflow](./.github/workflows/build-apk.yml)
- [Gradle wrapper properties](./gradle/wrapper/gradle-wrapper.properties)
- [Version catalog](./gradle/libs.versions.toml)
- [Gradle properties](./gradle.properties)
- [Project settings](./settings.gradle.kts)
- [PuppyGit native build script](./core/git/lib_build_scripts/build_native_libs.sh)

Thank you for helping improve ZeroStudio.
