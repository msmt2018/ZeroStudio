# ZeroStudio Documentation Center

ZeroStudio 的架构、模块边界、开发路线、Compose 迁移规则和测试要求文档入口。

## Architecture & Core Systems

- [Unified Action System — Architecture](../core/actions/UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md)
- [Unified Action System — Source Map](../core/actions/UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md)
- [Unified Action System — Roadmap & Acceptance](../core/actions/UNIFIED_ACTION_SYSTEM_ROADMAP.md)
- [Material 3 Component Catalog & Templates](../core/actions/MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md)
- [Current Action Core Review](../core/actions/CORE_ACTIONS_REVIEW.md)

## Research

- [IntelliJ IDEA Gradle Integration — Architecture & Source Research](research/intellij-idea-gradle-integration-architecture.md)
- [IntelliJ IDEA Gradle Integration — Source Deep Dive](research/intellij-idea-gradle-integration-source-deep-dive.md)
- [IntelliJ IDEA Gradle Integration — Connection, Daemon & Tooling API Lifecycle](research/intellij-idea-gradle-connection-tooling-lifecycle.md)
- [IntelliJ IDEA Gradle Integration — DataNode to Workspace Model Migration](research/intellij-idea-gradle-workspace-model-migration.md)
- [Android Gradle Plugin — Android Project Model, Variants, Artifacts & Dependencies](research/intellij-idea-agp-project-model.md)
- [Kotlin Gradle — Tooling Model, KMP, KAPT & KSP](research/intellij-idea-kotlin-gradle-tooling-model.md)
- [Gradle Build / Test UX — Events, Test Runner, Diagnostics & Debug](research/intellij-idea-gradle-build-test-ux.md)
- [Workspace Model — Entity Schema, Symbolic ID, Source & Transactions](research/intellij-workspace-model-internals.md)

## Documentation Rules

- 明确区分当前已实现源码、目标设计和待验证假设。
- 不把计划中的 API 描述成已完成能力。
- 所有性能/稳定性结论必须有构建、测试或基准证据。
- 源码文件地图随实际迁移同步更新。
- 各模块文档应由模块 README 链接，并保持单一事实来源。

## Development Plans

- [Development Plan Index](Development-Plan/README.md)
- [Architecture Designer Plan](Development-Plan/architecture-designer/ARCHITECTURE_DESIGNER_PLAN.md)
- [Architecture Designer Source Map](Development-Plan/architecture-designer/ARCHITECTURE_DESIGNER_SOURCE_MAP.md)
