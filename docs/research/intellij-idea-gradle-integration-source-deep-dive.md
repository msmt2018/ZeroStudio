# IntelliJ IDEA Gradle Integration：源码深度审计（第二轮）

> **研究对象：** `msmt2018/intellij-community`，重点检查 `plugins/gradle`、`plugins/gradle/tooling-extension-api`、`plugins/gradle/tooling-extension-impl`。
>
> **研究日期：** 2026-12-18  
> **定位：** 本文是第一轮架构文档的源码深挖补充，重点记录真实类、方法、扩展点、数据流和可验证结论。路径均以仓库 `master` 为入口；由于 master 持续变化，引用时应同时记录本地 checkout 的 commit SHA。  
> **主文档：** [IntelliJ IDEA Gradle Integration Architecture](intellij-idea-gradle-integration-architecture.md)

---

## 1. 本轮核心结论

本轮源码核验修正并深化了第一轮的一个重要简化：**当前 Gradle Sync 不能只描述为 Resolver 生成 DataNode，再由 ProjectDataService 导入 Module。**

实际代码呈现出并行存在的两套机制：

1. **External System / DataNode 兼容模型**：`GradleProjectResolver` 仍然实现 `ExternalSystemProjectResolver`，生成 `DataNode<ProjectData>`、`ModuleData`、依赖、Source Set 等外部系统模型；`externalProjectDataService`、`externalProjectData.extension` 等注册仍然存在。
2. **分阶段 Gradle Sync / Workspace Model 路径**：`GradleModelFetchAction` 分阶段抓取模型，IDE 端 `GradleSyncProjectConfigurator` 在模型阶段完成回调后运行 `GradleSyncContributor`，并通过 `WorkspaceModel.update` 更新实体存储；`GradleSyncExtension` 负责同步模型与现有项目存储之间的桥接和兼容处理。

这意味着 IDEA 的 Gradle 集成不是单一线性导入流程，而是一个逐步演进的系统：外部系统兼容层、Gradle 专用模型抓取层、分阶段同步层、Workspace Model 层和旧 JPS/Bridge 兼容层共同工作。

### 1.1 关键架构图

```mermaid
flowchart TB
  subgraph IDE["IDE process"]
    GM["GradleManager / ExternalSystem"]
    R["GradleProjectResolver"]
    EH["GradleExecutionHelper"]
    RUN["GradleModelFetchActionRunner"]
    LISTENER["GradleModelFetchActionListenerAdapter"]
    SYNC["GradleSyncProjectConfigurator"]
    CONTRIB["GradleSyncContributor"]
    EXT["GradleSyncExtension"]
    WM["WorkspaceModel.update"]
    BRIDGE["Legacy JPS / Bridge / External Data"]
  end
  subgraph DAEMON["Gradle daemon / build process"]
    INIT["IDE Init Scripts"]
    ACTION["GradleModelFetchAction : BuildAction"]
    CTRL["GradleModelControllerImpl"]
    PROVIDERS["ProjectImportModelProvider implementations"]
    MODELS["Gradle Tooling Models"]
  end
  GM --> R
  R --> EH
  EH --> RUN
  RUN --> ACTION
  INIT --> PROVIDERS
  ACTION --> CTRL
  CTRL --> PROVIDERS
  PROVIDERS --> MODELS
  MODELS --> ACTION
  ACTION --> LISTENER
  LISTENER --> SYNC
  SYNC --> CONTRIB
  CONTRIB --> WM
  EXT --> WM
  R --> BRIDGE
  WM --> BRIDGE
```

图中表示两条数据落地路线的关系，不代表所有工程、插件和同步阶段都会同时走过每一个节点。

---

## 2. 仓库结构与模块边界

### 2.1 Gradle Integration 相关模块

| 模块 / 目录 | 责任 |
|---|---|
| `plugins/gradle/src` | IDEA 侧 Gradle 集成：Manager、Resolver、Task Manager、Settings、Sync、Execution |
| `plugins/gradle/tooling-extension-api/src` | IDE 与 Gradle 侧共享的 Tooling Extension API、模型抓取阶段与控制器接口 |
| `plugins/gradle/tooling-extension-impl/src` | 在 Gradle Build/Daemon 环境运行的模型生产、模型抓取 Action、序列化和 Gradle 版本适配 |
| `plugins/gradle/java/src` | Java Gradle Run/Build 运行配置、执行集成 |
| `plugins/gradle/testFramework/src` | Gradle 集成测试基础设施 |
| `plugins/gradle/tests` | 单元、集成、导入、同步、执行测试 |
| `plugins/kotlin/gradle/gradle-java` | Kotlin Gradle Source Set、Kotlin Multiplatform 等扩展 |
| `plugins/kotlin/gradle/gradle-tooling` | Kotlin Gradle Tooling Model / ModelBuilder |
| `plugins/gradle/plugin-resources/intellij.gradle.xml` | Gradle 插件 Extension Point 与实现注册清单 |

注意：`tooling-extension-api` 和 `tooling-extension-impl` 是两个不同模块。不能把 Gradle 侧模型生产逻辑误放在 IDEA 侧 Resolver 中。

### 2.2 插件描述符注册是理解架构的第一入口

文件：

- [intellij.gradle.xml](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/plugin-resources/intellij.gradle.xml)

源码可见注册：

- `externalSystemManager` → `GradleManager`
- `externalProjectDataService` → `GradleSourceSetDataService`、`CompositeBuildDataService`、`GradleExtensionsDataService`、`GradleExcludeBuildFilesDataService`
- `projectResolve` → `BaseResolverExtension`、`CommonGradleProjectResolverExtension`
- `syncContributor` → `GradleProjectRootSyncContributor`、`GradleContentRootSyncContributor`、`GradleVersionCatalogSyncContributor`
- `syncExtension` → `GradleJpsSyncExtension`、`GradleDependencySyncExtension`、`GradleBaseSyncExtension`、`GradleDependencySubstitutionSyncExtension`
- `taskManager` → Resolver Bridge、Debugger Bridge
- `executionHelperExtension` → Task Execution Measuring、Telemetry Agent Providing
- `externalProjectData.extension` → Cleanup、Module-to-Gradle-Project Connector、Synthetic Entity Source Marker

该清单说明 Gradle 集成的能力不是集中在一个 Manager 类中，而是由多个独立扩展点组合。新增能力时，应先判断扩展点属于模型获取、模型转换、Workspace 更新、执行配置还是 UI/诊断，而不是把逻辑全部塞入 Resolver。

---

## 3. GradleManager：外部系统注册与每次执行设置组装

源码：

- [GradleManager.java](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java)

### 3.1 Manager 的关键职责

`GradleManager` 实现：

`ExternalSystemManager<GradleProjectSettings, GradleSettingsListener, GradleSettings, GradleLocalSettings, GradleExecutionSettings>`

它提供：

- Gradle System ID。
- Project 级 Settings Provider。
- Local Settings Provider。
- Execution Settings Provider。
- Resolver 类。
- Task Manager 类。
- Gradle 设置 UI。
- 项目文件选择器、项目图标、任务图标。
- Resolver Extension Point。
- Auto Import Delegate。
- 项目启动和设置变化监听。

### 3.2 Execution Settings Provider 的重要性

`getExecutionSettingsProvider()` 不只是返回用户设置对象，而是把多层设置归一化为一次执行所需的 `GradleExecutionSettings`。

源码中明确处理：

- 链接项目设置与 Root Project Path。
- Gradle Installation / Gradle Home。
- Distribution Type。
- Gradle Service Directory。
- Offline。
- Gradle Daemon VM Options。
- Gradle JVM Home。
- Download Sources。
- Parallel Model Fetch。
- IDE Project Path。
- Resolve Module Per Source Set。
- Qualified Module Names。
- Delegated Build。
- Composite Build Participants。

因此应把 `GradleExecutionSettings` 理解为 **单次执行配置快照**，而不是简单的设置页面 ViewModel。

### 3.3 Composite Build Execution Workspace

`configureExecutionWorkspace()` 会把关联 Composite Build Participant 写入执行设置。部分 participant 的 Module 信息从已有 `ExternalProjectInfo` 的 DataNode 树读取，再转成 `GradleBuildParticipant`。

这意味着 Composite Build 既影响项目模型，也影响任务执行时的构建工作区参数。只在 UI 中把 Included Build 显示成树节点，而执行时不注入相应 Build Participant，不能算完成复合构建支持。

---

## 4. GradleProjectResolver：完整同步入口和两种模型路径

源码：

- [GradleProjectResolver.java](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java)

### 4.1 外层入口

`resolveProjectInfo(syncTaskId, projectPath, isPreviewMode, settings, resolverPolicy, listener)`：

1. 检查 Resolver Policy，只接受 Gradle 自己支持的 Partial Resolver Policy 类型。
2. 生成有效的 `GradleExecutionSettings`。
3. 创建 `GradleProjectResolverIndicator` 和 Tooling API Cancellation Token Source。
4. 构造 `DefaultProjectResolverContext`。
5. 进入 `computeCancellable`，把 Cancellation Token 绑定到当前 External System Task ID。
6. Preview Mode 走 `GradlePreviewCustomizer`，不请求 Gradle Daemon。
7. 正常模式先执行 `GradleSyncProjectConfigurator.onResolveProjectInfoStarted()`，再进入正式 Resolver。

### 4.2 Preview Mode 是真正的独立分支

源码注释给出的原因：

- 下载 Gradle Distribution 或 Build Script Dependencies 可能导致打开项目变慢。
- 即使 Build Script 有错误，也需要允许用户先打开无效工程。

因此 Preview 不应被实现为“完整 Sync 失败后的空白 UI”。它是独立的、避免执行 Gradle 配置脚本的轻量项目预览路径。

### 4.3 正常同步主路径

`resolveProjectInfo(context)` 的关键顺序：

1. 记录 Sync Started 和 Telemetry Span。
2. `GradleWrapperHelper.ensureInstalledWrapper(context)`。
3. `createProjectResolverChain(context)`。
4. 通过 `GradleExecutionHelper.execute(context)` 获取 ProjectConnection。
5. 调用 `doResolveProjectInfo(connection, context, resolverChain)`。
6. 对 Gradle 8.0 以下版本执行额外 `buildSrc` 项目发现。
7. 如果 Reporter 有失败项，抛出 `ExternalSystemPartialResolutionException`，并保留部分 DataNode。
8. 处理取消、异常、Telemetry 收尾。

关键点：部分失败不是简单地丢弃项目树。Resolver 能够携带部分结果返回给外部系统层。

### 4.4 doResolveProjectInfo：模型抓取与数据转换是两个阶段

`doResolveProjectInfo()` 首先构造：

`GradleModelFetchAction(resolverContext.getGradleVersion())`

然后：

- 对 Resolver Extension 链逐个注入 `ProjectResolverContext`。
- 执行 `preImportCheck()`。
- 收集额外 Target Types。
- 收集额外 Project Model Providers。
- 收集要注入 Gradle Tooling Extension Classpath 的类。
- 生成 Main Init Script。
- 根据下载 Sources 设置决定是否插入 Idea Plugin Configurator Init Script。
- 插入 Target Path Mapper Init Script。
- 创建 `GradleIdeaModelHolder`。
- 通过 `GradleModelFetchActionRunner.runAndTraceBuildAction()` 执行 BuildAction。
- 模型抓取完成后执行 `extractExternalProjectModels()`。
- 最后执行 `convertData()`，把模型转换成 DataNode。

这体现出清晰的边界：

**Gradle Daemon 负责执行 Build 并产生 Tooling Models；IDE 进程负责接收、反序列化、归一化和转换为 IDE 项目数据。**

### 4.5 Resolver 的 DataNode 兼容模型

源码中仍然创建：

- `ProjectData`
- `ModuleData`
- `ContentRootData`
- `LibraryData`
- `LibraryDependencyData`
- `CompositeBuildData`
- `GradleSourceSetData`
- `BuildScriptClasspathData`

同时处理：

- Source Set 与 Module 映射。
- Artifact Path 与 Module ID 关联。
- Source Set Content Roots 合并。
- Library / Module Dependency 合并。
- buildSrc Modules。
- Composite Build Participants。
- Library 名称去重。

因此 DataNode 仍然是 External System 数据结构中的重要组成部分，但它不是当前所有 Gradle Sync 工作的唯一数据落地目标。

---

## 5. GradleModelFetchAction：运行在 Gradle Build 侧的模型聚合器

源码：

- [GradleModelFetchAction.java](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelFetchAction.java)

实现：

`BuildAction<GradleModelHolderState>`

### 5.1 BuildAction 的状态

主要字段：

- `myGradleVersion`
- `myModelProviders`：按 `GradleModelFetchPhase` 分组的 Provider 集合。
- `myTargetTypes`：Tooling Model Adapter 的额外目标类型。
- `myUseProjectsLoadedPhase`
- `myUseStreamedValues`
- `myProjectLoadedAction`
- `myModels`：Gradle Daemon 内模型持有器。

模型 Provider 被放在有序 Map 中，避免不同阶段的模型获取无序执行。

### 5.2 BuildAction.execute() 主要步骤

1. `configureAdditionalTypes(controller)`：必要时把额外模型类型注册到 Gradle Tooling Protocol Adapter。
2. 创建单线程模型转换 Executor。
3. 启动 Telemetry Span。
4. `doExecute()` 判断当前处于 Projects Loaded 还是 Build Finished 阶段。
5. 首次阶段初始化模型容器。
6. 按 Fetch Phase 执行 Model Providers。
7. 将待返回状态发送给 BuildController。
8. 返回最终 `GradleModelHolderState`。

### 5.3 初始化根 Build 与 Included Builds

`initAction()`：

- 获取根 `GradleBuild`。
- 校验根 Build Model。
- 使用 `GradleBuildUtil.getAllNestedBuilds()` 发现嵌套 Build。
- 获取 Gradle Daemon ClassLoader。
- 构造 `ToolingSerializerConverter`。
- 构造 `GradleDaemonModelHolder`。

这一步非常关键：IDE 不只是对根 Gradle Project 调一次 getModel，而是先确定 Build 集合，再把模型查询委托给 Provider，支持多个 Build 的模型抓取。

### 5.4 Provider 模型

`ProjectImportModelProvider` 负责在指定 Fetch Phase 生产一组模型。

Provider 可使用：

- `BuildController`
- `GradleModelController`
- `Collection<GradleBuild>`
- `GradleModelConsumer`

并将 Build Model 或 Project Model 交给 Consumer。

例如：

- `GradleSourceSetModelProvider` 请求 `GradleSourceSetModel`。
- `GradleTaskModelProvider` 请求 `GradleTaskModel`。
- Kotlin 插件可注册自己的 Model Provider。
- Android 相关插件可请求 Android 专用模型。

IDE 端 Resolver Extension 提供 Provider 类；Gradle 侧 BuildAction 在目标 Gradle 环境中运行这些 Provider。这是 IDEA 自定义 Tooling Model 的主要扩展机制之一。

### 5.5 模型序列化和 ClassLoader 边界

`ToolingSerializerConverter` 使用 Gradle Daemon ClassLoader 创建 `ToolingSerializer`，把模型转换为可在 IDE 进程使用的表示。

代码对 `IdeaProject` 的序列化失败采用严格处理；其他可选模型序列化失败时会记录错误并允许返回原对象路径继续处理（具体是否可传输仍取决于后续模型边界）。

这一点揭示了 IDE/Gradle 双进程模型的核心问题：

- Gradle Plugin 类型可能只存在于 Gradle Daemon ClassLoader。
- IDE 客户端不一定有同样的类路径。
- 模型需要有稳定的传输表示。
- 模型 DTO 不应无条件携带 Gradle 内部对象、ClassLoader 对象或不可序列化资源。

---

## 6. GradleModelControllerImpl：批量、并行和容错模型抓取

源码：

- [GradleModelControllerImpl.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelControllerImpl.kt)

### 6.1 模型查询请求描述

内部请求参数包括：

- Model Class。
- Model Parameter。
- Execution Mode：DEFAULT / PARALLEL / SEQUENTIAL。
- Target Level：BUILD / PROJECT。
- Project Traversal：DIRECT / RECURSIVE。
- Suppress Failures。
- Optional Model。

这是比简单 `getModel(Class)` 更完整的模型查询调度器。

### 6.2 项目级模型查询

Project Level 查询会从 Build 集合收集目标 Project：

- DIRECT：从 `GradleBuild.projects` 收集。
- RECURSIVE：从 Root Project 开始，使用 Breadth-First Traversal 遍历子项目。

### 6.3 并行查询

当 Execution Mode 为 PARALLEL，或 DEFAULT 且全局并行抓取启用时：

- 为每个 Target 构造一个 BuildAction。
- 每个 Action 在自己的 BuildController 中请求对应模型。
- 通过父 BuildController.run(buildActions) 并行运行。
- 收集结果并交给 Model Consumer。

顺序模式则逐个 Target 请求模型。

这意味着“并行模型抓取”不是在 IDE 线程池里同时调用同一个 ProjectConnection，而是通过 Gradle BuildController 的 BuildAction 机制并行请求目标模型。

### 6.4 可选模型与必需模型

源码区分：

- Required Model：缺失应失败。
- Optional Model：缺失可以返回 null。
- Suppressed Failure：调用方明确要求抑制错误。
- Unknown Model：模型类型不被目标 Gradle Build 提供。

这对 IDE 插件兼容性很重要：Android/Kotlin/第三方 Gradle Plugin 模型不一定在每个项目、每个版本都存在，不能将可选模型缺失视为整个工程同步失败。

### 6.5 Resilient Model Fetch

当 Resilient Model Fetch API 可用时，使用 `BuildController.fetch(...)` 获取 `FetchModelResult`：

- 从 Result 取得 Model。
- 读取结构化 Failure。
- 把失败转成 `GradleModelFetchFailureResult`，通过 `BuildController.send()` 回传。
- Optional Unknown Model Failure 可被过滤。
- Required Root Model 如果无效，会回退到严格 `getModel()`，让 Gradle 原始异常显现，而不是继续使用无效根模型导致后续 NPE。

旧路径则根据 Optional / Required 选择 `findModel()` 或 `getModel()`，并根据 Suppress Failure 决定是否抑制异常。

这是一种很有价值的错误语义设计：**区分“模型不存在”“可选模型失败”“目标项目配置失败”和“根 Build 无法建立”。**

### 6.6 版本兼容开关

源码使用：

`idea.use.resilient.model.fetch`

控制是否走 Resilient Model Fetch API。该开关与目标 Gradle API 能力有关，不能对所有 Gradle 版本无条件启用。

---

## 7. 分阶段同步：GradleModelFetchPhase 与 GradleSyncPhase

源码：

- [GradleModelFetchPhase.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/tooling-extension-api/src/com/intellij/gradle/toolingExtension/modelAction/GradleModelFetchPhase.kt)
- [GradleSyncPhase.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncPhase.kt)
- [GradleSyncProjectConfigurator.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/GradleSyncProjectConfigurator.kt)

### 7.1 两类 Phase 不要混淆

- `GradleModelFetchPhase`：Gradle Build 侧何时抓取哪类模型。
- `GradleSyncPhase`：IDE 侧何时使用已取得的模型更新 Workspace Model。

后者可由前者映射得到，也可以有 Static Phase 等不依赖 Gradle 模型抓取完成的阶段。

### 7.2 同步阶段的意义

模型抓取阶段在代码中包含：

- Project Loaded Phase。
- Project Model Phase。
- Project Source Set Phase。
- Project Source Set Dependency Phase。
- Script Model Phase。
- Additional Model Phase。

具体常量、阶段顺序及 Gradle 版本支持要以目标 commit 的 `GradleModelFetchPhase.kt` 为准。

这些阶段使 IDEA 能在所有模型都抓完之前就开始更新部分 IDE 项目状态，降低大型工程“长时间无反馈”的问题。

### 7.3 Static Phase 与 Dynamic Phase

`GradleSyncProjectConfigurator.onResolveProjectInfoStarted()` 会先执行 Static Phase Contributor。

模型抓取完成或阶段完成后，Listener 回调再执行 Dynamic Phase Contributor。

因此：

- Static：不依赖 Gradle Model Fetch 的同步任务。
- Dynamic：依赖某个 Model Fetch Phase 的同步任务。
- Contributor：生产本阶段的项目模型实体。
- Extension：在 Workspace Model 更新中处理跨模型合并、桥接和兼容。

### 7.4 Contributor 与 Extension 的边界

`GradleSyncContributor.createProjectModel(context, storage)` 返回新的 `ImmutableEntityStorage`。

`GradleSyncExtension.updateProjectModel(...)` 在 `WorkspaceModel.update` 期间修改 MutableEntityStorage。

Extension 文档明确警告：该方法在 Write Action 中执行，不能做重量级操作。

因此推荐分工：

- 耗时计算、Gradle 模型解析、文件扫描：Contributor / 模型抓取阶段。
- Workspace Entity 合并和轻量映射：Sync Extension。
- Workspace Commit 后的旧 Bridge 更新：Bridge / 对应后处理阶段。

### 7.5 阶段回调时序图

```mermaid
sequenceDiagram
  participant Resolver
  participant Runner as GradleModelFetchActionRunner
  participant Daemon as Gradle BuildAction
  participant Adapter as ModelFetchActionListenerAdapter
  participant Config as GradleSyncProjectConfigurator
  participant Contributor as GradleSyncContributor
  participant Workspace as WorkspaceModel

  Resolver->>Config: onResolveProjectInfoStarted
  Config->>Contributor: Static Phase
  Contributor-->>Config: ImmutableEntityStorage
  Config->>Workspace: WorkspaceModel.update
  Resolver->>Runner: runAndTraceBuildAction
  Runner->>Daemon: BuildAction / phased action
  Daemon-->>Adapter: ProjectLoaded / phase state
  Adapter->>Config: onModelFetchPhaseCompleted
  Config->>Contributor: Dynamic Phase(s)
  Contributor-->>Config: ImmutableEntityStorage
  Config->>Workspace: WorkspaceModel.update
  Daemon-->>Adapter: BuildFinished / final state
  Adapter->>Config: onModelFetchCompleted
  Config->>Workspace: final phase update
```

图示为核心逻辑时序，省略了 streamed value 回调、失败回调和重试/取消分支。

---

## 8. GradleExecutionHelper：Tooling API 低层执行控制面

源码：

- [GradleExecutionHelper.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)
- [GradleExecutionContext.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionContext.kt)
- [GradleExecutionContextImpl.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionContextImpl.kt)
- [GradleConnectorServiceImpl.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorServiceImpl.kt)

### 8.1 统一 Execution Context

`GradleExecutionContext` 表示一次 Gradle 操作：

- IDE Project。
- 当前 Gradle Project Path。
- ExternalSystemTaskId。
- GradleExecutionSettings。
- Notification Listener。
- Cancellation Token。
- BuildEnvironment。
- Gradle Version。
- Execution Reporter。

Sync、Model Fetch、Task Build 等操作都可共享这一上下文语义。

### 8.2 execute() 生命周期

`GradleExecutionHelper.execute()`：

1. 处理项目目录和 Build File 参数。
2. 尝试推断目标 Gradle 版本。
3. 获取 `GradleConnectorService`。
4. 通过 `withGradleConnection(context)` 获取连接。
5. 调整 System Properties。
6. 首先获取 `BuildEnvironment`。
7. 检查 IDEA 支持的 Gradle/JVM 组合。
8. 执行调用方传入的操作。
9. 把异常转换为用户可读的 ExternalSystem / Build Issue。
10. 关闭 Reporter。

### 8.3 prepareForExecution() 统一配置

对 `LongRunningOperation` 的配置包括：

- IDEA 标识参数。
- Logging Level。
- Execution Helper Extensions。
- System Properties。
- JVM Arguments。
- Gradle Arguments。
- Environment Variables。
- Java Home。
- Progress Listeners。
- Standard Input / Output / Error。
- Cancellation Token。

该方法不仅供 BuildLauncher 使用，也用于 ModelBuilder / BuildAction 等长操作配置。

### 8.4 System Properties 隔离

源码在 Gradle 7.6+ 路径调用：

`operation.withSystemProperties(emptyMap())`

目的是避免客户端 JVM 的 System Properties 被隐式传给 Gradle Daemon。旧版本有历史兼容处理。

这对 ZeroStudio 很重要：不要让 Android 宿主进程、Tooling Server JVM 和 Gradle Daemon 的系统属性无意共享。执行参数应该显式白名单传递。

### 8.5 Progress Listener

`GradleProgressListener` 同时注册旧式 `ProgressListener` 和结构化 `org.gradle.tooling.events.ProgressListener`，并按 OperationType 订阅 Task、File Download，以及测试场景的 Test / Test Output。

这体现出双通道设计：

- Standard Output / Error：保留原始控制台文本。
- Tooling Progress Events：提供结构化阶段、任务和测试事件。

不能只依赖 stdout 解析构建状态。

---

## 9. GradleConnectorService：连接复用与生命周期管理

源码：

- [GradleConnectorServiceImpl.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorServiceImpl.kt)

源码显示它维护：

- `connectorsMap`：按连接参数缓存 Gradle Project Connection 包装对象。
- `cancellationTokens`：追踪正在运行的 Gradle Build Cancellation Token。
- `knownGradleUserHomes`：已知 Gradle User Home / Service Directory。
- `shutdownStarted`：进程关闭状态。

`withGradleConnection()` 负责：

- 记录 Gradle Connection Telemetry。
- 将当前 Cancellation Token 纳入连接服务追踪。
- 生成 Connector Params。
- 获取连接。
- 对可关闭连接使用 `use` 自动释放。
- 对特殊 NonClosableConnection 采用不同生命周期。

因此不能简单地“每次同步创建一个 GradleConnector、每次任务执行都永久保留 ProjectConnection”。连接服务本身有复用和释放策略。

研究时还需继续检查：

- Connector Params 的完整 Key。
- 哪些配置变化会导致新连接。
- NonClosableConnection 的使用场景。
- 项目关闭、IDE 退出和 Daemon 清理策略。
- Cancellation Token 与 Gradle Daemon Stop 的关系。

---

## 10. GradleTaskManager：BuildLauncher 与 TestLauncher 选择

源码：

- [GradleTaskManager.java](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)

### 10.1 执行入口

`executeTasks(projectPath, id, settings, listener)`：

1. 如果处于 In-Process 模式，先询问 Task Manager Extensions 是否接管任务。
2. 创建 Task Execution Context。
3. 创建 Cancellation Token Source 并按 Task ID 登记。
4. Wrapper 模式下确保 Wrapper 安装。
5. 创建 Gradle Execution Context。
6. 通过 `GradleExecutionHelper.execute()` 获取连接。
7. 准备 Debugger、Script Debugging、Test Events、Task Init Scripts、Composite Build Arguments。
8. 执行具体 Launcher。
9. 在 finally 中清除 Task ID 的 Cancellation Token 映射。

### 10.2 TestLauncher 不是所有测试的默认执行方式

源码中的适用条件包括：

- Registry 功能开关开启。
- 不是不支持的 Remote Target 执行环境。
- 本次 Run Configuration 是测试重跑场景。
- Gradle 版本满足最低要求（源码中有 8.3 / 8.4 的差异检查）。
- 工程没有触发当前版本下不支持的 Included Build 情况。
- 目标 Task 是 JVM Test Task。
- 没有混入非 JVM Test Task。
- 没有不兼容的额外命令行选项。

满足条件才用 `ProjectConnection.newTestLauncher()`，否则退回 `newBuild()`。

这说明 TestLauncher 是能力受限的优化路径，不能将“IDE 支持 Gradle 测试”简单等同于“所有测试都通过 TestLauncher”。

### 10.3 任务取消

Task Manager 使用 `ConcurrentHashMap<ExternalSystemTaskId, CancellationTokenSource>`，取消时查找对应 Token 并调用 cancel。只有 In-Process 模式才进一步向 Task Manager Extensions 委托。

取消是按 Operation ID 关联的，而不是对整个 Gradle Daemon 做粗粒度 kill。

---

## 11. Init Script 与 Tooling Extension 的装配

源码入口：

- [GradleInitScriptUtil.kt](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleInitScriptUtil.kt)
- [GradleExecutionSettings.java](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleExecutionSettings.java)
- [GradleProjectResolver.java](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java)

Resolver Extension 可以提供：

- Project Model Providers。
- Build Model Providers。
- Tooling Extension Classes。
- Target Types。
- Extra JVM Args。
- Extra Command Line Args。

Resolver 将 Extension 提供的类收集起来，生成 Main Init Script，并把 Init Script 路径作为 Gradle 参数传入。

因此 IDEA 的自定义 Gradle Tooling Model 不是“IDE 直接反射访问 Gradle Project”。它通常经过：

1. IDE 侧注册 Provider / Extension。
2. 准备 Gradle 侧 Tooling Extension Classpath。
3. 生成 Init Script。
4. 在 Gradle Build 中注册模型构建服务。
5. BuildAction 调用 Provider。
6. Tooling Model 由 Serializer 转换并回传。

Init Script 需要按 Gradle 版本生成兼容实现。IDE 不应假设所有 Gradle 版本支持同一种插件注册 API。

---

## 12. 扩展点体系：把插件能力拆成独立责任

本轮从 `intellij.gradle.xml` 和接口定义确认的主要扩展点：

| Extension Point | 职责 |
|---|---|
| `org.jetbrains.plugins.gradle.projectResolve` | 旧/兼容 Resolver 模型扩展 |
| `org.jetbrains.plugins.gradle.syncContributor` | 分阶段生产 Workspace 项目实体 |
| `org.jetbrains.plugins.gradle.syncExtension` | Workspace 更新阶段跨模型合并、桥接、兼容 |
| `org.jetbrains.plugins.gradle.taskManager` | 任务执行接管或增强 |
| `org.jetbrains.plugins.gradle.executionHelperExtension` | 配置 Tooling API Operation |
| `org.jetbrains.plugins.gradle.issueChecker` | 检查并识别常见构建/同步问题 |
| `org.jetbrains.plugins.gradle.issueMerger` | 合并相同或相关 Sync Issue |
| `org.jetbrains.plugins.gradle.gradleJvmResolver` | 解析 Gradle 应使用的 JVM |
| `org.jetbrains.plugins.gradle.executionChecker` | 执行前环境检查 |
| `org.jetbrains.plugins.gradle.autoReloadSettingsCollector` | 自动同步输入收集 |
| `org.jetbrains.plugins.gradle.previewCustomizer` | 不执行 Gradle 的项目预览 |
| `org.jetbrains.plugins.gradle.importCustomizer` | 导入行为定制 |

扩展点动态注册不等于可以随意在任意线程执行。必须遵循各接口自身的生命周期、线程和 Write Action 约束。

---

## 13. 源码证据与文件地图

### 13.1 IDE 侧关键文件

| 文件 | 审计重点 |
|---|---|
| `plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java` | ExternalSystemManager、Execution Settings Provider、Composite Participants |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java` | Preview、Cancellation、Model Fetch、DataNode 转换、Partial Resolution |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolverExtension.java` | Resolver 扩展、模型 Provider、Tooling Extension Classpath |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt` | Connection、BuildEnvironment、JVM、参数、环境、进度、错误 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorServiceImpl.kt` | Connection Cache、Token、User Home、连接释放 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/modelAction/GradleModelFetchActionRunner.kt` | BuildAction、Phased Action、Streamed Values |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/modelAction/GradleModelFetchActionListenerAdapter.kt` | 模型状态接收和阶段回调 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/GradleSyncProjectConfigurator.kt` | Static/Dynamic Phase、Contributor、Workspace Update |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncContributor.kt` | Workspace Model Contributor 契约 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/GradleSyncExtension.kt` | Workspace Model 更新扩展契约 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java` | BuildLauncher、TestLauncher、取消和任务扩展 |
| `plugins/gradle/plugin-resources/intellij.gradle.xml` | Extension Point 注册清单 |

### 13.2 Gradle Daemon 侧关键文件

| 文件 | 审计重点 |
|---|---|
| `plugins/gradle/tooling-extension-api/src/com/intellij/gradle/toolingExtension/modelAction/GradleModelFetchPhase.kt` | 模型抓取阶段 API |
| `plugins/gradle/tooling-extension-api/src/com/intellij/gradle/toolingExtension/modelAction/GradleModelController.kt` | 模型查询接口 |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelFetchAction.java` | BuildAction 聚合和分阶段发送 |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelControllerImpl.kt` | 并行模型抓取和失败处理 |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/model/sourceSetModel/GradleSourceSetModelProvider.java` | Source Set Model Provider |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/model/taskModel/GradleTaskModelProvider.kt` | Task Model Provider |
| `plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelSerialization/ToolingSerializerConverter.java` | Gradle/IDE ClassLoader 和模型序列化边界 |

### 13.3 源码入口链接

- [Gradle Plugin Descriptor](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/plugin-resources/intellij.gradle.xml)
- [GradleModelFetchAction](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelFetchAction.java)
- [GradleModelControllerImpl](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/tooling-extension-impl/src/com/intellij/gradle/toolingExtension/impl/modelAction/GradleModelControllerImpl.kt)
- [GradleSyncProjectConfigurator](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/impl/GradleSyncProjectConfigurator.kt)
- [GradleExecutionHelper](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)
- [GradleConnectorServiceImpl](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/connection/GradleConnectorServiceImpl.kt)
- [GradleTaskManager](https://github.com/msmt2018/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)

---

## 14. 对 ZeroStudio 的直接技术启示

ZeroStudio 不需要复制 IntelliJ Platform 的 Swing、DataNode 或 JPS API，但应吸收它的边界和调度设计。

### 14.1 建议的 ZeroStudio 逻辑层

```mermaid
flowchart TB
  UI["Compose Build / Sync / Task UI"]
  APP["Build Orchestrator / Operation Registry"]
  EXEC["Gradle Execution Context"]
  CONN["Tooling API Connection Manager"]
  ACTION["Model Fetch BuildAction"]
  PROVIDER["Model Provider Registry"]
  SNAP["Versioned Model Snapshot"]
  SYNC["Phased Sync Coordinator"]
  CONTRIBUTOR["Sync Contributors"]
  STORE["Workspace / Project Model Store"]
  EVENT["Structured Build & Sync Event Stream"]
  UI --> APP
  APP --> EXEC
  EXEC --> CONN
  CONN --> ACTION
  ACTION --> PROVIDER
  PROVIDER --> SNAP
  SNAP --> SYNC
  SYNC --> CONTRIBUTOR
  CONTRIBUTOR --> STORE
  APP --> EVENT
  ACTION --> EVENT
  SYNC --> EVENT
  EVENT --> UI
```

### 14.2 对应设计

| IDEA 机制 | ZeroStudio 建议 |
|---|---|
| GradleManager | `GradleSystemCoordinator`：统一项目设置、执行设置和 Gradle 系统入口 |
| GradleExecutionContext | `GradleOperationContext`：Operation ID、Build Root、Wrapper、JVM、参数、取消令牌 |
| GradleConnectorService | `ToolingConnectionManager`：连接缓存、并发调度、关闭和 Daemon 生命周期 |
| GradleModelFetchAction | `GradleModelFetchAction`：在 Gradle 侧聚合模型请求 |
| ProjectImportModelProvider | `GradleModelProvider`：按模型域注册 Provider |
| GradleModelController | `GradleModelQueryController`：目标 Build/Project、顺序/并行、可选/必需模型 |
| GradleModelFetchPhase | `ModelFetchPhase`：项目、Source Set、依赖、任务、脚本模型等阶段 |
| GradleSyncContributor | `ProjectSyncContributor`：把模型转换为本地 Workspace Snapshot |
| GradleSyncExtension | `ProjectSyncExtension`：跨模块实体合并和兼容处理 |
| GradleExecutionReporter | `BuildIssueReporter`：结构化错误、位置、分组和修复建议 |

### 14.3 优先级

**P0：执行控制面统一**

- 所有 Build、Sync、Task、Test 使用同一 Operation ID 和状态机。
- 连接缓存和并发策略统一。
- Cancellation Token 与 UI 状态同步。
- 统一 stdout/stderr 与结构化 Tooling Progress Event。
- 记录 Gradle/JDK/Wrapper/参数/环境摘要。

**P1：模型抓取与快照**

- 建立 Model Provider Registry。
- 支持 Build / Project / Source Set 级查询。
- 明确 Optional、Required、Unsupported、Failed、Partial 等模型状态。
- DTO 必须可序列化，不能传递 Gradle Daemon 内部对象。
- Snapshot 带 Schema Version、Gradle Version、AGP Version、Build Identity。

**P2：分阶段 Workspace Sync**

- Project 基础信息优先。
- Source Set 和 Content Roots 次之。
- Dependencies、Variants、Tasks 和 Script Models 按阶段补齐。
- 每个阶段只提交有效实体，避免同步期间长时间空白。
- Workspace 更新区禁止执行 Gradle 请求、文件扫描和重量级计算。

**P3：兼容和容错**

- 可选模型缺失不导致整体 Sync 失败。
- 根模型失败必须阻断不可信的后续处理。
- 部分 Project 配置失败时保留成功 Project。
- 最新成功快照与当前同步失败结果分开存储。
- 所有模型和事件都有来源、目标路径和错误上下文。

---

## 15. 尚未完成的源码审计

本轮已确认核心路径，但不能声称整个 `plugins/gradle` 已逐文件审计。下一轮建议继续：

- [ ] 完整读取 `GradleModelFetchActionRunner.kt`，分析 ProjectsLoaded / BuildFinished / Streamed Values 三种数据回传模式。
- [ ] 完整读取 `GradleDaemonModelHolder`、`GradleModelHolderState`、`GradleModelConsumer`，追踪模型状态聚合和序列化。
- [ ] 完整读取 `GradleInitScriptUtil.kt`，逐段分析 Main Init Script、Tooling Extension Classpath 和 Gradle 版本分支。
- [ ] 完整读取 `GradleSourceSetDataService`、`CompositeBuildDataService`、`GradleExtensionsDataService`，还原旧 DataNode 导入机制。
- [ ] 逐个分析 `GradleSyncContributor` 实现，确认 Workspace Entity 的实际映射。
- [ ] 逐个分析 `GradleSyncExtension` 实现，确认 Workspace 与 JPS Bridge 的兼容机制。
- [ ] 完整读取 `GradleConnectorServiceImpl` 剩余逻辑，分析连接缓存 Key、连接复用和关闭。
- [ ] 分析 `GradleProgressListener`、`GradleExecutionReporterImpl`、Build View Output Dispatcher。
- [ ] 分析 Gradle Wrapper / Daemon JVM criteria / Java Toolchain 的解析优先级。
- [ ] 分析 Android Gradle Plugin 的 Model Provider 和 Android Variant / Artifact / Dependency 导入。
- [ ] 分析 Kotlin Gradle Tooling Model Provider 与 Kotlin Multiplatform Resolver。
- [ ] 通过集成测试验证每个模型阶段、部分失败、Included Build、buildSrc、TestLauncher 和取消流程。
- [ ] 为所有源码引用固定同一 commit SHA，生成版本化源码审计基线。

**审计状态：** 核心同步、模型抓取、执行上下文和任务执行主链已完成第二轮重点核验；DataNode Data Service、所有 Contributor/Extension、Android/Kotlin 专用模型和完整测试矩阵仍待专项审计。


---

## 21. 第三轮：DataNode → Workspace Model 迁移专项

第三轮已经对固定源码基线 `msmt2018/intellij-community@beee6679d2961d92e2946d8fe3be5d035104bb30` 下的 DataService、Contributor、SyncExtension、EntitySource、Phase 和迁移 Bridge 进行专项审计。

关键结论：
- 旧 DataService 仍注册，且分别承担 Source Set Module 创建、Composite Build Settings 回写和 Gradle Extensions Settings 保存等不同职责。
- Contributor 按 Static / Dynamic Phase 生产 Workspace Entity；Entity Source 使用 projectPath + phase 控制归属和替换。
- SyncExtension 在 WorkspaceModel.update 中协调 Sync Storage 与 Project Storage；JPS 兼容、依赖合并和依赖替换仍需要专门处理。
- SyncContributorCleanup、ModuleToGradleProjectConnector、SyntheticEntitySourceMarker 是源码明确存在的迁移期 Bridge；不能宣称 DataNode/DataService 已被完全移除。
- 当前依赖关系表示仍有 Entity Source / 清理能力限制，源码注释明确指出依赖清理仍由 DataService 承担。

完整源码清单、调用流程、Phase 语义、桥接开关和 ZeroStudio 设计建议见 [DataNode → Workspace Model Migration](intellij-idea-gradle-workspace-model-migration.md)。


---

## 22. 第四轮：AGP、Kotlin Gradle、Build/Test UX 与 Workspace Model 内核

第四轮对四个专项方向进行了源码级补充：

1. **AGP Project Model**：AndroidExtraModelProvider / Worker、V2/V1 模型能力协商、VariantDiscovery、ModelCacheV2Impl、GradleAndroidModelData、AndroidModuleDataService 和 GradleAndroidModelEntity。确认 AGP 模型经 DataNode 兼容层导入，随后写入 Module 关联的 Workspace Entity。
2. **Kotlin Gradle**：KotlinGradleModelBuilder、KotlinMPPGradleModelBuilder、KotlinGradleProjectResolverExtension、KotlinMppGradleProjectResolver、KAPT Model 和 KSP Generated Source 接入链。
3. **Build/Test UX**：GradleTaskManager、GradleExecutionHelper、GradleProgressEventConverter、Build View、SMTRunner、TestLauncher、BuildIssue/FileMessage 和 Debugger Proxy。
4. **Workspace Model 内核**：Entity Schema、SymbolicEntityId、EntitySource、replaceBySource、applyChangesFrom、WorkspaceModel.update、eventLog 与增量缓存。

专项文档：
- [AGP Project Model](intellij-idea-agp-project-model.md)
- [Kotlin Gradle Tooling Model](intellij-idea-kotlin-gradle-tooling-model.md)
- [Gradle Build / Test UX](intellij-idea-gradle-build-test-ux.md)
- [Workspace Model Internals](intellij-workspace-model-internals.md)

本轮源码基线：
- IntelliJ Community：`beee6679d2961d92e2946d8fe3be5d035104bb30`
- Android Plugin：`2ee33b6814d7aaf17861f1db27f480be92874f52`
- Google KSP：`f06db5a64e610293591eb4a7793fce618a8e9229`

上述专项文档区分了已核验实现、架构推导和待完成审计，不代表已经逐文件审计整个 AGP/Kotlin/Workspace Model 代码库。


---

## 23. 第五轮：通用 Gradle Connection、Daemon 与 Tooling API 生命周期

第五轮将研究入口从 Android/Kotlin 专属模型移回通用 Gradle Integration 核心，固定审计 `intellij-community@beee6679d2961d92e2946d8fe3be5d035104bb30`。

已核验的核心机制：

- `GradleManager.getExecutionSettingsProvider()` 将全局、链接项目和执行环境配置组装成 `GradleExecutionSettings`。
- `GradleConnectorFactory` 根据 Distribution Type 选择 Local Installation、指定 Wrapper Properties、项目 Wrapper 或 IDEA 推荐 Gradle Version，并配置 Gradle User Home。
- `GradleConnectorServiceImpl` 以 projectPath 缓存 ProjectConnection，以完整 ConnectorParams 判断复用；项目关闭时取消操作、清理 Daemon 并断开连接。
- `GradleExecutionHelper` 统一执行环境、BuildEnvironment 预检、Java Home、JVM 参数、Arguments、Environment、Progress、输出和 Cancellation。
- Sync 主路径使用 `ProjectConnection.action()` phased Build Action，在 ProjectsLoaded / BuildFinished 阶段运行 `GradleModelFetchAction`，而不是把完整同步简化成单个 ModelBuilder.get()。
- Resolver Extensions 通过 ProjectImportModelProvider、额外模型类型、Tooling Extension 类路径和 Init Script 扩展模型获取。
- Task Manager 普通执行使用 BuildLauncher；TestLauncher 只在特定 Gradle 版本、测试任务、重跑意图、参数和执行目标条件下启用。

特别澄清：Gradle Tooling API 不内置 AGP 的 AndroidProject/Variant/Artifact DTO。Tooling API 提供通用连接、模型请求、BuildAction 和任务执行协议；插件或 IDE Tooling Extension 在 Gradle Build 进程中提供具体模型，IDE 侧适配器负责请求和转换。

详细源码链、连接复用策略、Daemon 生命周期、Init Script 注入、模型阶段、BuildLauncher/TestLauncher 区别、ZeroStudio 落地建议及下一轮审计项见 [Connection, Daemon & Tooling API Lifecycle](intellij-idea-gradle-connection-tooling-lifecycle.md)。

本轮尚未完成 Settings UI 每个选项的持久化映射、Wrapper 下载与缓存、Daemon JVM Criteria、Dependency Resolution、Repository、Composite Build 拓扑及各类项目适配器的完整审计；这些仍是明确的后续研究项。
