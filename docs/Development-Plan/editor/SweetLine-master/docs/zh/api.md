# SweetLine API 文档

为降低维护成本并提升可读性，SweetLine API 文档按核心层与各平台绑定拆分。

## 文档索引

| 范围 | 文档 | 说明 |
|------|------|------|
| 核心架构 + C++17 | [核心 API](api_core.md) | 双层架构（`Engine` / `LineSource` / `Analyzer` 与 `Document` / `DocumentAnalyzer`）、线程安全、数据结构与 C++17 接口 |
| C11 / FFI | [C API](api_c.md) | 纯 C11 ABI（`c_sweetline.h`）、不透明句柄、调用方复用缓冲区、全部 34 个 `sl_*` 函数与二进制协议布局 |
| Apple (iOS/macOS)（Swift） | [SweetLine Apple (iOS/macOS)](../../platform/Apple) | iOS 与 macOS Swift Package API 及 Native 产物集成 |
| Android (Java/Kotlin) | [Android README](../../platform/Android/sweetline/README.md) | JNI 绑定的 Java/Kotlin API |
| Kotlin Multiplatform | [KMP README](../../platform/KMP/sweetline/README.md) | Android、iOS 与 JVM 桌面的 Kotlin API |
| Flutter / Dart | [Flutter README](../../platform/Flutter/sweetline/README.md) | Dart FFI 封装 API |
| Java 22 (FFM) | [Java 22 README](../../platform/Java22/sweetline/README.md) | Panama FFM 封装 API 与 Native 加载说明 |
| .NET (C#) | [.NET README](../../platform/CSharp/SweetLine/README.md) | P/Invoke 封装 API |
| WebAssembly (JS/TS) | [Emscripten README](../../platform/Emscripten/README.md) | Emscripten 导出的 JS/TS API |
| HarmonyOS (ArkTS/NAPI) | [HarmonyOS README](../../platform/OHOS/sweetline/README.md) | ArkTS 绑定与入口说明 |
| 构建与 CMake 选项 | [构建文档](api_build.md) | 多平台构建命令、CMake 目标与编译选项 |

## 推荐阅读顺序

1. 先阅读 [核心 API](api_core.md)，了解 SweetLine 的双层架构与增量分析模型。
2. 如需通过 C 或其他语言 FFI 集成，请阅读 [C API](api_c.md)；或直接从上表选择目标平台文档。
3. 准备本地或 CI 构建时查看 [构建文档](api_build.md)。
