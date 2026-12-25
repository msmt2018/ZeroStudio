# Gradle 9.9.4 SDK 与扩展制品清单

## 1. 目的

本清单用于审计 Gradle 官方发布仓库中的 SDK 和扩展制品，并将它们映射到 ZeroStudio 的 Gradle 专项模块。所有 Gradle 组件统一以 9.9.4 为目标版本。具体制品是否存在、是否发布稳定版、是否为公开 API，必须以 Gradle 官方仓库元数据、POM 和官方文档为准。

## 2. 核心客户端制品

| 坐标 | 目标模块 | 用途 | 初始接入策略 |
|---|---|---|---|
| org.gradle:gradle-tooling-api:9.9.4 | gradle-tooling-api | Tooling API client | 正式候选，核心连接能力 |
| org.gradle:gradle-kotlin-dsl:9.9.4 | gradle-kotlin | Kotlin DSL runtime/model integration | Daemon-side compileOnly boundary |
| org.gradle:gradle-kotlin-dsl-tooling-models:9.9.4 | gradle-kotlin | Kotlin DSL IDE models | Client model contract; normalize before platform exposure |
| org.gradle:gradle-kotlin-dsl-tooling-builders:9.9.4 | gradle-kotlin | Kotlin DSL model builders | Daemon-side compileOnly |
| org.gradle:gradle-declarative-dsl-api:9.9.4 | gradle-declarative | Declarative DSL API | Module implementation dependency |
| org.gradle:gradle-declarative-dsl-core:9.9.4 | gradle-declarative | Declarative DSL core | Module implementation dependency |
| org.gradle:gradle-declarative-dsl-evaluator:9.9.4 | gradle-declarative | Declarative DSL evaluator | Daemon-side compileOnly |
| org.gradle:gradle-declarative-dsl-tooling-models:9.9.4 | gradle-declarative | Declarative DSL Tooling Models | Module implementation dependency |
| org.gradle:gradle-stdlib-java-extensions:9.9.4 | gradle-core | Gradle Java utility extensions | Isolated compileOnly |
| org.gradle:gradle-base-annotations:9.9.4 | gradle-core | Gradle API annotations | Isolated compileOnly |
| org.gradle:gradle-java-language-extensions:9.9.4 | gradle-core | Java language integration extensions | Isolated compileOnly |
| org.gradle:gradle-concurrent:9.9.4 | gradle-core | Concurrency primitives | Isolated compileOnly |
| org.gradle:gradle-functional:9.9.4 | gradle-core | Functional utility infrastructure | Isolated compileOnly |
| org.gradle:gradle-io:9.9.4 | gradle-core/gradle-cache | I/O infrastructure | Isolated compileOnly |
| org.gradle:gradle-time:9.9.4 | gradle-core/gradle-cache | Time utilities | Isolated compileOnly |
| org.gradle:gradle-build-cache-base:9.9.4 | gradle-cache | Build Cache implementation base | Isolated compileOnly |
| org.gradle:gradle-snapshots:9.9.4 | gradle-cache | Snapshot infrastructure | Isolated compileOnly |
| org.gradle:gradle-declarative-dsl-api:9.9.4 | gradle-declarative | Declarative DSL 公共 API | 核验后接入 |
| org.gradle:gradle-declarative-dsl-core:9.9.4 | gradle-declarative | Declarative DSL 核心 | 核验 API 稳定性和运行位置 |
| org.gradle:gradle-declarative-dsl-tooling-models:9.9.4 | gradle-declarative | IDE Tooling Models | 核验后接入 |
| org.gradle:gradle-declarative-dsl-evaluator:9.9.4 | gradle-declarative | DSL evaluator | 隔离评估，不默认进入 Android Host |
| org.gradle:gradle-dependency-management:9.9.4 | gradle-dependency | Gradle 依赖管理实现 | 内部实现候选，优先使用 Tooling Models |
| org.gradle:gradle-build-cache-spi:9.9.4 | gradle-cache | Build Cache 扩展 SPI | 仅实现自定义 cache provider 时接入 |
| org.gradle:gradle-build-operations:9.9.4 | gradle-diagnostics | Build Operations | 内部/受限 API 审计后隔离使用 |
| org.gradle:gradle-files:9.9.4 | gradle-core | 文件系统相关基础设施 | 内部实现候选，不作为客户端默认依赖 |
| org.gradle:gradle-hashing:9.9.4 | gradle-cache | 哈希基础设施 | 先评估公开替代 API |
| org.gradle:gradle-persistent-cache:9.9.4 | gradle-cache | 持久缓存实现 | 内部实现候选，禁止泄漏 |
| org.gradle:gradle-classloaders:9.9.4 | gradle-core | 类加载基础设施 | 仅隔离进程/插件侧评估 |

表中版本坐标是审计目标，不构成制品存在性证明。任何 9.9.4 坐标未能在官方仓库解析时，必须记录实际发布状态，不得静默降级到 milestone 或其他版本。

## 3. DSL 与脚本制品

重点审计：
- gradle-kotlin-dsl
- gradle-kotlin-dsl-tooling-models
- gradle-kotlin-dsl-tooling-builders
- Gradle 提供的 Groovy DSL 和 Groovy 运行时相关模块
- gradle-declarative-dsl-api
- gradle-declarative-dsl-core
- gradle-declarative-dsl-evaluator
- gradle-declarative-dsl-tooling-models

Kotlin DSL、Groovy DSL、Declarative DSL 使用不同前端。Tooling Models 和 Builders 应优先在目标 Gradle 构建侧/Daemon 侧使用，客户端只接收稳定的规范化结果。

## 4. 构建插件与测试制品

- gradleApi()：Gradle 特殊依赖记法，适用于编写 Gradle 插件、Task 类型和 ToolingModelBuilder；不是普通 Maven 坐标。
- gradleTestKit()：Gradle 特殊测试依赖，放在测试 source set，不进入生产 APK。
- ToolingModelBuilder、ParameterizedToolingModelBuilder、ToolingModelBuilderRegistry：用于自定义 IDE 模型扩展。
- BuildAction / Phased Build Action：属于 Tooling API 能力，不是额外独立 SDK。

## 5. 第三方插件 API

按需研究：
- com.android.tools.build:gradle-api：AGP 公共 API；与完整 AGP 实现分离。
- org.jetbrains.kotlin:kotlin-gradle-plugin-api：KGP 公共 API；仅在需要 daemon-side Kotlin 插件集成时使用。
- Spring、Scala、Native 等插件公开模型或 API：按各自兼容矩阵单独管理。

AGP/KGP 相关制品不得泄漏到 tooling-api、tooling-event 和通用 runtime 公共契约。

## 6. 日志门面

Tooling API 运行需要 SLF4J API 和兼容的 provider。项目已有 SLF4J 依赖，接入时必须检查 API/provider 主版本一致性。不得为了照抄示例再无条件加入 slf4j-simple，也不得把 SLF4J 1.7 provider 与 SLF4J 2.x API 混用。

## 7. 制品审计字段

每个制品必须登记：
- group、artifact、version、官方仓库 URL。
- 9.9.4 是否实际发布。
- POM 及传递依赖。
- public API / incubating API / internal implementation 分类。
- Java 字节码目标和 Android ART 可用性。
- 推荐运行位置：Android Host、独立 JVM client、Gradle Daemon、测试环境。
- 消费模块、替代方案、隔离策略。
- 对应官方文档和验证测试。

## 8. 参考仓库

Gradle 官方发布仓库为制品解析权威来源。Maven 索引站点可用于发现坐标，但不得替代官方仓库元数据和 POM 验证。
