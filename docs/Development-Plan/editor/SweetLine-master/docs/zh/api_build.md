# SweetLine 构建文档

本文档汇总 SweetLine 的多平台构建命令、CMake 目标与编译选项。

---

## C++17 / C11 (CMake)

SweetLine 需要 **C++17** 编译器与 CMake 3.10+。

```bash
mkdir build && cd build
cmake .. -DCMAKE_BUILD_TYPE=Release -DSWEETLINE_BUILD_TESTS=ON
cmake --build .
ctest --output-on-failure
```

安装在 `include/sweetline/` 下的公共头文件：
- C++ 聚合头文件：`sweetline/sweetline.h`（包含 `types.h`、`syntax.h`、`document.h`、`analyzer.h`、`engine.h`）
- 可选 C++ 工具头文件：`sweetline/util.h`、`sweetline/macro.h`
- 纯 C11 ABI 头文件：`sweetline/c_sweetline.h`

### CMake 源码集成

SweetLine 可直接作为子项目嵌入到其他 CMake 工程中：

```cmake
add_subdirectory(path/to/SweetLine)
target_link_libraries(my_target PRIVATE SweetLine::sweetline_static)
```

可用的 CMake 库目标与别名：
- `sweetline_static` / `SweetLine::sweetline_static` — 静态库，公开传播 `SWEETLINE_STATIC=1`（`SWEETLINE_MERGE_STATIC_LIBS=ON` 时自动合并 Oniguruma；为 `OFF` 时通过 CMake 传递依赖自动链接 `SweetLine3p::Oniguruma`）。
- `sweetline` / `SweetLine::sweetline` — 动态库（`libsweetline.so` / `libsweetline.dylib` / `sweetline.dll`）。

---

## 平台构建

### Apple (iOS / macOS)

使用 CMake 构建 Apple Framework 目标：

```bash
# macOS 动态框架 (SweetLineCoreMacOS.framework)
cmake -B build-macos \
  -DCMAKE_BUILD_TYPE=Release \
  -DSWEETLINE_BUILD_APPLE_FRAMEWORK=ON \
  -DSWEETLINE_BUILD_SHARED=ON \
  -DSWEETLINE_BUILD_STATIC=OFF \
  -DSWEETLINE_BUILD_TESTS=OFF
cmake --build build-macos
```

构建并验证 Swift Package：

```bash
cd platform/Apple
bash ./build.sh verify
```

### Android (Gradle)

```bash
cd platform/Android
./gradlew :sweetline:assembleRelease
```

### Java 22（Panama FFM, Gradle）

```bash
cd platform/Java22
./gradlew :sweetline:build
./gradlew :demo:run
```

Java 22 模块说明：
- 需要 JDK 22 或更高版本（Panama FFM 在 JDK 22 已转正，不再需要 `--enable-preview`）。
- 运行时需要添加 `--enable-native-access=ALL-UNNAMED`。
- Native 库按以下顺序解析：`-Dsweetline.lib.path=<目录或文件>`、JAR 内置资源（由 `NativeLibraryExtractor` 自动解包）、`java.library.path`。

### WebAssembly (Emscripten)

```bash
mkdir build-wasm && cd build-wasm
emcmake cmake .. -DCMAKE_BUILD_TYPE=Release
emmake make
```

---

## CMake 编译选项

| CMake 选项 | 默认值 | 说明 |
|-----------|--------|------|
| `SWEETLINE_BUILD_TESTS` | 顶层构建默认 `ON`，作为子项目默认 `OFF` | 是否构建 Catch2 单元测试目标（`unit_tests`） |
| `SWEETLINE_BUILD_SHARED` | `ON` | 是否构建动态库目标（`sweetline`） |
| `SWEETLINE_BUILD_STATIC` | `ON` | 是否构建静态库目标（`sweetline_static`） |
| `SWEETLINE_MERGE_STATIC_LIBS` | 顶层构建默认 `ON`，作为子项目默认 `OFF` | 是否将第三方静态库（Oniguruma）合并进 `sweetline_static` 以便独立分发 |
| `SWEETLINE_BUILD_ANDROID_JNI` | `ON` | 在 Android 构建中是否包含 JNI 桥接源码 |
| `SWEETLINE_BUILD_WASM_EMBIND` | `ON` | 是否构建 Emscripten WebAssembly embind 模块（`sweetline`） |
| `SWEETLINE_BUILD_APPLE_FRAMEWORK` | `OFF` | 在 Apple 平台是否构建 `SweetLineCoreMacOS` / `SweetLineCoreIOS` Framework |
| `SWEETLINE_APPLE_STATIC_FRAMEWORK` | `OFF` | 是否以静态 Mach-O（`staticlib`）方式构建 iOS Apple Framework |

### 构建说明

- `SWEETLINE_DEBUG=1` **仅在 `Debug` 配置下定义**（`$<$<CONFIG:Debug>:SWEETLINE_DEBUG=1>`），`Release` 和 `RelWithDebInfo` 构建不会引入调试专用开销。
- 当启用 `EMSCRIPTEN` 时，`SWEETLINE_BUILD_SHARED` 会自动跳过（WebAssembly 不使用普通动态库）；开启 `SWEETLINE_BUILD_WASM_EMBIND=ON` 时会生成 Emscripten embind 模块。
- Android、OHOS、Emscripten 平台会自动跳过单元测试目标（`unit_tests`）。
- 在 Apple 平台上，启用 `SWEETLINE_BUILD_APPLE_FRAMEWORK=ON` 时要求 `SWEETLINE_BUILD_SHARED=ON` 且 `SWEETLINE_BUILD_STATIC=OFF`（静态归档请单独构建）；`SWEETLINE_APPLE_STATIC_FRAMEWORK=ON` 仅在 `CMAKE_SYSTEM_NAME=iOS` 时受支持。
