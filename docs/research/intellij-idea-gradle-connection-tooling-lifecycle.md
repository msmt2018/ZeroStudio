# IntelliJ IDEA Gradle Integration：通用连接、Daemon、Tooling API 与同步生命周期

> **研究日期：** 2026-12-18  
> **研究对象：** `msmt2018/intellij-community`，固定源码基线 `beee6679d2961d92e2946d8fe3be5d035104bb30`。  
> **定位：** 通用 Gradle Integration 核心链路专项审计。本篇不以 AGP、KMP 或 Spring Boot 为中心，而是分析 IDEA 如何连接任意 Gradle Build、管理 Gradle Daemon、通过 Tooling API 获取模型和执行任务，以及如何给插件专属模型提供扩展通道。  
> **主文档：** [IntelliJ IDEA Gradle Integration Architecture](intellij-idea-gradle-integration-architecture.md)  
> **前序源码深挖：** [Source Deep Dive](intellij-idea-gradle-integration-source-deep-dive.md)

---

## 1. 本轮结论

本轮源码审计确认，IDEA 的 Gradle 集成并不是“调用 Tooling API 的一个 Manager”，而是由 External System 生命周期、Gradle 专用设置快照、连接工厂、连接复用服务、执行上下文、Tooling API 操作器、Gradle 侧 Tooling Extension 和 IDE 侧模型转换共同构成。

最重要的结论如下：

1. **Gradle Daemon 的启动和分配由 Tooling API / Gradle Runtime 管理。** IDEA 创建并配置 `GradleConnector`，然后调用 `connect()` 获取 `ProjectConnection`；没有发现 IDEA 在这条核心路径中自行拼接并直接启动 `gradle daemon` 命令的实现。Gradle 官方文档明确说明 Tooling API 始终使用 Gradle Daemon。
2. **IDEA 有独立的连接缓存/生命周期管理。** `GradleConnectorServiceImpl` 按项目路径缓存连接，比较连接参数决定复用；旧连接异步关闭，IDE Project dispose 时取消活动操作、清理旧 Daemon、优雅停止 Daemon 并断开连接。
3. **连接参数来自单次执行配置快照。** `GradleManager.getExecutionSettingsProvider()` 把链接项目设置、全局设置、Gradle 安装解析、JDK、Offline、VM Options、Sources 下载、Parallel Model Fetch、Composite Build 等归一化为 `GradleExecutionSettings`。
4. **模型同步的主路径不是简单的 `connection.model(SomeModel.class).get()`.** IDEA 先通过 `GradleExecutionHelper.getModel()` 取得 `BuildEnvironment`，然后通过 `ProjectConnection.action()` 创建 phased `BuildActionExecuter`，在 `projectsLoaded` 和 `buildFinished` 阶段运行 `GradleModelFetchAction`。
5. **Gradle 侧的 IDEA 专用模型扩展不是 Tooling API 内置 DTO。** Resolver Extensions 提供 `ProjectImportModelProvider`、额外模型类型和 Gradle 侧类路径；Init Script 将 IDEA Tooling Extension 注入 Gradle Build 环境。模型由 Gradle 进程内的 Builder/Provider 产生，再经 Tooling API 序列化传回 IDE。
6. **通用模型与插件模型并存。** `GradleModelFetchAction` 首先建立通用 Build 层级（`GradleBuild`、嵌套 Build 等），然后由模型 Provider 请求项目级/Build 级模型。Android、Kotlin 等适配器只是额外模型 Provider 与 IDE Resolver 的参与者，不是 Tooling API 自身的组成部分。
7. **任务执行和项目同步共享连接/执行基础设施，但操作类型不同。** 普通构建通过 `ProjectConnection.newBuild()`；符合严格条件的 JVM 测试重跑可以使用 `newTestLauncher()`；项目同步通过 phased Build Action。
8. **设置不是直接从 UI 传给 Tooling API。** Settings UI/持久化对象先由 `GradleManager` 组装为 `GradleExecutionSettings`，之后由 Connector Factory 和 `GradleExecutionHelper.prepareForExecution()` 分别映射到连接参数、JVM 参数、命令行参数、环境变量、Java Home、Progress Listener 和 Cancellation Token。

## 2. 研究证据和源码基线

### 2.1 固定 IntelliJ Community 源码

- Repository: [msmt2018/intellij-community](https://github.com/msmt2018/intellij-community)
- Commit: [beee6679d2961d92e2946d8fe3be5d035104bb30](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)

源码链接均固定到该 commit，避免 master 漂移造成文件内容不一致。

### 2.2 本轮主要源码文件

| 路径 | 本轮审计重点 |
|---|---|
| `plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java` | ExternalSystemManager 注册、Execution Settings 组装 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorFactory.kt` | Connector 创建、Distribution、Gradle User Home、Daemon TTL |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorParams.kt` | 连接参数快照 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorService.kt` | 连接服务契约 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorServiceImpl.kt` | ProjectConnection 缓存、复用、取消、关闭 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleExecutionSettings.java` | 单次执行配置结构 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionContextImpl.kt` | 执行上下文、BuildEnvironment、Reporter |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt` | 统一 Tooling API 调用配置 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java` | Sync 入口、模型 Provider 装配、模型抓取与转换 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/modelAction/GradleModelFetchActionRunner.kt` | phased Build Action 执行 |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelFetchAction.java` | Gradle 进程内模型抓取 Action |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelControllerImpl.kt` | BuildController 模型请求、顺序/并行获取、失败处理 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java` | 任务执行、BuildLauncher/TestLauncher 选择 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleInitScriptUtil.kt` | IDEA Tooling Extension 类路径、Init Script 组装 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolverExtension.java` | 插件专属模型与解析扩展契约 |

### 2.3 官方 Tooling API 契约

- [Tooling API User Manual](https://docs.gradle.org/current/userguide/tooling_api.html)
- [GradleConnector Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/GradleConnector.html)
- [ProjectConnection Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/ProjectConnection.html)
- [ModelBuilder Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/ModelBuilder.html)
- [BuildLauncher Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/BuildLauncher.html)
- [ToolingModelBuilder](https://docs.gradle.org/current/javadoc/org/gradle/tooling/provider/model/ToolingModelBuilder.html)
- [ToolingModelBuilderRegistry](https://docs.gradle.org/current/javadoc/org/gradle/tooling/provider/model/ToolingModelBuilderRegistry.html)

---

## 3. 从 External System 到 GradleManager：设置如何进入执行流程

### 3.1 GradleManager 是系统适配入口，不是 Daemon 启动器

`GradleManager` 实现 IntelliJ Platform 的：

`ExternalSystemManager<GradleProjectSettings, GradleSettingsListener, GradleSettings, GradleLocalSettings, GradleExecutionSettings>`

其中 `getExecutionSettingsProvider()` 按当前 Project 和 Gradle Project Path 创建一次执行所需的 `GradleExecutionSettings`。

源码可确认该 Provider 处理的内容包括：

- 当前 Gradle Project 的链接设置与 Root Project Path。
- Gradle Home / Gradle Installation。
- Distribution Type。
- Gradle Service Directory（即 Gradle User Home 的 IDE 设置路径）。
- Gradle Daemon VM Options。
- Offline Mode。
- Gradle JVM / Java Home。
- 是否下载 Sources。
- Parallel Model Fetch。
- IDE Project Path。
- Resolve Module Per Source Set。
- Qualified Module Names。
- Delegated Build。
- Composite Build Participants / Execution Workspace。

这说明 IDEA 把用户配置和项目配置转换为执行快照，而不是让 Connector 或 Task Manager 直接读取 Settings UI 控件。

### 3.2 `GradleExecutionSettings` 的职责

源码中的关键字段和能力：

| 字段/能力 | 语义 |
|---|---|
| `gradleHome` | Local Gradle Installation 路径 |
| `serviceDirectory` | Gradle User Home / Service Directory |
| `distributionType` | Wrapper、Local、Bundled 等发行版策略 |
| `wrapperPropertyFile` | 指定 Wrapper Properties 文件 |
| `javaHome` | Gradle 执行 JVM |
| `offlineWork` | Offline 执行开关 |
| `arguments` / `tasks` | Gradle 命令行参数和任务 |
| `jvmArguments` | Gradle Daemon JVM 参数 |
| `env` / `passParentEnvs` | 环境变量及父环境继承策略 |
| `executionWorkspace` | Composite Build Participants 等执行上下文 |
| `resolveModulePerSourceSet` | Source Set 模块化导入策略 |
| `useQualifiedModuleNames` | 模块命名策略 |
| `delegatedBuild` | 是否委托给 Gradle 构建 |
| `downloadSources` | 是否下载依赖源码 |
| `parallelModelFetch` | 模型获取并行策略 |
| `isTestTaskRerun` / `builtInTestEventsUsed` | 测试执行语义 |

该对象还负责将版本适配 Init Script 过滤后注入命令行。它更接近单次操作的 Execution DTO，而不是持久化配置实体。

### 3.3 推荐的数据流

```text
Gradle Settings UI / Project Settings / Global Settings
                         |
                         v
            GradleManager.getExecutionSettingsProvider()
                         |
                         v
                GradleExecutionSettings
                         |
             +-----------+------------+
             |                        |
             v                        v
      ConnectorParams          GradleExecutionContext
             |                        |
             v                        v
      GradleConnectorFactory   GradleExecutionHelper
             |                        |
             +------------+-----------+
                          |
                          v
                  ProjectConnection
```

---

## 4. GradleConnector：IDEA 如何选择 Gradle Distribution 和建立连接

### 4.1 Connector 创建

核心文件：

- `GradleConnectorFactory.kt`
- `GradleConnectorParams.kt`

`ConnectorParams` 是不可变 data class，从 `GradleExecutionSettings` 提取：

- projectPath
- serviceDirectory
- distributionType
- gradleHome
- javaHome
- wrapperPropertyFile
- verboseProcessing
- ttlMs
- environmentConfigurationProvider
- taskState

Connector Factory 的实际流程：

1. 如果配置了 Target Environment，创建 `TargetGradleConnector`；否则调用 `GradleConnector.newConnector()`。
2. 将 projectPath 作为 Gradle Project Directory。
3. 根据 Distribution Type 决定 Gradle 发行版。
4. 如配置 Service Directory，设置 Gradle User Home。
5. 测试环境可能设置较短 Daemon Idle TTL。
6. 最终调用 `forProjectDirectory(projectDir)` 返回 Connector。
7. `GradleConnectorServiceImpl` 调用 `connect()` 获取 `ProjectConnection`。

### 4.2 Distribution 选择规则（按源码实现）

`GradleConnectorFactory.setupDistribution()` 的当前逻辑：

| 条件 | Connector 行为 |
|---|---|
| Distribution Type 为 LOCAL，且 gradleHome 非空 | `useInstallation(gradleHome)` |
| Distribution Type 为 WRAPPED，且 wrapperPropertyFile 非空 | 使用指定 Wrapper Properties |
| 默认 Root Project 存在 Gradle Wrapper 文件 | 不显式设置发行版，让 Tooling API 使用 Root Build Wrapper |
| 以上均不满足 | 使用 IDEA 推荐的 Gradle Version |

注意：

- 这是当前源码基线中的具体实现，不应当把它推广成所有 Gradle 版本的固定契约。
- `DEFAULT_WRAPPED` 与显式 `WRAPPED` 不是完全相同的内部状态。
- Target Environment 下会把 Host 路径映射到 Target 路径，不能简单把本地 `File` 直接传给远端 Connector。
- Connector 还会设置 Gradle User Home；Gradle Distribution 与 Gradle User Home 是两个不同概念。

### 4.3 Tooling API 与 Gradle Daemon 的关系

IDEA 源码中没有在 Connector Factory 内自行实现 Gradle Daemon 进程启动协议。它创建 Tooling API Connector 并调用 `connect()`。

Gradle 官方 Tooling API 文档明确说明：

- Tooling API 始终使用 Gradle Daemon。
- 后续模型请求和任务执行可在长期运行的 Daemon 进程中执行。
- Tooling API 默认识别 Gradle Wrapper，并使用目标 Build 配置的 Gradle 版本。
- JVM、Daemon 参数及兼容性会影响 Daemon 的选择/复用；必要时 Gradle 可以启动新的 Daemon。

因此，准确表述应是：**IDEA 管理连接参数和连接生命周期；Gradle Tooling API/Gradle Runtime 管理 Daemon 的启动、选择和通信。** 不应说 IDEA 自己直接启动 Daemon。

### 4.4 ProjectConnection 缓存与复用

`GradleConnectorServiceImpl`：

- 使用 `ConcurrentHashMap<String, GradleProjectConnection>`，以 projectPath 作为连接缓存键。
- 调用 `getConnection()` 时，先检查现有连接是否可复用。
- 只有 Gradle Home 已安装/明确（`gradleHome != null`）才允许缓存复用。
- Target Connector 当前不缓存。
- 其余情况下比较 ConnectorParams；参数完全相等才复用。
- 旧连接不直接在当前线程阻塞关闭，而是将底层连接的 `close()` 投递到 pooled thread。
- 新连接由 `GradleConnectorFactory.createConnector(...).connect()` 建立。
- 新连接包装为 `NonClosableConnection`，防止普通调用方擅自关闭共享连接。

重要区别：连接缓存以 projectPath 为 key，复用判定还要求 ConnectorParams 相等。它不是“全 IDE 一个连接”，也不是简单的“每次任务都 connect 一次”。

### 4.5 连接与 Daemon 的清理

Project Dispose 时，当前实现依次执行：

1. 取消正在运行的操作。
2. 在适用条件下停止旧版本 Gradle Daemon。
3. 对已知 Gradle User Home 中的 Daemon 执行 graceful stop。
4. 断开缓存的 Gradle ProjectConnection。

已知 Gradle User Home 集合包含默认 Gradle User Home，以及项目 Gradle Settings 中配置的 Service Directory。清理过程受测试模式和系统属性控制。

这意味着 ZeroStudio 需要区分：

- 取消某个 Build Operation；
- 关闭一个 ProjectConnection；
- 停止一个 Gradle Daemon；
- 清理某个 Gradle User Home 下的 Daemon。

这些操作作用范围不同，不能把它们合并成一个 `stopGradle()`。

---

## 5. GradleExecutionHelper：统一 Tooling API 操作配置

### 5.1 统一执行入口

`GradleExecutionHelper.execute(context, action)` 的流程：

1. 规范项目目录；如果输入是 build.gradle/build.gradle.kts 文件路径，则设置 `-b` 并将项目路径调整为父目录。
2. 尝试从项目布局推断 Gradle Version。
3. 获取项目级 `GradleConnectorService`。
4. 在 `withGradleConnection(context)` 回调中拿到 ProjectConnection。
5. 通过 `SystemPropertiesAdjuster` 调整系统属性。
6. 先调用 `getModel(connection, context, BuildEnvironment.class)` 获取 BuildEnvironment。
7. 把 BuildEnvironment 写回 Execution Context。
8. 执行 Gradle/JDK 兼容性检查和扩展检查器。
9. 调用具体 action：同步模型、执行任务、查询模型等。
10. 统一处理异常、BuildIssue 和 Reporter 生命周期。

因此 BuildEnvironment 是连接后的预检模型，不等同于完整 Gradle Project Model。

### 5.2 `getModel()` 的行为

当前实现调用：

```kotlin
val modelBuilder = connection.model(modelClass)
modelBuilder.withCancellationToken(context.cancellationToken)
clearSystemProperties(modelBuilder)
setupJavaHome(modelBuilder, context.settings, ...)
modelBuilder.addProgressListener(...)
modelBuilder.setStandardOutput(...)
modelBuilder.setStandardError(...)
return modelBuilder.get()
```

它会：

- 通过 Tooling API 的 `ProjectConnection.model(Class)` 创建 ModelBuilder。
- 绑定 Cancellation Token。
- 显式清空隐式传递的 System Properties。
- 设置 Java Home。
- 同时监听旧式 ProgressListener 与新版事件 ProgressListener。
- 把 stdout/stderr 转发到 External System Listener。
- 同步等待 `get()` 返回模型。

### 5.3 `prepareForExecution()` 的标准配置

所有 Tooling API LongRunningOperation 都经过统一配置：

- 应用 IDEA 标识参数。
- 设置日志等级和日志行为。
- 执行 `GradleExecutionHelperExtension.configureSettings()`。
- 清空 System Properties。
- 设置 Daemon JVM Arguments。
- 设置任务与命令行 Arguments。
- 设置 Environment Variables。
- 设置 Java Home。
- 注册 Progress Listeners。
- 配置 stdout/stderr。
- 绑定 Cancellation Token。
- 执行 `GradleExecutionHelperExtension.configureOperation()`。

这使同步、普通 Build、TestLauncher 等操作共享环境、日志、取消、事件和兼容性策略。

### 5.4 参数的几个重要细节

- Offline：在 `applyIdeaParameters()` 中转换成 Gradle Offline 命令行参数。
- IDEA 身份：注入 `-Didea.active=true`、IDE 版本和 Vendor 参数。
- JVM 参数：通过 Tooling API 的 `addJvmArguments()` 设置，不等于 Gradle task arguments。
- Java Home：通过 `LongRunningOperation.setJavaHome()` 设置；如果是特殊的 AUTO_JAVA_HOME 流程，则根据 BuildEnvironment 与 Gradle/JDK 兼容矩阵选择。
- Environment：本地运行时根据是否继承 Parent Environment 构建有效环境；远端 Target Environment 使用目标端环境配置。
- 命令行：先解析成 GradleCommandLine，再区分 Tasks 和 Options；不会无差别地把所有 token 当成 task 名。
- 输出：Progress、stdout、stderr 走统一 Listener/Reporter 通道。

---

## 6. IDEA 的 Gradle Sync：不是只调用 ModelBuilder

### 6.1 同步的外层入口

`GradleProjectResolver.resolveProjectInfo()`：

- 生成 `DefaultProjectResolverContext`。
- 建立 Cancellation Token。
- Preview Mode 走独立的轻量预览流程，不启动完整 Gradle 模型抓取。
- 正常模式先运行 Sync Configurator 的开始回调。
- 进入 `GradleExecutionHelper.execute()` 连接 Gradle。
- 在连接回调中执行 `doResolveProjectInfo()`。
- Gradle 8.0 以下还有额外的 buildSrc 发现兼容路径。
- 若部分模型失败，可能保留部分 DataNode 并以 Partial Resolution 形式返回。

### 6.2 模型 Provider 装配

`doResolveProjectInfo()` 会构建：

`GradleModelFetchAction(gradleVersion)`

然后遍历 `GradleProjectResolverExtension`：

- 注入 ProjectResolverContext。
- 执行 `preImportCheck()`。
- 收集额外 Target Types。
- 调用 `getModelProviders()` 获取 `ProjectImportModelProvider`。
- 收集 `getToolingExtensionsClasses()`，用于 Gradle 侧 Tooling Extension Classpath。
- 汇总额外 JVM 参数和 Gradle 命令行参数。

默认的 `getModelProviders()` 会把 `getExtraProjectModelClasses()` 和 `getExtraBuildModelClasses()` 转换为相应的 Class Model Providers；扩展也可以直接返回自定义 Provider。

### 6.3 Init Script 是 IDE 向 Gradle Build 注入集成逻辑的关键通道

`GradleInitScriptUtil.createMainInitScript()` 当前会组合：

- 提供 IDEA Tooling Extension 类路径的 Init Script。
- Gradle Daemon ClassLoader Model Init（适用于对应 Gradle 版本）。
- `JetGradlePlugin.gradle`。
- `Init.gradle`。
- 扩展提供的额外类。

另外还有独立用途的 Init Script：

- Target Path Mapper。
- Wrapper 安装/生成。
- Test 事件。
- Idea Plugin Configurator。
- Artifact Download。
- Dependency Analyzer。
- Task 初始化。
- JVM Debug。
- Hotswap 检测。

因此 Init Script 并不只是“加一个 `-I` 参数”。它是 IDEA 在不修改用户 Build Script 的前提下，向 Gradle Build 注入 IDE 集成逻辑的扩展机制之一。

### 6.4 IDEA Tooling Extension 与 AGP DTO 的关系

这里必须严格区分：

- Tooling API 定义通用的 `ProjectConnection`、`ModelBuilder`、`BuildAction`、`BuildController`、`ToolingModelBuilderRegistry` 等协议与调用接口。
- Gradle 插件可通过 `ToolingModelBuilderRegistry` 注册自定义 Tooling Model Builder。
- IDEA 自己的 Gradle Tooling Extension 在 Gradle 进程中运行，按需请求和生产 IDEA 模型。
- AGP 自己的模型由 Android Gradle Plugin 的模型 API/Builder 体系提供。
- IDEA Android 集成通过额外 Model Provider 请求 AGP 模型，再把结果转换为 IDE 数据。

因此 `AndroidProject`、`AndroidVariant` 等不是 Gradle Tooling API 内置模型。Kotlin、Spring 或其他插件模型也遵循“插件提供/注册模型，IDE 通过扩展请求并适配”的总体机制，但具体 Provider 和模型协议各自不同。

### 6.5 Phased Build Action：IDEA 当前主同步通道

`GradleModelFetchActionRunner.runPhasedBuildAction()` 实际调用：

```kotlin
connection.action()
  .projectsLoaded(modelFetchAction, resultHandler.asProjectLoadedResultHandler())
  .buildFinished(modelFetchAction, resultHandler.asBuildFinishedResultHandler())
  .build()
  .prepareOperationForSync()
  .withStreamedValueListener(...)
  .forTasks(emptyList())
  .run(resultHandler.asResultHandler())
```

要点：

- 使用 Tooling API 的 `ProjectConnection.action()` phased action builder。
- 在 `projectsLoaded` 阶段运行 Action。
- 在 `buildFinished` 阶段运行 Action。
- 可能启用 streamed model values。
- `forTasks(emptyList())` 表示这条 Sync 操作不是通过运行用户 Task 来取模型；它利用模型构建过程配置 StartParameter/task names。
- 通过 Intermediate Result Handler 和 StreamedValueListener 将模型分阶段回传 IDE。

这和普通 `connection.model(X.class).get()` 的单次 ModelBuilder 调用不同。

### 6.6 Gradle 进程内的 GradleModelFetchAction

`GradleModelFetchAction` 实现 Tooling API 的 `BuildAction<GradleModelHolderState>`。

源码中可以确认：

1. `execute(BuildController)` 是 Gradle Build 进程内入口。
2. 初始化 Tooling Extension 需要的额外 Target Types。
3. 创建模型转换 Executor。
4. 先取得主 `GradleBuild` 模型。
5. 发现嵌套 Gradle Builds。
6. 获取 Daemon ClassLoader。
7. 初始化 Tooling Model Serializer。
8. 创建 GradleDaemonModelHolder。
9. 按模型 Provider 阶段请求 Build/Project 模型。
10. 返回模型 Holder 的待传输状态。

### 6.7 GradleModelControllerImpl：模型请求执行策略

`GradleModelControllerImpl` 封装 Gradle Tooling API 的 `BuildController`：

- 必需模型使用 `getModel()`；可选模型使用 `findModel()`。
- 支持针对 Build 或 Project 请求模型。
- 支持带参数的模型请求。
- 支持直接/递归遍历 Project。
- 支持按顺序或并行抓取模型。
- 当前实现可按配置使用 `BuildController.run(buildActions)` 并行执行目标模型请求。
- 支持 Resilient Model Fetch API 的版本/开关判断与失败收集。
- 对缺失模型与可选模型采用不同失败处理策略。

这意味着并行模型抓取不是“所有模型天然并行”，而是由请求的执行模式、目标类型、Gradle 能力和 IDE 设置共同决定。

---

## 7. 任务执行：BuildLauncher 与 TestLauncher 的实际分工

### 7.1 统一执行入口

`GradleTaskManager.executeTasks()`：

1. 允许 IDE 进程内 Task Manager Extensions 提前接管执行。
2. 构建 `GradleTaskExecutionContextImpl`。
3. 为当前 ExternalSystemTaskId 创建 CancellationToken。
4. 创建 `GradleExecutionContextImpl`。
5. 对显式 WRAPPED 模式确保 Wrapper 安装。
6. 通过 `GradleExecutionHelper.execute()` 获取 ProjectConnection。
7. 准备 Debugger、Test Event、Task Extensions、Composite Build Participants 等配置。
8. 选择 BuildLauncher 或 TestLauncher。
9. 配置 Operation 并运行。

### 7.2 普通构建

常规构建路径：

```kotlin
val operation = connection.newBuild()
GradleExecutionHelper.prepareForExecution(operation, context)
operation.run()
```

`GradleExecutionHelper` 将命令行拆成 task 与 options：

- Tasks 传给 `BuildLauncher.forTasks(...)`。
- Options 传给 `BuildLauncher.withArguments(...)`。
- Test Rerun 场景可能额外加 Test Init Script。

### 7.3 TestLauncher 并非所有测试的默认执行器

当前源码只有满足一组条件时才使用 `connection.newTestLauncher()`，包括：

- Registry 开关开启。
- 不是 Remote Target Environment。
- 当前 Run Configuration 确实是 Test Task Rerun。
- Gradle 版本至少 8.3。
- Gradle 8.3 下还需排除 Included Build 的特定情况。
- 任务属于受支持的 JVM Test Tasks。
- 不包含不支持的非 JVM 测试任务。
- 不包含不兼容的非测试选项或未识别参数。

否则回退到 `BuildLauncher`。

所以不能把 TestLauncher 描述为 IDEA 所有测试运行的通用路径。它是受版本、任务类型、参数、运行目标和运行意图约束的优化执行 API。

---

## 8. 统一架构时需要保留的边界

### 8.1 连接、操作、模型是三个不同生命周期

| 对象 | 生命周期/职责 |
|---|---|
| GradleConnector | 配置连接目标与发行版 |
| ProjectConnection | 面向一个 Gradle Project 的长生命周期连接 |
| ModelBuilder | 一次模型请求的操作器 |
| BuildLauncher | 一次 Build/Task 执行操作器 |
| TestLauncher | 一次测试执行操作器 |
| BuildActionExecuter | 一次 Build Action 执行器，可使用分阶段回调 |
| Gradle Daemon | Gradle 侧长期运行进程，可被多个操作复用 |

ProjectConnection 可复用不等于同一个 ModelBuilder/BuildLauncher 可并发复用。Gradle 官方文档指出 ProjectConnection 是线程安全的，而 ModelBuilder 和 BuildLauncher 实例不是线程安全的。

### 8.2 通用 Tooling API 模型与插件专属模型

| 类别 | 模型来源 | 典型例子 |
|---|---|---|
| Gradle 通用模型 | Gradle Tooling API | BuildEnvironment、GradleBuild、GradleProject、BuildInvocations |
| IDEA 自有扩展模型 | IDEA Gradle Tooling Extension | IDEA ExternalProject、Task/SourceSet 等扩展模型 |
| Android 专属模型 | AGP Model API / AGP Tooling Model | AndroidProject、Variant、Artifact |
| Kotlin 专属模型 | Kotlin Gradle Plugin Tooling Model | Kotlin Gradle / KMP Target、Compilation、SourceSet |
| 其他插件模型 | 对应 Gradle 插件或自定义 ToolingModelBuilder | Spring/企业插件/用户自定义模型 |

模型的传输由 Tooling API 承担，但模型类型的定义、生产和语义由相应插件/集成层负责。

### 8.3 Init Script 与 Tooling Model Provider 的边界

- Init Script：向 Gradle Build 注入集成脚本、类路径、配置或任务行为。
- Tooling Model Provider：声明要抓取哪些模型、在哪个阶段抓取、如何把结果交给模型消费者。
- BuildAction：在 Gradle Build 进程内组织模型抓取。
- ToolingModelBuilderRegistry：Gradle 插件注册自定义模型 Builder 的公开机制。
- IDE Resolver：把取回来的模型映射为 IDE 项目数据/Workspace Entity。

它们不是同一个抽象，不能将所有模型扩展都称为 Init Script，也不能把 Init Script 直接等同于 ToolingModelBuilder。

---

## 9. ZeroStudio 的架构落地建议

本节是基于 IDEA 源码与 Gradle 官方 API 的设计推导，不代表 ZeroStudio 已经实现。

### 9.1 建议的核心服务

```text
gradle/
├── settings/
│   ├── GradleGlobalSettings
│   ├── GradleLinkedProjectSettings
│   ├── GradleExecutionSettings
│   └── GradleSettingsResolver
├── distribution/
│   ├── GradleDistributionResolver
│   ├── WrapperResolver
│   ├── LocalInstallationResolver
│   └── GradleVersionCompatibility
├── connection/
│   ├── GradleConnectorFactory
│   ├── GradleConnectorParams
│   ├── GradleConnectionService
│   ├── GradleConnectionCache
│   └── GradleDaemonLifecycleService
├── execution/
│   ├── GradleExecutionContext
│   ├── GradleExecutionHelper
│   ├── GradleBuildRunner
│   ├── GradleTestRunner
│   ├── GradleCancellationService
│   └── GradleProgressBridge
├── tooling/
│   ├── ToolingModelRequest
│   ├── ToolingBuildActionRunner
│   ├── ToolingModelProvider
│   ├── ToolingModelRegistry
│   ├── ToolingModelSerializer
│   └── ToolingExtensionInstaller
├── project/
│   ├── GradleProjectResolver
│   ├── GradleBuildTreeResolver
│   ├── GradleProjectModelConverter
│   └── GradleProjectImportCoordinator
└── adapters/
    ├── java/
    ├── kotlin/
    ├── kotlin-multiplatform/
    ├── android/
    ├── spring-boot/
    └── third-party/
```

### 9.2 关键设计规则

1. 不要把 Gradle Daemon 当作自己管理的普通子进程；优先让 Tooling API 负责 Daemon 生命周期。
2. 将 Connector 参数设计为不可变快照，明确哪些参数影响连接复用。
3. ProjectConnection 与单次 Operation 分开管理。
4. 统一所有 Operation 的 Java Home、JVM 参数、Environment、Cancellation、Progress、stdout/stderr。
5. 通用模型请求与插件专属模型 Provider 分离。
6. 为模型 Provider 定义阶段、目标层级、必需/可选、并行策略、版本能力与失败策略。
7. 不要求每个插件模型都由核心模块直接依赖；通过适配器注册模型 Provider。
8. 不要让一个模型获取失败自动导致整个项目结构清空；需要定义部分成功与失败隔离策略。
9. Init Script 必须版本化、可审计、最小化注入，并明确脚本由 IDE 管理还是用户提供。
10. Daemon stop、ProjectConnection disconnect、Operation cancel 必须是不同 API。

### 9.3 建议的接口边界

- `GradleConnectionService`：获取/复用/释放 ProjectConnection。
- `GradleDistributionResolver`：Wrapper、Local、Bundled、指定版本选择。
- `GradleExecutionConfigurator`：将执行快照应用到 Tooling API Operation。
- `ToolingModelProvider`：定义某插件/模型的抓取请求。
- `ToolingBuildActionRunner`：运行普通或 phased BuildAction。
- `GradleProjectModelConverter`：将 Tooling DTO 转为 IDE 中立 Project Model。
- `GradleProjectAdapter`：把中立模型扩展为 Java/Kotlin/Android/Spring 等领域模型。

---

## 10. 当前研究覆盖与后续审计项

### 10.1 本轮已核验

- [x] GradleManager Execution Settings Provider。
- [x] GradleExecutionSettings 关键配置结构。
- [x] ConnectorParams 快照。
- [x] GradleConnectorFactory Distribution / User Home / TTL。
- [x] GradleConnectorServiceImpl 连接缓存与复用。
- [x] 连接取消与 Project Dispose 清理。
- [x] GradleExecutionHelper.getModel(BuildEnvironment)。
- [x] GradleExecutionHelper.prepareForExecution()。
- [x] GradleProjectResolver 同步入口与 phased Build Action 调用。
- [x] GradleModelFetchAction 与 GradleModelControllerImpl。
- [x] Init Script / Tooling Extension 注入路径。
- [x] BuildLauncher / TestLauncher 选择条件。

### 10.2 下一轮需要继续追踪

- [ ] Gradle Settings UI 的每个选项到持久化对象的完整映射（Global / Linked Project / Local）。
- [ ] Gradle JVM 解析：Project SDK、Gradle JVM、Daemon JVM Criteria、Java Toolchain 的边界与优先级。
- [ ] Wrapper 下载、Gradle Distribution 安装、校验和、缓存目录和失败恢复。
- [ ] Gradle User Home、Gradle Cache、Init Script、Gradle Properties 的优先级与作用域。
- [ ] Gradle Connector 的并发连接行为、连接参数变化和 Daemon 复用边界。
- [ ] BuildAction 模型 Provider 的具体注册、阶段顺序、序列化与 classloader 隔离。
- [ ] Gradle 版本兼容矩阵和 Tooling API 版本兼容策略。
- [ ] Dependency Resolution、Artifact Download、Repositories 与 Version Catalog 的通用链路。
- [ ] Composite Build、Included Build、buildSrc、独立 Build 的完整拓扑。
- [ ] 普通 Java/Kotlin/Spring Boot 项目在没有 Android 专属适配器时的通用导入与构建路径。
- [ ] Gradle Task Tree、Build Events、Test Events、Diagnostics 和 Debugger 的端到端事件流。

### 10.3 研究边界

本轮没有声称已经逐个审计全部 Gradle Settings UI、所有 Gradle 版本兼容分支、所有插件模型 Provider 或完整依赖解析系统。上述项目已列为下一轮明确审计项。源码事实与 ZeroStudio 设计建议分开记录。

---

## 11. 关键源码链接（固定 commit）

- [GradleManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java)
- [GradleConnectorFactory.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorFactory.kt)
- [GradleConnectorParams.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorParams.kt)
- [GradleConnectorServiceImpl.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorServiceImpl.kt)
- [GradleExecutionSettings.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleExecutionSettings.java)
- [GradleExecutionHelper.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)
- [GradleProjectResolver.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java)
- [GradleModelFetchActionRunner.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/modelAction/GradleModelFetchActionRunner.kt)
- [GradleModelFetchAction.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelFetchAction.java)
- [GradleModelControllerImpl.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelControllerImpl.kt)
- [GradleTaskManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)
- [GradleInitScriptUtil.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleInitScriptUtil.kt)
- [GradleProjectResolverExtension.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolverExtension.java)

