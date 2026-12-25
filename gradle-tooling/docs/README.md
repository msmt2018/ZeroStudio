# Gradle 通用 IDE 文档索引

本目录定义 ZeroStudio Gradle 通用 IDE 的产品目标、架构、模块边界、SDK 选型和实施路线。所有平台层与 Gradle 专项 Gradle project 均由根 settings 纳管，物理目录统一位于 `gradle-tooling/` 下，Gradle project path 使用 `:gradle-tooling:<module>`；这不代表所有 IDE 功能已经实现或通过构建验证。

## 文档导航

- [产品介绍](INTRODUCTION.md)：产品定位、能力范围和非目标。
- [总体架构](GRADLE_IDE_ARCHITECTURE.md)：运行时边界、分层、模块拓扑和数据流。
- [开发规划](DEVELOPMENT_PLAN.md)：阶段、里程碑、验收标准和风险。
- [SDK 清单](SDK_CATALOG.md)：Gradle 9.9.4 官方制品、用途和接入等级。
- [模块总表](MODULE_CATALOG.md)：所有基础模块与专项模块的职责、输入输出。
- [依赖与隔离策略](DEPENDENCY_POLICY.md)：稳定性、运行位置、版本和依赖方向约束。

## 模块职责文档

### 平台基础模块

- [tooling-api](modules/TOOLING_API.md)
- [tooling-event](modules/TOOLING_EVENT.md)
- [tooling-runtime](modules/TOOLING_RUNTIME.md)
- [tooling-model](modules/TOOLING_MODEL.md)
- [tooling-adapter](modules/TOOLING_ADAPTER.md)
- [tooling-ui](modules/TOOLING_UI.md)
- [gradle-tooling Facade](modules/GRADLE_TOOLING_FACADE.md)

### Gradle 专项模块

- [gradle-core](modules/GRADLE_CORE.md)
- [gradle-tooling-api](modules/GRADLE_TOOLING_API.md)
- [gradle-build](modules/GRADLE_BUILD.md)
- [gradle-model](modules/GRADLE_MODEL.md)
- [gradle-task](modules/GRADLE_TASK.md)
- [gradle-dsl](modules/GRADLE_DSL.md)
- [gradle-kotlin](modules/GRADLE_KOTLIN.md)
- [gradle-groovy](modules/GRADLE_GROOVY.md)
- [gradle-declarative](modules/GRADLE_DECLARATIVE.md)
- [gradle-script](modules/GRADLE_SCRIPT.md)
- [gradle-dependency](modules/GRADLE_DEPENDENCY.md)
- [gradle-plugin](modules/GRADLE_PLUGIN.md)
- [gradle-diagnostics](modules/GRADLE_DIAGNOSTICS.md)
- [gradle-cache](modules/GRADLE_CACHE.md)
- [gradle-extension](modules/GRADLE_EXTENSION.md)
- [gradle-compatibility](modules/GRADLE_COMPATIBILITY.md)

## 统一基线

- Gradle SDK 版本基线：9.9.4。
- 官方发布制品必须逐项核实其 9.9.4 版本是否存在、是否可解析以及是否适用于目标运行环境。
- 版本号统一不代表所有组件都适合放入 Android 进程。
- 内部实现组件必须隔离，不能泄漏到 ZeroStudio 公共契约。
- 文档中的模块为目标架构模块；是否纳入 settings.gradle.kts，必须经过依赖验证、PoC 和阶段验收。
