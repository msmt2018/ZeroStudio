# gradle-kotlin 模块职责

## 定位
Kotlin Gradle DSL 专项模块，提供 .gradle.kts 的 IDE 能力。

## 候选 SDK
Gradle 9.9.4 对应 Kotlin DSL、Kotlin DSL Tooling Models、Tooling Builders；Kotlin Build Tools API 和 compiler/analysis 能力需独立核验版本及运行位置。不得把完整 KGP 实现作为客户端依赖。

## 职责
- Kotlin DSL 脚本发现和语法分析。
- 插件/脚本 classpath、默认导入和隐式 receiver 处理。
- Kotlin DSL accessors、符号索引、引用解析和类型感知补全。
- 导航、诊断、格式化和安全重构。
- 关联 Version Catalog、插件 DSL 和依赖声明。

## 不负责
不执行 Gradle build；不实现 Groovy DSL；不将 KGP daemon-side 类型泄漏到公共 API。

## 验收
真实 .gradle.kts 工程中补全和导航可用；classpath 缺失明确诊断；增量编辑性能受控。
