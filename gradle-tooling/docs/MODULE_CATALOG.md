# Gradle 通用 IDE 模块总表

## 1. 模块分类

### 平台基础模块

| 模块 | 职责 |
|---|---|
| tooling-api | ZeroStudio 稳定公共契约 |
| tooling-event | 事件、进度和流协议 |
| tooling-runtime | Tooling API 生命周期、执行、Workspace、TestKit 业务 |
| tooling-model | 规范化 IDE 模型 |
| tooling-adapter | SPI、通用和技术适配器 |
| tooling-ui | Compose IDE UI |
| gradle-tooling | Facade 和组合根 |

### Gradle 专项模块

| 模块 | 职责 |
|---|---|
| gradle-core | Gradle 公共类型边界与基础能力 |
| gradle-tooling-api | Tooling API SDK 封装 |
| gradle-build | Build、Settings、Composite Build |
| gradle-model | Gradle Tooling Model 读取与映射 |
| gradle-task | Task 元数据、依赖图和执行视图 |
| gradle-dsl | DSL 通用抽象 |
| gradle-kotlin | Kotlin DSL |
| gradle-groovy | Groovy DSL |
| gradle-declarative | Declarative DSL |
| gradle-script | 脚本 classpath、索引和符号 |
| gradle-dependency | 依赖管理模型和分析 |
| gradle-plugin | 插件发现、应用和开发支持 |
| gradle-diagnostics | Problems 与构建诊断 |
| gradle-cache | Build Cache 能力 |
| gradle-extension | 扩展注册、发现和版本协商 |
| gradle-compatibility | 版本和运行环境兼容性 |

## 2. 平台层与专项层的边界

平台层表达 IDE 自己的概念、生命周期和稳定接口；Gradle 专项层负责把 Gradle 9.9.4 的 SDK 和模型映射为平台能力。不能因为专项模块使用 Gradle 类型，就让这些类型进入公共 API。

## 3. 模块建立准则

- 每个模块必须有明确的职责、公开 API、内部实现和测试。
- 每个 SDK 依赖必须有真实功能消费者。
- 不能为单个 JAR 机械创建模块。
- 依赖方向必须无环。
- 内部实现 SDK 只能被隔离模块消费。
- 未完成 PoC 的模块可以先有设计文档，不应创建空 Gradle project。
- 新模块进入 settings.gradle.kts 前必须通过依赖审计和架构评审。

## 4. Workspace 与 TestKit 约束

Workspace 的实体、关系、同步和存储业务位于 tooling-runtime 的 workspace 包内。TestKit 的集成业务与支持组件位于 tooling-runtime 的 testkit 包内。gradleTestKit() 仅作为测试依赖，不代表需要独立 gradle-testkit Gradle 子项目。

## 5. Adapter 约束

所有技术 contributor 继续放在单一 tooling-adapter Gradle project 内，以包划分 SPI、generic、java、kotlin、kmp、android、groovy、scala、spring、native 和 thirdparty。不要在没有重新评审的情况下拆分 adapter 子项目。
