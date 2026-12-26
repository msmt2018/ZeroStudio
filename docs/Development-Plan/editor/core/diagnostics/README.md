# ZeroStudio Diagnostics Platform

> 状态：规划阶段。本文档集定义诊断平台的目标、边界、集成方式和分阶段实施路线；不代表相关 Gradle 模块或功能已经创建、实现或验收。

## 文档索引

- [平台介绍](INTRODUCTION.md)
- [总体架构](ARCHITECTURE.md)
- [开发计划](DEVELOPMENT_PLAN.md)
- [语言与分析器支持矩阵](LANGUAGE_SUPPORT_MATRIX.md)
- [离线运行时与分析器集成](OFFLINE_RUNTIME_AND_ANALYZER_INTEGRATION.md)
- [诊断结果与 Quick Fix 设计](DIAGNOSTIC_AND_QUICK_FIX_DESIGN.md)

## 核心决策

1. 优先复用成熟 LSP 服务器、编译器和静态分析器，不重复实现语言前端、类型系统或编译器诊断。
2. ZeroStudio 自主建设统一诊断管理平台，负责来源适配、调度、归一化、聚合、去重、缓存、基线、历史、修复事务和 UI。
3. LSP 是诊断来源之一，不是诊断平台本身；非 LSP 分析器通过独立 Provider 接入。
4. 以离线可运行作为产品约束。分析运行期间不要求上传源代码或访问云端服务；工具、规则和依赖须预先安装或由用户离线导入。
5. 所有异步结果必须绑定文档版本/项目快照，过期结果不得覆盖新状态。
6. 先审计现有 editor-language、editor-lsp、editor-api 和构建体系，再确定模块边界与依赖，禁止先按规划目录机械创建大量 Gradle project。

## 当前范围

覆盖 Kotlin、Java、Android、C/C++、JavaScript、TypeScript、HTML、CSS、Vue、Python、Rust、Go、PHP、Shell、CMake、YAML、TOML、JSON、XML、Properties、Markdown、Gradle、SQL、Dockerfile 及常见 Android/工程配置文件。

首期优先验证 Kotlin、Java、Android Lint 和 Clang/clang-tidy 的集成闭环。具体服务器、版本、许可、Android/ARM64 运行可行性必须在实施前逐项核验。
