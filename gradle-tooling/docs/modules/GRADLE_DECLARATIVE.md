# gradle-declarative 模块职责

## 定位
Gradle Declarative DSL 专项模块，集成 Declarative DSL API、Core、Evaluator 和 IDE Tooling Models。

## 候选 SDK
- org.gradle:gradle-declarative-dsl-api:9.9.4
- org.gradle:gradle-declarative-dsl-core:9.9.4
- org.gradle:gradle-declarative-dsl-evaluator:9.9.4
- org.gradle:gradle-declarative-dsl-tooling-models:9.9.4

以上为目标坐标；接入前必须核实官方仓库实际发布状态、POM、API 稳定性和运行位置。Evaluator 内部实现不得默认进入 Android Host。

## 职责
- Declarative DSL 脚本模型和语法服务。
- evaluator 结果、语义模型和 IDE tooling model 映射。
- 诊断、补全、导航和结构化编辑能力。
- 与 gradle-dsl 统一服务契约对接。

## 不负责
不替代 Kotlin/Groovy DSL；不自行执行 Gradle build；不泄漏内部 evaluator 类型。

## 验收
在目标 Gradle 版本和启用 Declarative DSL 的真实工程中验证模型获取和编辑能力；不可用时提供明确能力状态。
