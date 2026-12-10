# ZeroStudio Gradle Build System & Tooling API 全面开发与扩展路线图

> **文档状态：未来开发规划 / 不代表相关功能已经实现**
>
> 本文规划 ZeroStudio 如何以 Gradle Tooling API 为核心集成入口，建设完整的 Gradle 工程导入、同步、模型、任务、构建、诊断、依赖、配置、性能、安全和 IDE 交互能力。目标参考 Gradle 官方能力，以及 Android Studio / IntelliJ IDEA 的 Gradle 工程工作流；不复制其私有实现，不依赖未公开的 Gradle/AGP 内部 API。

## 1. 总体目标

建设一个可扩展、可观测、可恢复、支持多版本 Gradle 与多种 Gradle 项目类型的 IDE 构建系统。它不只是执行 `./gradlew assembleDebug`，而是完整管理 Gradle Build 的生命周期和工程信息。

核心目标：

- 通过 Tooling API 连接、查询、执行和监控 Gradle Build。
- 完整理解单项目、多项目、复合构建、Included Build、buildSrc 与插件构建。
- 建立统一、版本化的 Gradle Project Model、Task Model、Dependency Model、Variant Model 和 Build Result Model。
- 支持 Gradle Wrapper、Gradle JVM、JDK、Android SDK/NDK、环境变量、属性、命令参数和运行配置。
- 提供任务发现、任务执行、测试执行、取消、进度、日志、问题定位和构建产物管理。
- 提供依赖解析、依赖树、冲突、变体选择、仓库、版本目录、锁定和校验能力。
- 面向 Android / AGP、Kotlin/JVM、Java、Kotlin Multiplatform 等项目提供能力适配器。
- 建设 Material 3 构建工作台、Gradle 工具窗口、项目结构设置、命令构建器和高级配置界面。
- 支持构建性能分析、缓存诊断、Configuration Cache、Build Cache、Daemon 和构建环境检查。
- 允许未来接入自定义 Gradle Plugin、BuildAction 和 Tooling Model 扩展，但保持与目标项目构建逻辑解耦。

### 1.1 设计原则

1. **Tooling API 优先，CLI 互补。** 模型查询、任务执行、测试、进度和取消优先走 Tooling API；Tooling API 未公开暴露的能力通过明确的 CLI/文件解析/插件扩展适配，不假装所有功能都有 Tooling Model。
2. **Gradle Wrapper 优先。** 默认遵循项目 Wrapper 指定的 Gradle 版本；不擅自用 IDE 自带 Gradle 覆盖项目版本。
3. **公开 API 优先。** 不反射访问 Gradle 内部类，不猜测 AGP 私有 Task 名称，不依赖未公开的模型实现。
4. **版本能力协商。** 每项能力记录最低 Gradle/AGP/Tooling API 版本、模型来源、可用性和降级方式。
5. **部分成功。** 某个子项目或模型失败时，尽可能保留已成功取得的工程结构与模型，并呈现局部失败。
6. **安全可控。** 导入项目、执行构建脚本、使用 init script、访问仓库和读取环境变量均视为执行不可信项目代码的安全边界。
7. **UI 与引擎分离。** Tooling API、进程管理、模型转换和构建状态不依赖 Compose；UI 仅消费稳定领域模型。
8. **不静默修改项目。** 修改 Wrapper、Gradle 属性、版本目录、依赖或签名配置前必须预览差异并明确确认。

## 2. Gradle 集成总体架构

### 2.1 分层结构

| 层 | 职责 |
|---|---|
| Gradle Integration API | ZeroStudio 对上层公开的项目连接、同步、任务、模型、构建与设置契约 |
| Tooling API Client | GradleConnector、ProjectConnection、ModelBuilder、BuildActionExecuter、BuildLauncher、TestLauncher |
| Gradle Runtime Manager | Wrapper 识别、Gradle 发行版下载、Daemon/JVM 选择、连接与进程生命周期 |
| Build Model Adapter | GradleBuild、BasicProject、Idea/Eclipse/Android 等可用模型的适配与归一化 |
| Custom Model Bridge | BuildAction、BuildController、自定义 Tooling Model、插件侧模型提供器 |
| CLI Adapter | Wrapper/Gradle 命令行、参数构造、输出采集、能力补位 |
| Project Discovery | settings、子项目、复合构建、buildSrc、Included Build 和项目文件发现 |
| Dependency Adapter | 配置、组件、变体、依赖图、Artifact、锁定和校验信息 |
| AGP Adapter | Android 项目模型、Variant、SDK、Build Type、Flavor、Artifact 等公开能力 |
| Build Execution Engine | 任务执行、测试、取消、进度、日志、结果与并发调度 |
| Diagnostics & Insights | 构建问题、同步问题、性能、缓存、依赖和环境诊断 |
| Persistence | 项目状态、索引、同步快照、任务历史、用户设置和缓存元数据 |
| Compose Material 3 UI | Gradle 工具窗口、任务面板、同步 UI、构建输出、设置与可视化 |

### 2.2 核心组件建议

按当前工程结构审计后再决定 Gradle 模块归属，不要求每一项立即拆成独立 Gradle module。建议的职责组件：

- `GradleIntegrationApi`
- `GradleConnectorProvider`
- `GradleProjectConnectionManager`
- `GradleRuntimeResolver`
- `GradleModelRepository`
- `GradleBuildActionRegistry`
- `GradleTaskExecutionService`
- `GradleTestExecutionService`
- `GradleProgressEventRouter`
- `GradleOutputRouter`
- `GradleProblemMapper`
- `GradleDependencyService`
- `GradleAndroidProjectAdapter`
- `GradleSettingsRepository`
- `GradleCommandLineBuilder`
- `GradleProjectSyncCoordinator`
- `GradleBuildHistoryStore`

所有服务使用项目 ID、Build Root、Gradle User Home、Gradle JVM、Wrapper 版本和连接配置作为明确上下文，不使用全局单例隐式混用不同项目。

## 3. Tooling API 能力矩阵

### 3.1 连接与项目会话

- 使用 `GradleConnector` 定位 Gradle 项目并建立 `ProjectConnection`。
- 支持连接到项目根目录、指定 Gradle User Home 和指定 Gradle 分发版本（仅在用户选择覆盖 Wrapper 时）。
- 自动识别 `gradlew`、`gradlew.bat`、`gradle/wrapper/gradle-wrapper.properties`。
- 连接配置：Gradle User Home、Java Home、JVM 参数、环境变量、标准输入/输出、离线模式和系统属性。
- 连接复用、空闲回收、并发限制、超时、取消和异常恢复。
- 多项目并行连接隔离；同一 Build 的操作进行调度，避免冲突同步和构建。
- 项目解绑、重新连接、关闭连接和 Daemon 生命周期状态展示。
- 识别普通 Build、Included Build、buildSrc 和 Composite Build 的边界。
- 支持 Wrapper 下载失败、代理、证书、校验和、磁盘空间不足等异常状态。

### 3.2 Tooling Models 与模型查询

优先评估并使用 Gradle 公开提供且目标版本支持的模型：

- `BuildEnvironment`：Gradle 版本、Java/JVM 环境和构建环境信息。
- `GradleBuild`：Build 与项目层级、Included Build 等结构信息。
- `BasicGradleProject`：项目路径、名称、目录和基础层级。
- `GradleProject`：项目描述、任务等基础模型（按 API 版本能力使用）。
- `BuildInvocations`：可用任务与默认任务信息。
- `IdeaProject` / `IdeaModule`、`EclipseProject`：仅在模型确实可用且适配版本时作为补充。
- 依赖模型：可用的 ExternalDependency、ProjectDependency、ResolvedDependency 等模型及其版本限制。
- Kotlin DSL / Build Script 相关模型：按目标 Gradle 版本及模型能力探测。
- Android / AGP 项目模型：通过适配器使用公开支持的模型或 Variant API 扩展，不把 AGP 内部对象当稳定 API。

模型层必须提供：
- 能力探测：模型类是否支持、目标 Gradle/插件版本、查询范围和限制。
- 模型归一化：把不同 Gradle 版本返回的结构转换为 ZeroStudio 自己的稳定数据类型。
- 缺失值语义：区分不支持、模型为空、查询失败、项目未配置和数据尚未同步。
- 模型缓存：按 Build 身份、Gradle/AGP 版本、项目配置指纹和模型 Schema 版本缓存。
- 增量刷新：只刷新受影响的 Build/Project/Model，不无条件重复全量同步。
- 数据来源标记：Tooling Model、CLI 输出、项目文件解析、自定义插件模型分别标记。
- 可靠性：模型必须携带时间戳、构建标识、版本指纹和有效性状态。

### 3.3 BuildAction 与自定义模型扩展

- 使用 `ProjectConnection.action()` / BuildAction 查询跨项目、跨 Included Build 的组合数据。
- 使用 `BuildController.getModel()`、`findModel()` 查询目标模型；按目标 Gradle 版本评估 `fetch()` 的可用性。
- 采用 phased build action，在项目加载阶段取得 Build 结构，在构建结束阶段取得后续模型。
- 允许一次 BuildAction 聚合多个项目模型，减少频繁往返。
- 自定义模型采用独立接口、稳定 DTO、明确版本号和序列化兼容约定。
- 对自定义 Tooling Model 使用配套 Gradle 插件/ModelBuilder；插件未应用时必须提供降级方案。
- 对模型查询失败逐项目收集错误，不能让一个可选模型失败就丢弃所有成功模型。
- BuildAction 必须满足 Tooling API 的类加载和序列化约束；客户端与 Daemon JVM 不同的情况必须测试。
- 自定义 Action/Model 的代码字节码目标必须满足支持的最低 Gradle/Java 组合。
- 禁止把任意项目脚本执行权限隐藏在“读取模型”操作中；项目模型查询本身也可能触发配置脚本执行，必须显示信任/执行提示。

### 3.4 执行 API 选择

| 需求 | 优先 API | 备注 |
|---|---|---|
| 查询模型 | ModelBuilder / BuildActionExecuter | 按模型能力选择 |
| 执行任务 | BuildLauncher | 支持参数、输出和进度监听 |
| 执行测试 | TestLauncher | 目标项目与测试模型能力需验证 |
| 组合任务与模型 | BuildActionExecuter | 适合一次 Invocation 内组合执行 |
| 原始 Gradle 参数/不支持的命令 | CLI Adapter | 通过 Wrapper 执行并保留退出码/输出 |
| 自定义模型 | BuildAction + 插件 ModelBuilder | 必须提供版本协商与降级 |

## 4. Gradle 项目发现、导入与同步

### 4.1 项目识别

识别并归档：
- `settings.gradle`、`settings.gradle.kts`
- `build.gradle`、`build.gradle.kts`
- `gradle/wrapper/gradle-wrapper.properties`
- `gradle.properties`、用户级 Gradle 属性
- `gradle/libs.versions.toml` 及其他命名 Version Catalog
- `gradle/dependency-locks/`、`gradle/verification-metadata.xml`
- `buildSrc/`、`build-logic/`、Included Builds
- `gradle` / `gradlew` 启动脚本与文件权限
- Android 项目中的 Manifest、模块插件、SDK 配置和 Variant 相关配置

### 4.2 导入向导

- 自动检测项目根目录和多个候选 Build Root。
- 选择导入根项目、子项目或 Composite Build。
- 展示识别出的模块、Included Build、Wrapper 版本和 JDK 要求。
- 选择 Gradle JVM、Gradle User Home、代理、离线模式和环境变量配置档案。
- 预估首次同步需要的网络访问与依赖下载。
- 显示执行项目配置脚本的信任警告。
- 允许仅浏览文件而不运行 Gradle 配置的安全模式。
- 导入过程可取消、重试、恢复；保留部分成功项目结构。
- 导入结果提供同步报告和失败项目定位。

### 4.3 同步机制

- 手动 Sync、文件变更自动 Sync、保存构建脚本后 Sync、启动时 Sync。
- 自动同步防抖、合并重复请求、取消旧请求、最新请求优先。
- 同步阶段：Wrapper/环境检查 → Settings/Build 结构 → 项目模型 → 插件/语言模型 → 依赖/Variant 模型 → 索引刷新。
- 同步状态：未同步、排队中、运行中、部分成功、成功、失败、取消、过期。
- 失败后保留最后一次成功快照，同时明确标识 stale 数据。
- 局部模型失败与整个 Build 配置失败分开呈现。
- 支持同步历史、差异比较和错误详情。
- 不将 Gradle Configuration Cache 描述成 IDE Sync Cache；Gradle 官方文档明确 IDE Sync 当前不从 Configuration Cache 获益。

## 5. Gradle Wrapper、发行版与运行环境管理

### 5.1 Wrapper 管理

- 解析 Wrapper 版本、distributionUrl、distributionType、distributionSha256Sum。
- Wrapper 状态：存在/缺失/损坏/权限异常/版本不兼容/下载失败。
- Wrapper 版本升级向导：选择版本、发行版类型、下载 URL、SHA-256 校验。
- Wrapper JAR 与脚本一致性检查。
- Wrapper 下载进度、缓存位置、磁盘空间、代理和证书错误处理。
- 支持项目指定 Wrapper、用户显式覆盖版本和恢复项目默认值。
- 不自动改写项目 Wrapper 文件；所有修改均预览并确认。

### 5.2 Gradle/JDK 环境

- Gradle JVM 与项目 Java Toolchain 分离管理。
- 检测 IDE Runtime、Gradle Daemon JVM、Java Toolchain、Android Studio/SDK JDK 的不同角色。
- 自动发现系统 JDK、Android Studio JBR、用户自定义 JDK。
- Gradle 版本与 JVM 兼容矩阵检查。
- Gradle Daemon JVM 参数、堆大小、编码、GC 参数和系统属性。
- JAVA_HOME、PATH、GRADLE_USER_HOME、GRADLE_OPTS、JAVA_OPTS 展示与诊断。
- Android SDK、NDK、CMake、Build Tools 和 SDK licenses 状态。
- 环境配置档案：项目级、用户级、工作区级；敏感值使用安全存储，不写入普通日志。
- 环境差异比较：IDE 内构建与终端构建使用的 JDK、变量和参数差异。

### 5.3 Daemon 管理

- Daemon 状态与日志入口、运行 JVM、Gradle 版本、PID（平台可用时）。
- Daemon 空闲/繁忙/停止/异常状态。
- Stop Daemons、停止当前 Build、连接失效恢复。
- Daemon JVM 参数变更提示重启。
- Daemon 数量和内存诊断；不擅自终止其他项目正在使用的 Daemon。
- 解释不同 Gradle 版本/JVM 参数导致多个 Daemon 实例并存的原因。

## 6. Gradle 命令行、命令构建器与参数系统

### 6.1 命令行能力

- 集成 Gradle Console / Run Anything 式命令入口。
- 自动选择 Wrapper 脚本；Windows 使用 `gradlew.bat`，Unix-like 平台使用 `./gradlew`。
- 命令历史、收藏、最近任务、常用模板和按项目隔离的历史。
- 命令自动补全：项目路径、Task、已知选项、常见参数值。
- 命令语法高亮、参数说明、未知参数提醒和拼写建议。
- 从任务树/构建配置界面生成 CLI 命令预览。
- 支持复制命令、在集成终端运行、通过 Tooling API 执行等不同执行方式。
- 显示完整命令、工作目录、环境变量差异、退出码、标准输出和标准错误。
- 命令执行前显示项目/任务/参数/危险选项摘要。

### 6.2 参数分类与 UI

参数定义必须是可版本化元数据，不应仅维护一个静态字符串列表：

- 全局选项：帮助、版本、详细程度、警告模式、控制台模式。
- 项目定位：`-p/--project-dir`、`-c/--settings-file`、`-b/--build-file`。
- Gradle User Home：`-g/--gradle-user-home`。
- 初始化脚本：`-I/--init-script`，支持多个脚本。
- JVM/系统属性：`-D`、`-P` 与环境变量。
- 执行控制：`--continue`、`--offline`、`--refresh-dependencies`、`--rerun-tasks`、`--dry-run`、`--exclude-task`。
- 性能：`--parallel`、`--max-workers`、`--build-cache`、`--configuration-cache`、`--configure-on-demand`（按版本和状态显示）。
- 日志/诊断：`--info`、`--debug`、`--stacktrace`、`--full-stacktrace`、`--warning-mode`、`--scan`（按可用性/许可与网络策略处理）。
- 文件监视/持续构建：`--continuous` 等。
- 任务专属选项：通过任务帮助、CLI 发现和插件元数据动态补充，不能假设全局可知。

每个参数定义包括：
- 参数名、短别名、类型、是否可重复、是否需要值、默认值。
- 最低/最高支持版本或版本范围。
- 互斥/依赖关系、适用任务和安全等级。
- UI 控件类型：开关、文本、数字、路径选择、枚举、多选。
- CLI 编码规则、Tooling API 对应字段（如存在）、文档链接和校验器。
- 来源：Gradle 官方、插件贡献、项目自定义或用户自定义。

### 6.3 命令模板

预置模板但不硬编码具体 Android 项目任务：

- `help` / `tasks` / `projects` / `properties`
- `clean`、`build`、`assemble`、`check`
- 指定 Project Path 的任务，如 `:app:assembleDebug`
- `dependencies`、`dependencyInsight`
- `buildEnvironment`、`outgoingVariants`（插件提供时）
- `test`、测试过滤参数（Java Test Plugin 支持时）
- `wrapper`、`init`
- `--scan`、性能诊断、缓存诊断等用户主动选择的命令。

模板必须按项目插件和 Gradle 版本过滤，不能把某个插件的任务误显示为 Gradle Core Task。

## 7. 任务系统与 Task Explorer

### 7.1 任务发现与模型

- 根项目与子项目任务树，按 Project Path 分组。
- Task 名称、路径、描述、组、所属项目、依赖/被依赖任务（模型支持时）。
- 默认任务、生命周期任务、插件任务、自定义任务的分类。
- Task 可用性、模型来源和最后发现时间。
- 任务搜索、过滤、收藏、最近执行、隐藏/显示和分组。
- Task 帮助详情：优先 `help --task` 等公开命令输出，不反射任务实例。
- 任务输入/输出、增量属性、缓存资格等信息仅在公开模型/插件报告可取得时显示。
- 不通过猜测 Task 名称或访问 AGP 私有任务对象来实现 Android 任务浏览。

### 7.2 执行控制

- 单任务、多任务、按顺序组合任务。
- 指定 Project Path、Task Options、全局 Gradle Options。
- 运行前参数预览和命令等价预览。
- BuildLauncher 参数、标准输入输出、ProgressListener 和 CancellationToken。
- 并发执行策略：同一 Build 默认串行化会修改同一 Build 状态的操作；不同 Build 可按资源预算并行。
- 停止当前任务、取消排队任务、取消同步和关闭连接。
- 任务执行状态：等待、配置、执行、成功、失败、跳过、缓存命中、取消、未知。
- 执行历史、重复执行、重新运行失败任务、复制任务命令。
- 支持构建完成后打开 APK/AAB/JAR、报告、测试结果等产物。

### 7.3 Task Graph

- 任务执行前显示可获得的任务依赖图/执行计划。
- 任务图节点：Task、Project、依赖边、最终产物。
- 支持过滤、展开、定位失败节点和执行状态覆盖。
- `--dry-run` 与实际执行图结果分开标注。
- 任务图不能通过运行时私有 API 猜测；可用模型不足时使用 Gradle 官方报告/CLI 输出或明确标注不可得。
- 大型任务图按需展开、分页和聚合，避免一次渲染全部节点。

## 8. Build / Sync / Test 执行工作流

### 8.1 Build

- Build Project、Rebuild、Clean、Assemble、Check、指定 Variant/Task。
- 构建队列、优先级、并发限制和取消。
- 构建前检查：Wrapper、JDK、SDK、依赖仓库、磁盘空间和项目同步状态。
- 构建输出按 Build、Project、Task、日志级别和时间分组。
- Build Result：成功、失败、取消、部分成功、无任务执行。
- 失败定位到 Task、Project、文件/行号（Gradle/插件输出确实提供时）。
- 产物定位与打开、文件大小/时间/Variant/Artifact 类型信息。
- 构建历史和同一任务前后结果比较。

### 8.2 Test

- 使用 Tooling API TestLauncher 的能力边界探测。
- 选择项目、Test Task、测试类、测试方法和过滤器。
- 测试发现、运行、取消、失败重试和测试历史。
- 解析测试事件、失败原因、堆栈、耗时和标准输出。
- 与 Test Explorer、编辑器源码跳转和 Debug Configuration 关联。
- 不能由 Tooling API 取得的测试细节通过 Gradle 测试报告或 CLI 适配。

### 8.3 Progress 与日志

- Gradle Operation Progress：Build、Project Configuration、Task、Test、Dependency Resolution 等可用事件。
- 进度事件归一化为稳定 UI 事件模型。
- 事件关联 operation ID、父子关系、时间戳、项目路径和任务路径。
- 标准输出/标准错误独立通道，支持 ANSI 色彩解析、纯文本模式和日志过滤。
- 日志搜索、复制、保存、自动滚动、暂停滚动、清屏视图（不清除原始记录）。
- 长日志流式存储和虚拟列表呈现。
- Progress 事件不保证总是提供精确百分比；没有可靠总量时显示阶段/活动状态，不伪造百分比。

## 9. 构建问题、诊断与 Build Analyzer

- 统一 Build Problem 模型：来源、严重级别、消息、详情、位置、任务、项目、问题 ID、解决建议和可用 Quick Fix。
- 解析 Tooling API BuildException、GradleException、BuildOperationFailure、Problem/Failure（版本支持时）及 CLI 输出。
- 区分配置阶段、依赖解析、任务执行、测试、插件应用、JDK/SDK 和 Wrapper 问题。
- Build Output 与 Problems 面板互相跳转。
- 错误分组、重复问题折叠、按模块/任务/严重级别过滤。
- Gradle Warning Mode 与弃用 API 报告。
- Configuration Cache 问题报告与问题分类。
- 依赖解析失败、仓库认证、TLS/代理、版本冲突诊断。
- AGP Build Analyzer 风格分析：任务耗时、关键路径候选、配置耗时、依赖解析耗时、缓存命中/未命中和任务执行分布。
- 只有数据源真实提供时才显示精确耗时/缓存原因；不能从普通日志推导不存在的内部指标。
- 诊断导出：文本、JSON、支持工单的脱敏报告。
- Quick Fix 先提供预览、影响范围、回滚方式；不自动修改用户构建逻辑。

## 10. Gradle 依赖管理与依赖分析

### 10.1 依赖视图

- 项目依赖、外部模块依赖、文件依赖、约束、平台/BOM、能力和变体。
- 按 Project、Source Set、Configuration、Variant、Compile/Runtime classpath 分组。
- 直接依赖与传递依赖区分。
- 依赖树、依赖路径、依赖来源、版本选择原因。
- 依赖冲突、版本升级/降级、被约束版本和排除规则。
- Artifact 文件、Classifier、类型、来源仓库和下载状态。
- 依赖搜索、定位声明位置和打开 Version Catalog。

### 10.2 依赖解析与诊断

- `dependencies`、`dependencyInsight`、`resolvableConfigurations` 等官方任务/报告能力按插件支持情况使用。
- Variant-aware dependency resolution：属性、Capabilities、平台、目标 JVM/Android 属性和变体匹配。
- 解析结果与声明结果分开保存。
- 依赖锁定、动态版本、Changing Module、锁文件更新。
- Version Catalog：versions/libraries/bundles/plugins、别名、引用和问题检查。
- Platforms/BOM、Constraints、Rich Versions、Resolution Rules。
- Repository：pluginManagement、dependencyResolutionManagement、项目级仓库、内容过滤和仓库优先级。
- Dependency Verification：Checksum/PGP、verification metadata、失败原因和更新向导。
- Dependency Substitution、Composite Build substitution、Project Dependency。
- Sources/Javadoc 下载与源码关联。
- 依赖许可证、组件元数据和 SBOM 导出（数据源/格式另行确定）。

### 10.3 依赖编辑 UI

- Add Dependency：坐标搜索、版本选择、Configuration 选择、Catalog Alias 选择。
- Edit/Remove Dependency：展示影响模块、变体和引用。
- Migrate to Version Catalog：生成 libs.versions.toml 与脚本修改预览。
- Upgrade/Downgrade：比较版本、变更范围和依赖图差异。
- Exclude/Constraint/Force/Platform 等高级配置向导。
- 依赖声明编辑器必须保留 Kotlin DSL/Groovy DSL 的语义，不做危险的纯文本拼接。

## 11. Android Gradle Plugin 与 Android 项目集成

### 11.1 Android 项目模型

- Android Application / Library / Dynamic Feature / Test 等模块识别。
- Compile SDK、Min SDK、Target SDK、Build Tools、NDK、CMake 配置。
- Build Types、Product Flavors、Flavor Dimensions、Variant。
- Variant 过滤、启用/禁用状态、Variant 对应 Source Set。
- Manifest、资源、Java/Kotlin、JNI、Assets 和生成源码目录。
- Android Dependencies、Variant-aware Dependency、测试 Variant。
- APK/AAB、Mapping、Manifest、资源包等构建产物关联。

### 11.2 Variant 与 Artifact

- 优先通过 AGP 公开 Variant API/公开模型取得 Variant 信息。
- Variant API 的插件扩展只用于需要自定义构建逻辑的场景；IDE 读取项目时不要求强制向每个项目注入插件。
- 使用公开 Artifact API 获取中间/最终产物能力；对无法通过 Tooling API 直接取得的数据，采用公开报告或插件适配器。
- Build Variant Selector：选择当前 IDE 目标 Variant。
- Variant 与编辑器 Source Set、依赖、运行配置、测试配置联动。
- Variant 切换触发必要的模型刷新和索引更新，不清空无关编辑状态。
- 不访问 AGP 内部 Task 实例，不依赖任务名称猜测产物路径。

### 11.3 Android 构建 UI

- Build Variants 工具窗口。
- SDK/NDK/JDK 环境检查与修复建议。
- APK Analyzer 风格产物检查入口：文件、大小、包结构、Manifest、DEX/资源等（分析能力另设专项）。
- Build Analyzer 风格构建耗时与性能分析。
- Signing Config 状态展示；敏感密钥只通过安全设置管理，日志不得输出密码/私钥。
- Manifest/资源合并问题与来源定位（以 AGP 报告能力为准）。

## 12. Gradle 配置文件、DSL 与 Project Structure

### 12.1 文件与配置模型

- `settings.gradle(.kts)`：rootProject、include、includeBuild、pluginManagement、dependencyResolutionManagement。
- `build.gradle(.kts)`：plugins、repositories、dependencies、tasks、extensions。
- `gradle.properties`：项目级与用户级属性及覆盖关系。
- `gradle/libs.versions.toml`：版本目录。
- Wrapper properties 与 Wrapper JAR。
- Dependency Locking / Verification Metadata。
- Init Scripts：项目/用户/Gradle 安装级脚本来源与生效顺序。
- Build Logic：buildSrc、Convention Plugins、Included Build、Precompiled Script Plugins。
- Kotlin DSL / Groovy DSL 区分与语言服务集成。

### 12.2 Project Structure UI

参考 Android Studio Project Structure 体验，规划：
- Project：Gradle Wrapper、Gradle Plugin、项目名称和根目录。
- SDK Location：JDK、Android SDK、NDK、CMake。
- Modules：模块插件、Namespace、Compile SDK、Min/Target SDK、Build Features。
- Dependencies：模块/库/文件依赖、Configuration 和 Version Catalog。
- Repositories：插件仓库、依赖仓库、镜像和凭据引用。
- Build Variants：Build Type、Flavor、Variant。
- Build Tools：Gradle 参数、Daemon JVM、缓存、并行和构建日志。
- Variables：项目变量、环境变量和 Gradle Properties。
- Signing：签名配置引用与安全存储。
- Advanced：Init Scripts、Composite Builds、Build Logic、Dependency Verification。
- 每个设置页提供当前值、来源、覆盖层级、配置文件位置和修改预览。

### 12.3 DSL 辅助能力

- Gradle Kotlin DSL / Groovy DSL 语法识别、格式化、补全和导航。
- 插件 ID、Extension、Task、Configuration、Dependency Handler 的上下文提示。
- Version Catalog Alias 补全与引用跳转。
- Gradle API 文档、插件文档和 DSL Reference 快速访问。
- 配置错误与弃用 API 提示。
- 语义能力必须来自 Gradle/语言模型或语言服务；ATS 语法高亮不能冒充 DSL 类型检查。

## 13. Gradle 属性、设置与运行配置

### 13.1 配置来源层级

清晰呈现以下来源及优先级/覆盖关系（按 Gradle 对具体属性的正式规则实现）：
- 命令行参数；
- JVM System Properties；
- Gradle Project Properties；
- 环境变量；
- 项目 gradle.properties；
- Gradle User Home gradle.properties；
- Init Script；
- Wrapper 配置；
- IDE 自身的 Gradle 项目设置。

不将 IDE 自身设置伪装成 Gradle 原生属性。每个值展示来源、是否生效、是否敏感和作用范围。

### 13.2 Run Configuration

- Gradle Run Configuration：项目、任务、参数、工作目录、Gradle JVM、环境变量。
- Before Run Tasks：执行前置任务（需处理失败和取消）。
- 单任务/多任务、测试过滤、持续构建配置。
- VM Options、System Properties、Project Properties。
- Gradle User Home、离线模式、Wrapper 版本覆盖。
- 配置模板、共享配置、项目级/用户级配置。
- 运行配置导入/导出与版本控制策略。
- 命令预览、执行方式选择和参数验证。

### 13.3 Settings 管理

- 全局默认值、项目覆盖值、临时单次覆盖值。
- 自动 Sync 策略、Sync 防抖和失败重试策略。
- 并行任务上限、构建队列、日志级别和日志保留。
- 缓存策略、Wrapper 下载策略、代理和证书。
- Gradle JVM 自动选择/手动固定。
- 可信项目策略、Init Script 白名单和执行确认。
- 远程构建/企业仓库配置（后续按支持的 Gradle Enterprise/Develocity 集成能力单独评估）。

## 14. Gradle 构建性能与缓存管理

- Gradle Daemon：状态、JVM 参数、日志、停止和故障诊断。
- Build Cache：本地/远程缓存配置状态、启用方式、缓存命中/未命中报告（数据源可用时）。
- Configuration Cache：启用、问题报告、兼容性状态、失效原因和迁移建议。
- Parallel Execution：并行开关、最大 Worker 数、资源限制。
- Configure-on-Demand：版本状态与限制提示。
- File System Watching：状态、文件系统支持与故障降级。
- Dependency Cache：缓存目录、大小、清理策略和离线可用性。
- Incremental Build：任务输入输出、UP-TO-DATE、FROM-CACHE、NO-SOURCE、SKIPPED 等状态解释。
- Build Scan / Develocity：用户主动启用、隐私/上传确认、链接和许可要求。
- Build Performance Report：配置阶段、依赖解析、任务耗时、关键路径和历史趋势。
- Gradle Profiler 集成（独立工具/外部进程适配），用于可重复性能实验。
- Cache 清理必须区分项目缓存、用户级依赖缓存、Build Cache、Configuration Cache；危险清理操作提供空间预估和确认。
- UI 不应声称 IDE Sync 使用了 Configuration Cache；Gradle 当前文档说明 IDE Sync 不使用该缓存。

## 15. Gradle 安全、可信任与供应链

- 导入项目时显示 Gradle Build Script 可能执行任意代码的安全提示。
- 工作区信任状态、受限模式和项目执行授权。
- Gradle Wrapper 分发下载校验、Wrapper JAR 来源/校验策略。
- Dependency Verification：Checksum/PGP 验证元数据管理。
- Dependency Locking：锁定状态和更新差异。
- Repository Content Filtering 与仓库来源审计。
- 凭据引用、安全存储、环境变量注入和日志脱敏。
- Init Script 全局影响范围提示；显示脚本路径、来源和启用状态。
- Build Scan/远程缓存/企业服务的网络数据上传前展示数据范围和授权。
- 不在 UI、Build Log、崩溃报告或普通项目文件中明文保存凭据。
- 供应链报告、SBOM、许可证和依赖来源信息作为后续扩展。

## 16. Gradle 插件开发与构建逻辑支持

- 插件 ID、版本、Plugin Portal/仓库来源和应用位置。
- Gradle Plugin DSL 与 legacy buildscript classpath 区分。
- Plugin Management / Resolution Strategy 视图。
- Convention Plugin、Precompiled Script Plugin、buildSrc、build-logic Included Build。
- 自定义 Task、Task Options、Task Inputs/Outputs 和 Task Properties（仅通过公开模型/插件元数据）。
- Gradle Plugin Development 插件项目识别与测试。
- Gradle TestKit 测试任务、测试结果和 Fixture 项目运行。
- Plugin Validation、Configuration Cache Compatibility、Isolated Projects 兼容性检查。
- 自定义 Tooling Model Provider 插件模板与 API 兼容测试。
- 插件开发者诊断：任务配置耗时、配置缓存问题和弃用 API（数据来源可用时）。
- 插件仓库搜索与安装只提供可审计来源，不自动修改项目脚本。

## 17. 多版本兼容、能力探测与降级策略

### 17.1 兼容矩阵

必须分别管理：
- Tooling API Client 版本；
- 目标 Gradle Wrapper 版本；
- IDE 进程 JVM；
- Gradle Daemon JVM；
- Java Toolchain；
- Android Gradle Plugin 版本；
- Kotlin Gradle Plugin / Kotlin Multiplatform 插件版本；
- Android SDK/Build Tools/NDK 版本。

Tooling API 的兼容保证不是无限向前/向后兼容。启动连接前应按 Gradle 官方兼容矩阵和当前 Tooling API 版本计算支持范围；不要把“能连接”视为所有模型和功能都兼容。

### 17.2 Capability Registry

每个能力声明：
- Capability ID / Schema Version；
- 最低 Tooling API / Gradle / AGP 版本；
- 是否为公开稳定 API、Incubating 或实验能力；
- 查询入口与数据来源；
- 支持的项目类型；
- 失败/缺失时的降级方式；
- 自动化测试覆盖版本；
- 文档来源与最后审计时间。

### 17.3 版本适配策略

- 采用 Adapter Registry，不在 UI 中散布 Gradle 版本 if/else。
- Tooling API DTO 转换为 ZeroStudio 稳定模型。
- 对 Incubating API 独立封装并可关闭。
- 新 Gradle 版本先进入兼容测试，再提高推荐级别。
- 旧版本保留必要的 CLI/文件解析回退。
- 不因模型字段缺失而填入猜测值。
- 模型 Schema 升级、持久化索引迁移和项目重同步可独立执行。

## 18. UI / UX 全面规划（Jetpack Compose + Material 3）

所有 ZeroStudio Android UI 遵循现有 Compose + Material 3 规范；桌面端 UI 应复用领域模型和操作契约，但独立适配键鼠、多窗口与桌面布局。

### 18.1 Gradle 工具窗口

- Gradle Projects：Build Root、Included Build、项目与模块树。
- Tasks：任务树、搜索、收藏、运行和上下文菜单。
- Dependencies：依赖树、依赖分析和版本管理。
- Build Variants：Android Variant 选择与状态。
- Build Output：日志、任务执行、进度和结果。
- Build Problems：同步/构建/依赖/配置诊断。
- Build Analyzer：任务耗时、缓存和性能洞察。
- Gradle Console：命令输入、历史、参数建议。
- Gradle Daemons：Daemon 状态和诊断。
- Build History：历史构建、任务比较和产物入口。

### 18.2 主要界面

1. **Gradle Project Import Wizard**：项目识别、Wrapper、JDK、SDK、信任和首次同步。
2. **Gradle Tool Window**：项目树与任务树。
3. **Task Details**：Task 描述、所属项目、参数、依赖和执行入口。
4. **Run Gradle Task**：任务选择、参数构建、执行方式和命令预览。
5. **Build Output**：阶段/任务/日志/问题分栏。
6. **Build Problems**：问题分组、过滤、定位和修复预览。
7. **Dependencies**：依赖图、版本冲突、来源和 Artifact。
8. **Project Structure**：Project、SDK、Modules、Dependencies、Repositories、Build Tools。
9. **Build Variants**：Build Type、Flavor、Variant 与 Source Set。
10. **Gradle Settings**：Gradle JVM、User Home、Daemon、缓存、代理、同步策略。
11. **Gradle Run Configurations**：任务、参数、环境变量和 VM Options。
12. **Wrapper Manager**：版本、发行版、下载、校验和升级。
13. **Build Analyzer**：任务耗时、缓存命中、配置阶段和性能历史。
14. **Gradle Console**：可补全命令行、命令历史和输出。

### 18.3 交互与状态规范

- 每个操作明确展示执行对象、Build Root、Project Path 和 Wrapper 版本。
- 长任务提供进度、阶段、取消和后台运行状态。
- 同步与构建并发时提供资源冲突/排队反馈。
- 错误支持复制详情、打开来源文件、查看完整堆栈。
- 设置项提供默认值、当前值、来源、影响范围和恢复默认。
- 危险操作（清缓存、改 Wrapper、改依赖、执行 init script）提供二次确认。
- 适配手机、平板、折叠屏和桌面窗口；复杂图表/树形模型使用虚拟化和按需加载。

## 19. 与编辑器、索引、终端和调试器的集成

- Gradle 项目模型驱动模块树、Source Set、源码目录和资源目录索引。
- Gradle Dependency Model 为 Classpath、外部库导航、源码下载和代码补全提供依据。
- Build Script 语言服务读取 Gradle/插件模型，不将 Gradle DSL 解析等同普通 Kotlin 源码解析。
- Build Problems 与编辑器诊断统一跳转协议，但保留问题来源和规则 ID。
- Task/Variant 与 Run Configuration、Test Explorer、Debugger 关联。
- Gradle Console 与 Terminal 区分：Console 是 Gradle 专用执行/模型会话；Terminal 是通用 Shell。
- 构建输出中的文件路径/行列位置可导航至编辑器。
- 构建产物与 APK Analyzer、Library Browser、Artifact Browser 集成。
- 构建成功/失败状态可作为项目分析和 CI 状态输入。
- 构建模型变更触发必要的 Symbol/Reference/Dependency Index 更新。

## 20. 持久化、缓存与可观测性

- Project Identity：稳定识别 Build Root、项目路径和关联工作区。
- Sync Snapshot：保存最近成功模型与模型版本。
- Build History：任务、参数、时间、结果、输出引用和产物元数据。
- Model Cache：按 Gradle/AGP/Tooling API/Schema 版本和配置指纹隔离。
- Task Metadata Cache：过期时间和重新发现策略。
- Dependency Snapshot：配置/Variant/解析结果与时间戳。
- Settings Store：区分项目共享设置与用户本地设置。
- Event Trace：连接、模型请求、同步、任务执行、取消和错误的关联 ID。
- 指标：连接耗时、同步阶段耗时、模型查询耗时、任务耗时、内存、日志量、取消延迟。
- 日志脱敏：路径、用户名、Token、仓库凭据和环境变量按策略处理。
- 缓存损坏可重建，不影响项目原始文件和 Gradle 自己的缓存。

## 21. 测试与质量门槛

### 21.1 测试矩阵

- Gradle Wrapper：最低支持版本、主流 LTS/稳定版本、最新支持版本。
- Tooling API Client 与目标 Gradle 版本组合。
- JDK/Gradle Daemon JVM 组合。
- Android Gradle Plugin 版本与 Android 项目类型。
- Kotlin DSL / Groovy DSL。
- 单项目、多项目、Composite Build、buildSrc、build-logic。
- 离线、代理、私有仓库、认证失败、TLS 错误。
- 模型查询失败、部分模型失败、配置脚本异常。
- 长任务取消、Daemon 崩溃、连接中断和重试。
- 大量 Task/Project/Dependency 的性能与 UI 虚拟化。
- Configuration Cache、Build Cache、Parallel、Isolated Projects 兼容性。

### 21.2 测试类型

- Unit：命令参数解析、版本协商、模型归一化、状态机、错误映射。
- Integration：真实 Gradle Wrapper、Tooling API、模型、任务执行和测试执行。
- Functional：导入、同步、执行、取消、问题定位、依赖查询。
- Compatibility：多版本 Gradle/AGP/JDK 矩阵。
- Security：恶意/不可信构建脚本提示、凭据脱敏、危险操作确认。
- UI：Compose 状态、长日志、任务树、同步进度和错误状态。
- Performance：大型多模块项目同步、任务发现、依赖模型、日志吞吐和内存占用。
- Regression：固定 Fixture Build 与模型快照差异。

### 21.3 完成标准

每个功能分别记录：
- SPEC：规格与 API 契约；
- SOURCE：实现代码；
- WIRED：与真实 Gradle 项目/应用接通；
- BUILD：构建成功；
- TEST：自动化测试；
- COMPAT：Gradle/AGP/JDK 兼容验证；
- SECURITY：安全边界验证；
- PERF：性能基线；
- UI：交互与状态验收。

不得将只有 UI 原型、命令拼接或静态文件解析的能力标记为 Tooling API 完成。

## 22. 分阶段实施路线

| 阶段 | 目标 | 主要交付 |
|---|---|---|
| Phase 0 — Audit | 审计当前 Gradle 相关模块、依赖、构建流程和旧实现 | 现状矩阵、模块边界、兼容目标 |
| Phase 1 — Integration Foundation | Tooling API Client、Wrapper、连接、JVM 环境 | 可连接真实 Gradle Build |
| Phase 2 — Project Import & Sync | 项目发现、Build 结构、同步状态、部分失败 | 完整项目导入/同步 |
| Phase 3 — Models & Capability Registry | Tooling Models、BuildAction、自定义模型框架 | 版本化项目模型 |
| Phase 4 — Task Explorer | 任务发现、搜索、参数、执行和取消 | Gradle Tasks 工作台 |
| Phase 5 — Build/Test/Output | Build、Test、进度、日志、结果和问题 | 完整构建执行闭环 |
| Phase 6 — Dependency & Repository | 依赖树、冲突、仓库、Catalog、Locking、Verification | 依赖管理中心 |
| Phase 7 — Android/AGP | Android 模型、Variant、SDK、Artifact | Android Studio 风格 Android 构建能力 |
| Phase 8 — Project Structure & Settings | DSL、Gradle JVM、属性、运行配置、Wrapper 管理 | 完整 Gradle 设置系统 |
| Phase 9 — Performance & Security | Daemon、缓存、Build Analyzer、供应链安全 | 构建性能与安全中心 |
| Phase 10 — Plugin & Build Logic | 插件开发、Convention Plugin、TestKit、自定义模型 | Gradle 扩展开发工作台 |
| Phase 11 — IDE Integration | 编辑器、索引、终端、测试、调试、桌面工具窗口联动 | 完整 IDE 工程体验 |
| Phase 12 — Compatibility & Ecosystem | 多版本矩阵、扩展 API、企业仓库/远程缓存等 | 稳定可扩展的 Gradle IDE 平台 |

可以并行研究，但实现依赖应先建立连接、模型和状态契约，再建设任务/依赖/Android UI。不要先做静态任务列表或假模型界面。

## 23. 明确边界与禁止事项

- 不将 Tooling API 宣称为 Gradle 全部功能的覆盖层；缺少公开模型时使用 CLI、官方报告或受控插件扩展。
- 不将 Gradle CLI 解析输出伪装成 Tooling Model。
- 不把 Gradle Configuration Cache 与 IDE 项目同步缓存混为一谈。
- 不通过反射或内部 API 获取 AGP Task、内部 Variant 对象或私有构建状态。
- 不依赖具体 Android 项目中的固定任务名称；任务必须动态发现。
- 不默认把 IDE 自身 JDK、Gradle Daemon JVM 和 Java Toolchain 设为同一个。
- 不自动更改项目 Wrapper、仓库、依赖、Gradle 属性或签名配置。
- 不在 UI 线程执行连接、同步、依赖解析、构建或大型日志解析。
- 不因一次同步失败就清空最后一次成功模型。
- 不在缺少数据源时虚构任务百分比、缓存命中原因、依赖来源或构建耗时。
- 不把 Gradle Build Script 当成安全的纯配置文件；项目配置阶段可能执行任意代码。
- 不在 Gradle 日志、模型缓存或崩溃报告中泄漏凭据。
- 不提前拆分大量空模块；以真实职责和依赖方向决定模块边界。

## 24. 官方资料与产品参考

### Gradle 官方

- [Tooling API User Guide](https://docs.gradle.org/current/userguide/tooling_api.html)
- [Tooling API Javadoc](https://docs.gradle.org/current/javadoc/)
- [Command-Line Interface](https://docs.gradle.org/current/userguide/command_line_interface.html)
- [Gradle Build Lifecycle](https://docs.gradle.org/current/userguide/build_lifecycle.html)
- [Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)
- [Gradle Build Environment](https://docs.gradle.org/current/userguide/build_environment.html)
- [Gradle Daemon](https://docs.gradle.org/current/userguide/gradle_daemon.html)
- [Dependency Management](https://docs.gradle.org/current/userguide/core_dependency_management.html)
- [Version Catalogs](https://docs.gradle.org/current/userguide/version_catalogs.html)
- [Dependency Verification](https://docs.gradle.org/current/userguide/dependency_verification.html)
- [Dependency Locking](https://docs.gradle.org/current/userguide/dependency_locking.html)
- [Build Cache](https://docs.gradle.org/current/userguide/build_cache.html)
- [Configuration Cache](https://docs.gradle.org/current/userguide/configuration_cache.html)
- [Initialization Scripts](https://docs.gradle.org/current/userguide/init_scripts.html)
- [Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html)
- [Gradle Plugin Development](https://docs.gradle.org/current/userguide/custom_plugins.html)
- [Gradle TestKit](https://docs.gradle.org/current/userguide/test_kit.html)

### Android Studio / AGP

- [Android Gradle Build Overview](https://developer.android.com/build/gradle-build-overview)
- [Android Project Structure](https://developer.android.com/studio/projects)
- [Extend the Android Gradle Plugin](https://developer.android.com/build/extend-agp)
- [Android Build Variants](https://developer.android.com/build/build-variants)
- [Android Build Analyzer](https://developer.android.com/studio/build/build-analyzer)

### IntelliJ IDEA

- [Gradle Projects](https://www.jetbrains.com/help/idea/work-with-gradle-projects.html)
- [Build Tool Window](https://www.jetbrains.com/help/idea/build-sync-tool-window.html)
- [Tool Windows](https://www.jetbrains.com/help/idea/tool-windows.html)
- [Getting Started with Gradle in IntelliJ IDEA](https://www.jetbrains.com/help/idea/getting-started-with-gradle.html)

> 官方文档会持续更新。实现时必须核对所选 Gradle、Tooling API、AGP 和 JDK 版本的具体 API 状态；本文链接是研究入口，不代表所有版本均具备相同能力。

---

**维护规则：** 本文是完整能力规划，不是当前实现状态报告。Phase 0 必须先审计 ZeroStudio 当前 Gradle 模块、构建入口、依赖管理和已有 UI/服务；每项功能记录 SPEC/SOURCE/WIRED/BUILD/TEST/COMPAT/SECURITY/PERF 状态。只有通过真实 Gradle Wrapper 项目集成测试后，才能标记为已实现。


## 25. Android / Gradle 工程配置解析、编辑与可视化工作台

本章进一步细化 Android Studio 的 Project Structure、Android Project View、Build Variants，以及 IntelliJ IDEA 的 Gradle Tool Window、依赖分析和 Gradle Run Configuration 等公开工作流。目标是让 ZeroStudio 不仅能读取 Gradle 模型，还能把项目配置转化为可检查、可编辑、可预览、可验证的结构化工程设置。

参考依据：
- Android Studio Projects overview：Project/Module、Android/Project 两种文件视图、Project Structure、SDK Location、Variables、Modules、Dependencies、Build Variants。
- Android Studio Configure your build：顶层与模块级 Build Script、SDK 配置、插件和依赖声明。
- Android Studio Configure build variants：Build Types、Product Flavors、Flavor Dimensions、Variant、Source Set 优先级。
- IntelliJ IDEA Gradle Tool Window：项目链接/解绑、忽略项目、刷新依赖、依赖图和 Task 操作。
- IntelliJ IDEA Gradle Dependency Analyzer：已解析、未解析、冲突和传递依赖分析。
- IntelliJ IDEA Gradle Run Configuration：Gradle Project、任务参数、并行实例、共享配置。
- IntelliJ IDEA Kotlin DSL Migration：Groovy/Kotlin DSL 文件迁移、同步、补全和检查。

### 25.1 配置文件发现与统一配置语义模型

对 Android/Gradle 项目建立完整配置文件注册表和语义解析器，至少识别：

- Settings：`settings.gradle`、`settings.gradle.kts`，rootProject.name、include、includeBuild、pluginManagement、dependencyResolutionManagement、版本目录声明。
- Root Build：根级 `build.gradle(.kts)`、插件版本声明、公共仓库/约定、subprojects/allprojects 配置（只分析，不鼓励滥用）。
- Module Build：各模块 `build.gradle(.kts)`、plugins、android、kotlin、java、dependencies、repositories、tasks。
- Gradle Properties：项目级、用户级属性，Wrapper 与 JVM 参数、缓存/并行/Daemon 配置。
- Version Catalog：默认及命名 Catalog、versions/libraries/bundles/plugins、引用和别名。
- Build Logic：buildSrc、build-logic、Included Build、Convention Plugins、Precompiled Script Plugins。
- Wrapper：properties、distribution URL、校验和、脚本与 Wrapper JAR。
- Dependency Governance：锁文件、verification metadata、组件元数据、仓库内容过滤规则。
- Android 配置：Manifest、资源 Source Set、Build Type/Flavor/Variant、签名配置引用、Packaging、Build Features、Compile Options、Lint、Test Options、Compose/BuildConfig 等插件配置。
- Kotlin/Java 配置：Toolchain、语言/API/JVM Target、编译器选项、Kotlin Compiler Plugin、KSP/KAPT、Java Compile Options。
- Native 配置：NDK、CMake、ABI Filters、externalNativeBuild、Prefab 和 JNI 源码目录。
- 测试配置：JUnit/TestNG 等 JVM 测试插件、Android Unit Test、Instrumented Test、Test Fixtures、测试设备和测试报告配置。

配置模型必须保留原始文件、DSL 类型、语法节点范围、声明位置、来源层级、解析状态和关联 Gradle Model。不能把动态 Groovy/Kotlin DSL 当作可通过静态 AST 完全求值的普通数据文件。

### 25.2 多视图 Project Explorer

实现类似 Android Studio Project 窗口的多视图，而不是只有文件系统树：

- **Android View**：按模块和 Android 语义组织 Manifests、Kotlin/Java、Resources、Assets、JNI、Generated Sources、Tests、Gradle Scripts。
- **Project View**：完整真实目录结构，显示隐藏文件、构建脚本、Wrapper、Gradle 缓存相关文件和所有源目录。
- **Packages View**：按包/命名空间聚合源代码。
- **Modules View**：按 Gradle Project Path、插件类型、模块依赖组织。
- **Problems View**：配置解析错误、同步错误、依赖问题和构建问题。
- **Generated Sources View**：区分生成目录、生成来源任务、是否可编辑及清理规则。
- **Resources View**：Android Manifest、资源目录、资源限定符和合并来源。
- **Build Logic View**：buildSrc、Included Build、Convention Plugin 与插件工程。
- **Favorites / Scope / Recent**：收藏路径、项目范围、最近访问文件和最近任务。

视图节点必须映射到真实文件/目录或真实 Gradle Model；合成分组不可伪装成磁盘目录。Android View 与 Project View 切换不得改变文件本身或丢失路径定位。

### 25.3 配置解析与来源追踪

建立 Config Inspector，能够从 UI 反向追踪配置来源：

- 当前生效值、默认值、继承值、覆盖值、未解析值。
- 声明位置：文件、行列、语法节点、Gradle Project Path。
- 来源：Gradle DSL、Gradle Property、环境变量、CLI 参数、插件默认值、AGP 默认值、Tooling Model。
- 解析置信度：Gradle 实际模型确认、静态语法解析、规则推断、未知/动态。
- 同一属性多处声明时显示优先级、覆盖链和最终生效结果。
- 动态配置、Provider、环境条件、任务执行期才确定的值标记为动态/不可静态确认。
- 支持从 Project Structure 属性跳转到 Build Script 原始声明。
- 支持从 DSL 节点反向查看受影响模块、Variant、Task 和 Dependency。
- 显示 Gradle/AGP 版本支持状态、废弃状态和迁移建议。

必须区分“源文件声明值”和“Gradle 配置完成后实际生效值”。静态解析器不能单独声称知道动态脚本最终值。

### 25.4 配置编辑器与安全写回引擎

UI 修改必须经过统一 Configuration Edit Transaction：

1. 读取原始文件和版本指纹；
2. 解析语法树并定位目标声明；
3. 检查 DSL 类型、Gradle/AGP 版本和目标插件；
4. 生成最小范围语法编辑，不重写无关格式；
5. 展示 Diff、受影响模块/Variant/依赖和风险；
6. 用户确认后写入临时文件并校验；
7. 原子替换文件，保留编码、BOM、换行和注释；
8. 触发必要的 Gradle Sync；
9. 同步失败时保留编辑结果与失败诊断，不擅自回滚用户已经确认的修改；提供显式撤销事务。

编辑能力：
- Gradle DSL 语法树级编辑，而非正则替换或整文件模板覆盖。
- Kotlin DSL / Groovy DSL 双向识别；不自动将一个 DSL 转换为另一个。
- 保留注释、空白、导入、插件别名和用户排序。
- 配置重复、冲突、不可识别表达式时要求用户在源码编辑器处理。
- 对未知 DSL 节点采取保守写回策略，不能删除或格式化掉不理解的内容。
- 支持批量修改多个模块，但每个文件单独展示变更和回滚点。
- 支持 Undo/Redo、外部文件变更冲突检测和编辑器并发修改检测。

## 26. Android Project Structure 配置界面

参考 Android Studio Project Structure 的公开栏目，建设 Compose Material 3 的结构化配置中心。栏目可根据项目插件能力动态显示，不应对非 Android 模块展示无意义设置。

### 26.1 Project 页面

- 项目名称、根目录、Gradle Build Root、项目类型。
- Gradle Wrapper 版本、Gradle Plugin/AGP 版本、Wrapper 发行版。
- Plugin Management 仓库、Dependency Repositories、版本目录。
- Gradle User Home、Gradle JVM、项目同步状态。
- 项目级变量、Gradle Properties 和 Build Logic 入口。
- 显示 Gradle/AGP/Kotlin/JDK 兼容矩阵和升级风险。
- 版本变更预览：关联 Wrapper、插件版本目录、插件声明和兼容性报告。

### 26.2 SDK Location 页面

- Gradle JVM / Daemon JVM 与 Java Toolchain 分开展示。
- Android SDK Location、SDK Platform、Build Tools。
- NDK、CMake、LLDB 等 Native 工具链（项目实际需要时显示）。
- SDK/NDK 安装状态、缺失组件、版本冲突和磁盘空间。
- SDK Manager 式组件清单、下载/安装进度和许可状态（具体下载能力需遵循官方 SDK 工具链）。
- 项目级路径、用户默认路径和环境变量来源。
- 支持路径浏览、校验、切换、恢复默认；路径变更需说明会触发的 Sync/Native Rebuild。

### 26.3 Variables 页面

- 项目自定义变量和 Gradle Properties。
- 环境变量引用、系统属性和 CLI Project Properties。
- 变量名称、值、类型、来源、作用范围、是否敏感、是否被引用。
- 未使用变量、未定义变量、重复定义和覆盖链检查。
- 密钥/凭据只能引用安全存储或外部环境，不在普通 UI/日志明文展示。
- 对 Build Script 中无法静态求值的表达式标注“动态值”。

### 26.4 Modules 页面

按模块类型动态显示：
- Android Application：Namespace、Application ID、SDK、Version、Build Types、Flavors、Signing、Packaging、Build Features、Test Options。
- Android Library：Namespace、SDK、Consumer Rules、Publishing、Build Features、Variant。
- Dynamic Feature：Base Module 关联、交付配置和 Variant 兼容。
- Java/Kotlin Library：Toolchain、语言/API/JVM Target、依赖、测试。
- Kotlin Multiplatform：Targets、Source Sets、Hierarchy、编译目标和依赖。
- Native Module：NDK/CMake、ABI、Native Build、Prefab。
- Gradle Plugin / Build Logic：Plugin ID、Implementation Class、Gradle API、TestKit 和发布配置。
- 模块路径、目录、插件、Source Sets、依赖关系和任务集合。
- 支持新增/移除模块、改名、移动目录和 Gradle Project Path 更新；操作必须先预览 settings 与目录变更。

### 26.5 Dependencies 页面

- 直接依赖、传递依赖、模块依赖、文件依赖、约束、平台/BOM。
- 依赖声明所在 Build Script 或 Version Catalog 位置。
- Configuration、Variant、Compile/Runtime/Test classpath 维度。
- 依赖版本、选中版本、版本选择原因、仓库来源、Artifact、许可证（数据可得时）。
- Add / Edit / Remove、Exclude、Constraint、Force、Platform、Catalog Alias。
- 将依赖迁移到 Version Catalog，支持已有别名复用和冲突处理。
- 依赖修改前展示影响的模块、配置、Variant、传递依赖和可能的 API 变化。
- 依赖解析失败时显示仓库、认证、TLS、版本和 Variant 匹配诊断。

### 26.6 Build Variants 页面

- Build Types、Product Flavors、Flavor Dimensions 和最终 Variant。
- Variant 组合预览及数量估算，避免维度组合爆炸。
- Build Type：debuggable、minify、shrink、signing、applicationIdSuffix、versionNameSuffix、资源/编译/打包配置。
- Product Flavor：dimension、applicationId、SDK、版本号、资源和 BuildConfig 字段等。
- Variant Filter / Variant API 配置状态（仅公开模型可得部分）。
- Source Set：main、build type、flavor、组合 variant、test、androidTest。
- Source Set 目录是否存在、Manifest/资源/代码合并优先级和冲突来源。
- 当前 IDE Active Variant、构建任务和 Run Configuration 关联。
- 变更 Flavor Dimension/Variant 时显示受影响 Source Set、任务和依赖模型。
- 明确区分“IDE 当前选中 Variant”和“Gradle 实际执行任务所决定的构建目标”。

### 26.7 Signing 页面

- Signing Config 列表、关联 Build Type/Variant。
- Keystore 路径、Key Alias、证书摘要/有效期/签名算法等非秘密元信息。
- 密码、私钥等敏感信息只使用安全存储/运行时输入，不显示明文。
- Signing Config 引用、缺失文件、证书过期、Variant 未配置等诊断。
- Debug/Release 签名配置差异。
- 不提供绕过签名校验或隐藏签名来源的功能；本功能只管理合法构建签名配置和安全存储。
- 修改签名配置必须确认影响的 Variant 与发布产物。

### 26.8 Build Tools / Advanced 页面

- Build Features：View Binding、BuildConfig、Data Binding、Compose 等插件支持的功能开关。
- Compile Options：Java Source/Target Compatibility、Kotlin JVM Target、Toolchain、Compiler Options。
- Packaging：资源/Native 库排除、合并、Pick First、压缩等公开 DSL。
- Lint：规则、严重级别、Baseline、检查范围和报告。
- Test Options：Runner、Execution、Orchestrator、Animations、Test Fixtures 等插件支持配置。
- Build Cache、Configuration Cache、Parallel、Workers、Daemon、File System Watching。
- R8/ProGuard、资源压缩、Native 符号和构建产物设置。
- Advanced DSL 编辑器入口与官方 DSL 文档链接。

## 27. Android 模块创建、项目创建与项目迁移向导

参考 Android Studio New Project / New Module 公开工作流，提供从模板到可构建项目的完整向导。

### 27.1 New Project Wizard

- 项目类型：Empty Compose Activity、Views Activity（仅当未来明确支持）、Android Library、Java/Kotlin Library、Native/CMake、Kotlin Multiplatform 等。
- 设备目标：Phone/Tablet、Wear OS、TV、Automotive 等，仅对具备对应模板/插件支持的目标展示。
- 项目名称、保存路径、Package/Namespace、Application ID。
- 语言与 UI 技术、最低 SDK、Compile SDK、Target SDK。
- Gradle DSL：Kotlin DSL / Groovy DSL。
- Gradle Wrapper、AGP、Kotlin 插件和 JDK 版本。
- Version Catalog、集中仓库管理、Convention Plugin/Build Logic 初始结构。
- Compose Material 3 依赖、主题、预览与基础 Activity 模板（模板版本应有维护机制）。
- 模块命名、项目结构、Git 初始化、README 和基础测试。
- 创建后自动导入并执行首次 Sync；展示生成文件清单、配置说明和首次构建结果。

### 27.2 New Module Wizard

- Android Application、Android Library、Dynamic Feature（满足插件要求时）。
- Java Library、Kotlin/JVM Library。
- Kotlin Multiplatform Module。
- Native/C++ Library 或 Android Native Library（NDK/CMake 可用时）。
- Gradle Plugin / Convention Plugin / build-logic Module。
- Benchmark、Macrobenchmark、Baseline Profile、Test Fixtures 等专用模块（依赖和 AGP 版本满足时）。
- 模块名称、路径、Namespace、包名、语言、SDK、插件和模板。
- Source Set、测试目录、资源目录、Manifest、CMake 初始文件。
- 自动修改 `settings.gradle(.kts)` include、版本目录/插件声明和必要依赖。
- 模块创建后进行 Gradle Sync、模型刷新和任务发现。

### 27.3 模板与生成器

- 官方/内置模板版本化，模板元数据包括最低 Gradle/AGP/JDK/SDK。
- 用户模板和组织模板。
- 模板变量、条件文件、目录结构和生成后动作。
- 预览所有生成文件及 Gradle 配置差异。
- 支持从现有项目结构创建模板。
- 模板升级和兼容迁移，不覆盖用户自定义内容。
- 模板测试：生成项目必须通过 Wrapper Sync、Build、基础 Test。

### 27.4 Existing Project Import / Migration

- 导入现有 Gradle、Android、Kotlin/JVM、KMP、Native 项目。
- 识别旧 Android Gradle Plugin、旧 Gradle Wrapper、旧 DSL 和废弃配置。
- 迁移建议：Groovy → Kotlin DSL、旧插件声明 → Plugins DSL、硬编码依赖 → Version Catalog、buildSrc → Included Build Convention Plugin（仅在适用时）。
- 迁移前生成报告和完整 Diff；支持逐项应用。
- 识别缺失模块、失效 include、目录不一致和重复插件版本。
- 对动态脚本、第三方插件或无法确定的配置不自动迁移，提供手动修复入口。

## 28. Build Variants、Source Sets 与 Manifest/Resource 合并分析

### 28.1 Variant Explorer

- 展示全部 Variant、Build Type、Flavor Dimension、Flavor 组合和启用状态。
- 搜索/筛选 Variant，设定当前 IDE 工作 Variant。
- Variant 与 APK/AAB 输出、测试任务、依赖配置和 Run Configuration 对应。
- 展示 Variant 组合规模与无用/禁用组合。
- Variant 模型刷新时保留用户选择；已删除 Variant 显示明确失效状态。

### 28.2 Source Set Inspector

- 列出每个 Source Set 的 Java/Kotlin、Manifest、Resources、Assets、JNI、AIDL、Renderscript（旧项目兼容时）目录。
- 展示 Source Set 对应 Variant 范围。
- 展示目录优先级、资源覆盖和 Manifest 合并来源。
- 检查目录缺失、目录重叠、同名类冲突、重复资源和不合法 Source Set 名称。
- 从文件定位所属 Source Set、参与构建的 Variant 和生成来源。
- 对 generated source 标注生成任务和重新生成入口，不建议直接编辑生成文件。

### 28.3 Manifest Merger / Resource Merger Inspector

- 读取 AGP 提供的合并报告和公开输出。
- Manifest 节点显示来源文件、优先级、合并动作、tools:node/tools:replace 等规则。
- 资源冲突显示来源 Source Set、Variant 和覆盖优先级。
- 支持从最终合并结果跳转原始声明。
- 合并报告缺失时显示不可用原因，不自行推测最终合并语义。

## 29. 测试工程配置与完整 Test Workflow

参考 Android Studio Test in Android Studio、Run/Debug Configurations 和 IntelliJ IDEA 测试运行工作流。

### 29.1 测试模型与发现

- 测试类型：Local Unit Test、Android Instrumented Test、Parameterized Test、Benchmark/Macrobenchmark、Test Fixtures、Gradle Plugin TestKit。
- 测试源集：test、androidTest、testFixtures、variant-specific test source sets。
- 测试框架与 Runner：JUnit、JUnit 5（项目插件支持时）、AndroidJUnitRunner、其他测试引擎。
- Test Task、测试类、测试方法、参数化实例和测试套件发现。
- 测试发现来源标记：Gradle TestLauncher、测试框架、测试报告、CLI。
- 测试发现缓存按源码/依赖/Variant/插件版本失效。
- 测试节点与源码文件、模块、Variant、测试设备和运行配置关联。

### 29.2 Run Test Actions

- 在测试类/方法/目录/模块/Source Set 上运行。
- 编辑器 Gutter Run/Debug、上下文菜单和 Test Explorer 运行。
- Run All、Run Failed、Rerun、Run with Coverage。
- 按类、方法、包、Tag/Category、引擎和过滤器执行。
- Gradle TestLauncher 优先用于支持的测试模型；不支持的测试类型回退到对应 Gradle Test Task/CLI。
- 运行前检查 Gradle Sync、测试依赖、设备连接、SDK、Runner 和 Variant。
- 支持测试执行取消、超时、并行策略和重复运行策略。
- 同一测试运行配置支持单实例/多实例策略。

### 29.3 Android Instrumented Test / Device Matrix

- 设备选择：连接的物理设备、模拟器和可用远程测试设备服务。
- 显示 API Level、ABI、设备型号、系统版本和在线状态。
- 测试配置：模块、Test Variant、Runner、Instrumentation Arguments、Deployment Options、安装选项。
- Firebase Test Lab 等远程设备矩阵服务作为可选集成，必须用户授权和单独配置。
- 多设备/多 API/语言/方向矩阵配置和组合数量预览。
- 安装、启动、测试执行、设备日志和结果归档的完整状态链。
- 设备不可用、安装失败、测试进程崩溃和测试断言失败分开报告。

### 29.4 Test Results 与报告

- 测试树：Suite/Class/Method/Parameterized Case。
- Passed、Failed、Skipped、Ignored、Aborted、Not Run。
- 失败详情、Assertion Diff、异常堆栈、标准输出/错误、耗时和设备信息。
- 从失败节点跳转源码和报告。
- 历史结果、失败重跑、Flaky 候选标记和趋势统计。
- XML/HTML/JSON 测试报告解析（以实际报告格式为准）。
- Coverage：覆盖率配置、执行、结果导入、行/方法/类覆盖率和编辑器 Overlay。
- Test Run Configuration 可保存、复制、导入/导出、共享或设为项目默认。
- 测试结果与 Build History、Problems、CI 状态联动。

### 29.5 测试配置编辑器

- Test Runner、Test Framework、Test Task、测试过滤、环境变量、VM Options、System Properties。
- Instrumentation Runner、Runner Arguments、设备目标、安装参数。
- Coverage Runner/引擎、排除目录、报告路径。
- Before Run Tasks、构建 Variant、测试依赖。
- 配置模板、项目级/用户级、共享配置。
- 配置变更显示 Gradle Task/CLI 参数映射和不可映射项。

## 30. Run / Debug / Deploy 配置与 Android 应用运行流程

- Android App Configuration：模块、部署 APK/AAB 选择、启动 Activity/Deep Link、启动参数、目标设备、安装/清理选项。
- Android Instrumented Tests Configuration：模块、Test Type、测试类/方法、Runner、设备/远程矩阵。
- Gradle Task Configuration：Gradle Project、Tasks、Arguments、VM Options、Environment、Working Directory。
- Compound Configuration：按顺序或并行执行多个配置，定义失败时停止策略。
- Before Launch：Build、Gradle Task、Make/Build Module、外部工具或其他配置。
- Run/Debug/Deploy 历史和最近配置。
- 配置保存位置：用户本地、项目共享文件；敏感变量不进入共享文件。
- Run/Debug 与 Build Variant、设备管理、Logcat、Debugger、Profiler 联动。
- 构建成功后安装、启动、重启、停止、卸载和收集日志。
- Apply Changes/增量部署作为后续高级能力：必须明确设备/API/构建类型/字节码变更限制，失败时回退完整部署；不把实验能力标为稳定。
- Run/Debug Configuration 编辑器应按类型显示不同字段，不把 Gradle Task 配置与 Android App 配置混为一个表单。

## 31. Gradle DSL 编辑、检查、迁移与配置重构

- Kotlin DSL / Groovy DSL 双语言语法高亮、格式化、补全、参数提示、文档、导航和错误标记。
- 插件 ID、插件版本、Extension、Configuration、Task、Dependency Handler、Version Catalog Alias 补全。
- Gradle API、AGP DSL、Kotlin Gradle Plugin 和第三方插件 DSL 文档跳转。
- DSL 结构视图：plugins、repositories、dependencies、android、kotlin、tasks、publishing。
- 静态检查：重复插件、未知属性、废弃 DSL、错误类型、无效依赖声明、版本冲突、未使用变量。
- Gradle 实际配置错误与静态检查问题区分。
- Safe Refactoring：重命名 Version Catalog Alias、移动依赖声明、提取变量、统一插件版本、迁移 DSL。
- Groovy → Kotlin DSL 迁移：逐文件转换、脚本编译/同步验证、转换报告和回滚。
- 插件版本升级向导：检查 Gradle/AGP/Kotlin/JDK 兼容矩阵，生成多文件修改预览。
- 不能静态转换的动态 Groovy DSL、复杂闭包、反射或任意脚本逻辑必须保留原样并报告人工处理项。

## 32. 依赖分析图与模块依赖治理 UI

在已有依赖模型上增加 IDEA Dependency Diagram/Analyzer 风格交互：

- Module Dependency Graph：模块间 Project Dependency、方向、循环和边界。
- Library Dependency Graph：直接/传递依赖、版本、Configuration 和 Variant。
- Dependency Analyzer：未解析依赖、冲突、传递依赖、重复依赖、未使用候选和声明/解析差异。
- Dependency Path：从某个模块/组件追溯完整引入路径。
- Version Selection：解释最终版本、约束、平台、冲突解决和替换规则。
- Diagram 操作：缩放、平移、布局切换、节点搜索、过滤、聚焦邻居、导出图像/文本。
- 结构导航：显示当前节点邻居和选中节点详情。
- 图数据量大时聚合节点、按需加载和限制边数量。
- 所有图边标明数据来源和解析配置；不同 Variant/Configuration 不得混成一张无上下文图。
- 从图节点打开依赖声明、Version Catalog、模块 Build Script 或 Artifact。

## 33. 实施拆分与新增验收阶段

在原 Phase 0–12 基础上，细化 Android/Gradle IDE 产品能力的交付顺序：

| 子阶段 | 目标 | 验收产物 |
|---|---|---|
| A — Config Discovery | 配置文件注册、DSL 识别、来源追踪 | 配置文件清单与语义模型 |
| B — Project Explorer | Android/Project/Packages/Modules 多视图 | 真实路径与模型双向定位 |
| C — Config Inspector | 静态声明与 Gradle 实际模型对照 | 属性来源、覆盖链、动态值标注 |
| D — Safe Config Editor | AST 级修改、Diff、事务、回滚 | 不破坏注释/格式的安全写回 |
| E — Project Structure | Project/SDK/Variables/Modules/Dependencies | 结构化设置可读写并完成 Sync |
| F — Android Build Model | Build Types/Flavors/Variants/Source Sets | Variant 与源码/任务/依赖准确关联 |
| G — Project & Module Wizard | 新项目、新模块、模板和导入迁移 | 生成项目能 Sync/Build/Test |
| H — Test Explorer | 测试发现、运行配置、设备矩阵、结果 | JVM 与 Android 测试闭环 |
| I — Run/Deploy | Android App/Gradle/Compound 配置 | Build→Install→Launch→Logcat |
| J — DSL Intelligence | Kotlin/Groovy DSL 语言能力与迁移 | 双 DSL 编辑与安全迁移 |
| K — Dependency Analyzer UI | 依赖图、路径、冲突和模块治理 | 按 Variant/Configuration 的准确图 |
| L — Product Polish | 历史、模板、快捷操作、可访问性和性能 | 接近成熟 IDE 的工程工作台 |

新增验收条件：
- Android View 与 Project View 的路径映射一致，不隐藏真实项目文件的可访问性。
- Project Structure 每个可编辑字段都能定位真实声明，或明确标注来自 Gradle/插件计算结果。
- 配置修改后真实 Wrapper Sync 成功；失败时提供完整错误，不把 UI 本地状态当作已保存。
- 新项目/模块模板必须在兼容矩阵中完成 Sync、Build、Test。
- Build Variant 与 Source Set、Task、Dependency、Run Configuration 映射通过真实 AGP Fixture 验证。
- Test Explorer 的测试状态与 Gradle/测试报告一致，失败、跳过和未运行不能混淆。
- 依赖图区分 Configuration/Variant，不把不同解析图合并造成错误结论。
- 所有安全敏感字段脱敏；配置编辑具备文件版本冲突检测和回滚测试。

## 34. 本轮研究使用的官方公开资料

### Android Studio / Android Developers

- [Projects overview](https://developer.android.com/studio/projects) — Project、Module、Android View、Project View、Project Structure、SDK Location、Variables、Modules、Dependencies、Build Variants。
- [Create a project](https://developer.android.com/studio/projects/create-project) — 新建项目、设备类型模板、项目语言和基础项目创建流程。
- [Configure your build](https://developer.android.com/build) — 顶层/模块级 Gradle Build Script、SDK、插件和依赖配置。
- [Android build structure](https://developer.android.com/build/android-build-structure) — Android 构建文件与目录结构。
- [Configure build variants](https://developer.android.com/build/build-variants) — Build Types、Product Flavors、Flavor Dimensions、Variant 和 Source Set。
- [Test in Android Studio](https://developer.android.com/studio/test/test-in-android-studio) — 测试运行、配置、仪器测试和覆盖率。
- [Build and run your app](https://developer.android.com/studio/run) — Run/Debug 配置、设备部署、Apply Changes 和运行流程。
- [Android Build Analyzer](https://developer.android.com/studio/build/build-analyzer) — 构建性能与任务分析。
- [Extend the Android Gradle Plugin](https://developer.android.com/build/extend-agp) — AGP 公开扩展边界。

### IntelliJ IDEA

- [Projects](https://www.jetbrains.com/help/idea/creating-and-managing-projects.html) — Project/Module 和项目级工作区概念。
- [Gradle tool window](https://www.jetbrains.com/help/idea/jetgradle-tool-window.html) — Gradle 项目管理、刷新依赖、任务操作和依赖图入口。
- [Gradle dependencies diagram](https://www.jetbrains.com/help/idea/work-with-gradle-dependency-diagram.html) — 依赖图、结构导航和 Dependency Analyzer。
- [Gradle Run/Debug Configuration](https://www.jetbrains.com/help/idea/create-run-debug-configuration-gradle-tasks.html) — Gradle Task 运行配置、项目、参数和共享配置。
- [Gradle run/debug](https://www.jetbrains.com/help/idea/run-debug-gradle.html) — Gradle 任务调试、执行图调试和测试运行选项。
- [Migrate Gradle build scripts to Kotlin DSL](https://www.jetbrains.com/help/idea/migrate-gradle-build-scripts-to-kotlin-dsl.html) — Kotlin DSL 迁移、同步、补全、检查和重构。

> 以上是本轮研究所依据的公开功能介绍与使用说明。不同 Android Studio / IntelliJ IDEA 版本的界面名称、功能可用性和预览状态可能不同。ZeroStudio 只实现可由 Gradle/AGP 公开 API、公开模型、公开报告或可靠静态解析支持的能力；不复制私有 IDE 实现，也不将产品 UI 描述误当成 Gradle 官方 API 保证。
