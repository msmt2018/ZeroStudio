# SweetLine API Reference

To reduce maintenance cost and improve readability, the SweetLine API documentation is organized by core layer and platform binding.

## Documentation Map

| Scope | Document | Description |
|------|------|------|
| Core Architecture + C++17 | [Core API](api_core.md) | Two-layer architecture (`Engine` / `LineSource` / `Analyzer` and `Document` / `DocumentAnalyzer`), thread safety, data structures, and C++17 APIs |
| C11 / FFI | [C API](api_c.md) | Pure C11 ABI (`c_sweetline.h`), opaque handles, caller-owned reusable buffers, all 34 `sl_*` functions, and binary layouts |
| Apple (iOS/macOS) (Swift) | [SweetLine Apple (iOS/macOS)](../../platform/Apple) | iOS and macOS Swift Package API and native artifact integration |
| Android (Java/Kotlin) | [Android README](../../platform/Android/sweetline/README.md) | JNI-based Java/Kotlin API |
| Kotlin Multiplatform | [KMP README](../../platform/KMP/sweetline/README.md) | Kotlin API for Android, iOS, and JVM desktop |
| Flutter / Dart | [Flutter README](../../platform/Flutter/sweetline/README.md) | Dart FFI wrapper API |
| Java 22 (FFM) | [Java 22 README](../../platform/Java22/sweetline/README.md) | Panama FFM wrapper API and native loading guide |
| .NET (C#) | [.NET README](../../platform/CSharp/SweetLine/README.md) | P/Invoke wrapper API |
| WebAssembly (JS/TS) | [Emscripten README](../../platform/Emscripten/README.md) | Emscripten JS/TS API |
| HarmonyOS (ArkTS/NAPI) | [HarmonyOS README](../../platform/OHOS/sweetline/README.md) | ArkTS bindings and usage entry |
| Build & CMake Options | [Build Guide](api_build.md) | Platform build commands, CMake targets, and build options |

## Recommended Reading Order

1. Read [Core API](api_core.md) first to understand SweetLine's two-layer architecture and incremental model.
2. Read [C API](api_c.md) if you are binding SweetLine from C or another language via FFI, or pick your platform document from the table above.
3. Check [Build Guide](api_build.md) when preparing local or CI builds.
