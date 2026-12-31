# SweetLine Build Guide

This document summarizes platform build commands, CMake targets, and build options for SweetLine.

---

## C++17 / C11 (CMake)

SweetLine requires a **C++17** compiler and CMake 3.10+.

```bash
mkdir build && cd build
cmake .. -DCMAKE_BUILD_TYPE=Release -DSWEETLINE_BUILD_TESTS=ON
cmake --build .
ctest --output-on-failure
```

Public headers installed under `include/sweetline/`:
- C++ umbrella header: `sweetline/sweetline.h` (includes `types.h`, `syntax.h`, `document.h`, `analyzer.h`, `engine.h`)
- Optional C++ utilities: `sweetline/util.h`, `sweetline/macro.h`
- Pure C11 ABI header: `sweetline/c_sweetline.h`

### CMake Source Integration

SweetLine can be embedded as a source dependency from another CMake project:

```cmake
add_subdirectory(path/to/SweetLine)
target_link_libraries(my_target PRIVATE SweetLine::sweetline_static)
```

Available CMake library targets and aliases:
- `sweetline_static` / `SweetLine::sweetline_static` — static library with `SWEETLINE_STATIC=1` propagated publicly (merges Oniguruma when `SWEETLINE_MERGE_STATIC_LIBS=ON`, or links `SweetLine3p::Oniguruma` transitively via CMake when `OFF`).
- `sweetline` / `SweetLine::sweetline` — shared library (`libsweetline.so` / `libsweetline.dylib` / `sweetline.dll`).

---

## Platform Builds

### Apple (iOS / macOS)

Build the Apple framework target via CMake:

```bash
# macOS dynamic framework (SweetLineCoreMacOS.framework)
cmake -B build-macos \
  -DCMAKE_BUILD_TYPE=Release \
  -DSWEETLINE_BUILD_APPLE_FRAMEWORK=ON \
  -DSWEETLINE_BUILD_SHARED=ON \
  -DSWEETLINE_BUILD_STATIC=OFF \
  -DSWEETLINE_BUILD_TESTS=OFF
cmake --build build-macos
```

Build and verify the Swift Package:

```bash
cd platform/Apple
bash ./build.sh verify
```

### Android (Gradle)

```bash
cd platform/Android
./gradlew :sweetline:assembleRelease
```

### Java 22 (Panama FFM, Gradle)

```bash
cd platform/Java22
./gradlew :sweetline:build
./gradlew :demo:run
```

Java 22 module notes:
- Requires JDK 22 or newer (Panama FFM is standard in JDK 22; no `--enable-preview` flag is needed).
- Runtime requires `--enable-native-access=ALL-UNNAMED`.
- Native library resolution checks `-Dsweetline.lib.path=<dir-or-file>`, bundled JAR resources (auto-extracted via `NativeLibraryExtractor`), and `java.library.path`.

### WebAssembly (Emscripten)

```bash
mkdir build-wasm && cd build-wasm
emcmake cmake .. -DCMAKE_BUILD_TYPE=Release
emmake make
```

---

## CMake Build Options

| CMake Option | Default | Description |
|-------------|---------|-------------|
| `SWEETLINE_BUILD_TESTS` | `ON` for top-level builds, `OFF` as a subproject | Build Catch2 unit test target (`unit_tests`) |
| `SWEETLINE_BUILD_SHARED` | `ON` | Build shared library target (`sweetline`) |
| `SWEETLINE_BUILD_STATIC` | `ON` | Build static library target (`sweetline_static`) |
| `SWEETLINE_MERGE_STATIC_LIBS` | `ON` for top-level builds, `OFF` as a subproject | Merge third-party static libraries (Oniguruma) into `sweetline_static` for standalone distribution |
| `SWEETLINE_BUILD_ANDROID_JNI` | `ON` | Include Android JNI bridge sources on Android builds |
| `SWEETLINE_BUILD_WASM_EMBIND` | `ON` | Build Emscripten WebAssembly embind module (`sweetline`) |
| `SWEETLINE_BUILD_APPLE_FRAMEWORK` | `OFF` | Build `SweetLineCoreMacOS` / `SweetLineCoreIOS` framework bundle on Apple platforms |
| `SWEETLINE_APPLE_STATIC_FRAMEWORK` | `OFF` | Build iOS Apple framework with a static Mach-O binary (`staticlib`) |

### Build Notes

- `SWEETLINE_DEBUG=1` is defined **only in `Debug` builds** (`$<$<CONFIG:Debug>:SWEETLINE_DEBUG=1>`), keeping `Release` and `RelWithDebInfo` builds free of debug-only diagnostics.
- When `EMSCRIPTEN` is enabled, `SWEETLINE_BUILD_SHARED` is skipped because normal shared libraries are not used on WebAssembly; the Emscripten embind module is produced when `SWEETLINE_BUILD_WASM_EMBIND=ON`.
- Unit tests (`unit_tests`) are skipped automatically on Android, OHOS, and Emscripten.
- On Apple platforms, `SWEETLINE_BUILD_APPLE_FRAMEWORK=ON` requires `SWEETLINE_BUILD_SHARED=ON` and `SWEETLINE_BUILD_STATIC=OFF` (build the static archive separately). `SWEETLINE_APPLE_STATIC_FRAMEWORK=ON` is only supported when `CMAKE_SYSTEM_NAME=iOS`.
