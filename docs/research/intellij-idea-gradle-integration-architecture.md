# IntelliJ IDEA Gradle Integration：源码架构与实现机制研究

> **研究日期：** 2026-12-18  
> **研究对象：** JetBrains IntelliJ IDEA / IntelliJ Platform 开源仓库中的 Gradle Integration，以及 Gradle 官方 Tooling API。  
> **文档性质：** 源码研究与架构参考，不代表 ZeroStudio 已实现本文所有能力。  
> **ZeroStudio 对照入口：** [tooling/ARCHITECTURE.md](../../tooling/ARCHITECTURE.md)、[Gradle Tooling API & Build System Roadmap](../Development-Plan/gradle/GRADLE_TOOLING_API_AND_BUILD_SYSTEM_ROADMAP.md)。

---

## 1. 研究结论

IntelliJ IDEA 的 Gradle 集成不是一个“执行 gradlew 命令”的薄封装，而是一套以 **IntelliJ Platform External System（外部构建系统抽象）+ Gradle 专用适配器 + Gradle Tooling API + IDE 项目模型导入管线** 为核心的集成体系。

其基本分工如下：

1. **IntelliJ Platform External System** 提供与具体构建系统无关的通用生命周期、项目数据树、导入服务、任务执行接口、设置、通知和 UI 集成点。
2. **Gradle 插件（plugins/gradle）** 实现 Gradle 专用管理器、工程解析器、任务管理器、运行配置、设置、自动导入、模型适配和同步扩展。
3. **Gradle Tooling API** 负责连接目标 Gradle Build、查询 Tooling Model、执行任务/测试、接收进度事件、取消操作。
4. **Gradle Tooling Extension / Init Script / BuildAction** 为标准模型之外的 IDE 专用数据提供扩展通道。
5. **External Project Data → DataNode → ProjectDataService → IDE Module/Library/Content Root** 将 Gradle 世界的模型转换为 IDE 世界的项目结构。
6. **Build/Run/Test/Debug** 并非都由同一个执行器承担；IDE 根据动作类型、项目设置和能力选择 Gradle 委托构建、运行配置或其他平台执行设施。

必须区分三个不同层次：

- Gradle 本身的构建生命周期和任务图；
- Tooling API 暴露给 IDE 的连接、模型、任务执行与事件接口；
- IntelliJ IDEA 在 Tooling Model 之上构建的 IDE 项目模型、索引、编辑器语义和 UI。

IDEA 并不是简单地把 Gradle 的内部 Project/Task 对象长期保存在 IDE 进程中。它通过 Tooling API 在 Gradle 构建环境中取得模型快照，再将模型转换为 IDE 管理的数据结构。

## 2. 研究范围、证据和边界

### 2.1 一手资料

| 资料 | 用途 |
|---|---|
| [JetBrains/intellij-community](https://github.com/JetBrains/intellij-community) | IntelliJ Platform 与 IDEA 开源实现 |
| [plugins/gradle](https://github.com/JetBrains/intellij-community/tree/master/plugins/gradle) | Gradle 专用集成实现 |
| [IntelliJ Platform External System Integration](https://plugins.jetbrains.com/docs/intellij/external-system-integration.html) | 外部系统抽象、DataNode、导入与扩展点 |
| [Gradle Tooling API](https://docs.gradle.org/current/userguide/tooling_api.html) | 官方连接、模型、BuildAction、执行、进度与取消 API |
| [Gradle Tooling API Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/package-summary.html) | API 契约与版本边界 |
| [IDEA Gradle projects](https://www.jetbrains.com/help/idea/work-with-gradle-projects.html) | 用户可见的同步、模块、Source Set、任务和委托构建行为 |
| [IDEA Build tools importing process](https://www.jetbrains.com/help/idea/importing-process.html) | 导入过程与 IDE 项目模型落地行为 |
| [IDEA Gradle settings](https://www.jetbrains.com/help/idea/gradle.html) | Gradle JVM、发行版、构建委托等设置入口 |

### 2.2 开源范围说明

`intellij-community` 是 JetBrains IDE 代码库的开源部分，也是 IntelliJ Platform 开发基础，但不等于所有 JetBrains 产品代码的完整公开镜像。Android Studio 还涉及独立的 Android 插件仓库和 Google 专属实现；部分商业产品功能、服务端能力及内部实现不一定在该仓库公开。

本文将“源码中能直接确认的实现”与“根据官方文档归纳的行为”分开描述，不将未公开实现推断成源码事实。

### 2.3 研究时的仓库构建系统注意事项

IntelliJ Community 仓库当前自身正在迁移到 Bazel。该事实只描述 **IDE 源码仓库自身如何构建**，不能据此推断 IDEA 对用户 Gradle 工程的集成已经改用 Bazel。IDE 产品仍通过 `plugins/gradle` 提供 Gradle 外部系统集成。

## 3. 顶层架构

### 3.1 分层架构图

```mermaid
flowchart TB
  subgraph IDE["IntelliJ IDEA / IntelliJ Platform"]
    UI["Gradle Tool Window / Build View / Settings / Run Configurations"]
    EXT["External System Framework"]
    DATA["External Project Data: DataNode / Key / ExternalEntityData"]
    IMPORT["ProjectDataService / Import Pipeline"]
    MODEL["IDE Project Model: Project / Module / Library / Content Root / Source Root"]
    LANG["PSI / Indexing / Resolve / Code Insight"]
  end
  subgraph GRADLE_PLUGIN["Gradle Integration: plugins/gradle"]
    MANAGER["GradleManager"]
    RESOLVER["GradleProjectResolver + Resolver Extensions"]
    TASK["GradleTaskManager"]
    SETTINGS["GradleSettings / GradleProjectSettings / ExecutionSettings"]
    EXEC["GradleExecutionHelper / Wrapper / Init Scripts"]
    TOOL_EXT["Gradle Tooling Extension / Model Fetch Actions"]
  end
  subgraph GRADLE["Gradle Build Runtime"]
    CONNECTOR["GradleConnector / ProjectConnection"]
    DAEMON["Gradle Daemon + Build JVM"]
    CONFIG["Settings / Plugins / Project Configuration"]
    MODELS["Gradle Tooling Models / Custom Models"]
    TASKS["Task Graph / Task Execution"]
  end
  UI --> EXT
  EXT --> MANAGER
  MANAGER --> SETTINGS
  EXT --> RESOLVER
  EXT --> TASK
  RESOLVER --> EXEC
  TASK --> EXEC
  EXEC --> CONNECTOR
  TOOL_EXT --> CONNECTOR
  CONNECTOR --> DAEMON
  DAEMON --> CONFIG
  CONFIG --> MODELS
  CONFIG --> TASKS
  MODELS --> RESOLVER
  RESOLVER --> DATA
  DATA --> IMPORT
  IMPORT --> MODEL
  MODEL --> LANG
  TASKS --> UI
  TASKS --> EXT
```

### 3.2 核心原则：外部模型与 IDE 模型分离

Gradle Build 是事实来源（source of truth）。IDEA 的模块、依赖、Source Root、编译输出目录等，是根据外部模型同步出来的 IDE 表示。

因此：

- 修改 Gradle 配置后，需要重新同步以更新 IDE 模型。
- IDE 中手工改动由 Gradle 管理的模块结构，可能在下一次同步时被外部模型覆盖。
- IDE 的 Module 不必与 Gradle Project 一一对应：一个 Gradle Project 可以按 Source Set 拆成多个 IDE Module。
- Included Build、复合构建和 `buildSrc` 需要独立建模，不能全部压扁成普通子模块。
- 依赖和源码根目录必须保留来源、作用域、变体及关联关系，否则编辑器解析与真实构建容易不一致。

## 4. IntelliJ Platform External System 抽象层

官方 External System 文档明确把不同构建系统的共性抽象为：根据外部配置构建项目模型、提供任务列表、执行指定任务，以及提供额外集成能力。具体系统负责产生外部数据，平台负责通用的导入和 IDE 数据处理。

### 4.1 ExternalSystemManager 是系统注册与服务入口

源码入口：

- `plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java`

`GradleManager` 实现 `ExternalSystemManager`，并提供 Gradle 系统的身份、设置提供器、执行设置提供器、Project Resolver 类型、Task Manager 类型、配置 UI、图标、自动导入委托以及 Resolver 扩展点。

从源码可确认的职责包括：

- 返回 Gradle 的 `ProjectSystemId`。
- 通过 `GradleSettings`、`GradleLocalSettings` 管理项目级和本地状态。
- 根据链接工程设置生成 `GradleExecutionSettings`。
- 选择 Wrapper、Local Installation 或 IDE Bundled Distribution 等发行版策略。
- 设置 Gradle JVM、VM options、Gradle User Home / Service Directory、Offline、下载 sources、并行模型抓取等参数。
- 将 `GradleProjectResolver` 注册为外部项目解析器。
- 将 `GradleTaskManager` 注册为任务执行器。
- 将 `GradleProjectResolverExtension` 作为可扩展解析链。
- 通过 `GradleAutoImportAware` 和缓存代理定位配置文件变化所影响的外部项目。

这体现出一个重要设计：**平台只依赖 External System 契约，不需要把 Gradle 特有逻辑写进 IntelliJ 的通用项目管理器。**

### 4.2 DataNode 是外部项目数据交换结构

关键类型：

- `DataNode<T>`
- `Key<T>`
- `ExternalEntityData`
- `ProjectData`
- `ModuleData`
- `ContentRootData`
- `LibraryData`
- `LibraryDependencyData`
- `ModuleDependencyData`

DataNode 以 Key 标识节点的数据类型，并通过父子关系形成有向数据树。Gradle Resolver 可以先生成外部项目树，再由平台中对应的 ProjectDataService 负责把不同节点类型导入 IDE。

概念结构：

```text
DataNode<ProjectData>
├── DataNode<ModuleData>
│   ├── DataNode<ContentRootData>
│   ├── DataNode<LibraryDependencyData>
│   ├── DataNode<ModuleDependencyData>
│   ├── DataNode<GradleSourceSetData>
│   └── DataNode<GradleTaskData / Gradle 专用数据>
└── DataNode<CompositeBuildData>
    └── BuildParticipant / Included Build 信息
```

上面是用于说明数据类型关系的概念结构，并非所有节点在每个工程中都会出现，也不是固定不变的完整运行时树。

### 4.3 ProjectDataService 将解析与导入解耦

`ProjectDataService` 是某一种外部数据实体的导入策略。Resolver 不需要直接操作所有 IDE 模块、库和根目录对象，而是把数据放进 DataNode；对应 Data Service 再负责创建、更新或移除 IDE 对象。

这种设计允许：

- Gradle 插件新增 Gradle 专属数据 Key。
- 平台或其他插件为该 Key 注册导入服务。
- 多个外部系统复用同一类 IDE 数据处理服务。
- 外部模型解析与 IDE 模型写入分阶段执行。
- 对特定数据类型增加独立的转换、验证和更新逻辑。

官方文档列出的关键扩展点包括 `com.intellij.externalProjectDataService`。

### 4.4 Import Builder 与 Provider

外部项目导入入口还包括：

- `ProjectImportBuilder`
- `ProjectImportProvider`
- `AbstractExternalProjectImportBuilder`
- `AbstractExternalProjectImportProvider`

Gradle 的 Java 项目导入实现包括：

- `JavaGradleProjectImportProvider`
- `JavaGradleProjectImportBuilder`

这些入口负责把“用户选择某个 Gradle 项目”转化为外部系统导入流程，而不只是简单地把文件夹添加到 IDE。

## 5. Gradle 专用适配层源码地图

以下路径以 JetBrains `intellij-community` 的 `master` 分支为参考。分支会持续变化，研究或调试时应以实际 checkout 的 commit 为准。

### 5.1 核心注册、设置与解析

| 源码 | 主要职责 |
|---|---|
| `plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java` | Gradle External System 总入口，设置提供器、Resolver/TaskManager 注册、自动导入 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java` | 连接 Gradle、请求模型、建立外部项目 DataNode、填充模块和 Source Set |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolverUtil.java` | Module、依赖、项目路径、数据节点等解析辅助 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolverExtension.java` | Resolver 扩展契约 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/CommonGradleProjectResolverExtension.java` | 公共 Gradle 项目模型扩展处理 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleAutoImportAware.java` | Gradle 配置文件变化与外部项目路径关联 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java` | Gradle Task 执行管理器 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleExecutionSettings.java` | 单次外部系统执行上下文 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleProjectSettings.java` | 单个链接 Gradle Build 的项目设置 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleSettings.java` | IDE Project 级 Gradle 设置 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/settings/GradleLocalSettings.java` | 本地状态、缓存和最近操作等设置 |

### 5.2 执行、发行版和模型抓取

| 源码 / 包 | 主要职责 |
|---|---|
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt` | Tooling API 执行环境、连接和执行辅助 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleInitScriptUtil.kt` | 生成和管理 IDE 所需 Init Script |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleWrapperHelper.java` | Wrapper 检测和相关辅助 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/GradleInstallationManager.java` | Gradle 安装和发行版定位 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/modelAction/GradleModelFetchActionRunner.kt` | 模型抓取 Action 的执行辅助 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/modelAction/GradleIdeaModelHolder.kt` | 模型抓取结果的持有与访问 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/syncAction/` | Gradle 同步 Action、同步扩展和同步阶段逻辑 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/` | 外部项目解析、数据树构建、Resolver 扩展 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/` | 任务发现和执行管理 |
| `plugins/gradle/src/org/jetbrains/plugins/gradle/model/` | Gradle 外部模型和 IDE 侧模型 DTO |
| `plugins/gradle/tooling-extension-impl/`（若当前分支存在） | Gradle 侧 Tooling Model / ModelBuilder 扩展实现 |

> 注意：上表是源码阅读入口地图，不保证每个类在所有 IDEA 版本中都保持相同名称或路径。应在目标 commit 中核对文件是否存在，并沿调用关系继续追踪。

## 6. Gradle Project Import / Sync 完整流程

### 6.1 同步流程图

```mermaid
sequenceDiagram
  participant User as User / Project Open
  participant Platform as External System Framework
  participant Manager as GradleManager
  participant Resolver as GradleProjectResolver
  participant Helper as GradleExecutionHelper
  participant API as Gradle Tooling API
  participant Daemon as Gradle Daemon
  participant Data as DataNode / Project Data
  participant Import as ProjectDataService
  participant IDE as IDE Project Model

  User->>Platform: Open / Link / Reload Gradle Project
  Platform->>Manager: resolve system + settings
  Manager-->>Platform: GradleExecutionSettings
  Platform->>Resolver: resolveProjectInfo(...)
  Resolver->>Helper: prepare connection / model fetch
  Helper->>API: GradleConnector.connect()
  API->>Daemon: configure and query target build
  Daemon-->>API: Tooling Models / Build Result
  API-->>Resolver: model snapshots
  Resolver->>Resolver: convert models to DataNode graph
  Resolver-->>Platform: ExternalProjectInfo
  Platform->>Import: importData(DataNode)
  Import->>IDE: update Modules / Libraries / Roots
  IDE->>IDE: refresh indexes / language model
```

### 6.2 导入不是只扫描 build.gradle 文件

IDEA 官方导入说明明确指出，IDE 会在选定的 Gradle JVM 对应的独立 Java 进程中执行构建脚本，然后依据构建工具配置建立 IDE 项目结构，包括：

- Source、Resource、Test Source、Test Resource 目录。
- 每个 Module 的 Java 编译 source/target level。
- Module Libraries 与 Project Dependencies。
- 项目 Language Level。
- Gradle Source Set 对应的 IDE Module。

因此，仅用静态文本解析 `settings.gradle.kts` 和 `build.gradle.kts` 无法完整复刻 IDEA 的工程模型。Gradle 配置本身是可执行代码，插件可以动态创建项目、Source Set、依赖、变体和任务。

### 6.3 GradleProjectResolver 的关键职责

`GradleProjectResolver` 是 Gradle 到 External System 的核心转换器。源码中可看到它使用 Tooling API、IdeaProject/IdeaModule、Gradle 模型、BuildAction、Model Fetch Action、Resolver Extension 等构件。

其工作可以归纳为：

1. 接收 External System 提供的项目路径、执行设置、任务标识和同步策略。
2. 根据 Gradle Distribution、JVM 和项目 Wrapper 建立执行环境。
3. 连接目标 Gradle Build 并请求基础模型。
4. 查询根项目、子项目、模块、Source Set、任务、依赖、构建脚本 classpath、复合构建参与者等数据。
5. 将模型转换为 `ProjectData`、`ModuleData`、`LibraryData`、`ContentRootData` 及 Gradle 专属数据节点。
6. 调用 Resolver Extension 链补充或修正模型。
7. 返回 External Project Data，由平台导入服务更新 IDE 项目结构。

Resolver 不是 Gradle 的第二个配置引擎。实际 Gradle 配置和模型生产仍发生在目标 Gradle Build 进程中。

### 6.4 Resolver Extension 扩展链

Resolver Extension 允许 Gradle 插件或其他 IDE 插件在解析阶段加入额外模型或调整特定数据。其价值是把 Gradle 通用模型解析与 Android、Kotlin、特定插件或 IDE 自身功能分开。

设计上的重要约束：

- 扩展必须有明确执行顺序。
- 扩展应只负责自己拥有的数据域。
- 可选模型失败不应无条件破坏全部项目结构。
- 数据节点必须有稳定 Key 和明确导入服务。
- 版本兼容性和模型缺失需要有降级行为。

## 7. Gradle Tooling API：IDE 与 Gradle 的正式通信边界

### 7.1 核心对象关系

```mermaid
classDiagram
  class GradleConnector {
    +forProjectDirectory(File)
    +useBuildDistribution()
    +useGradleVersion(String)
    +useInstallation(File)
    +connect()
  }
  class ProjectConnection {
    +getModel(Class)
    +model(Class)
    +action(BuildAction)
    +newBuild()
    +newTestLauncher()
    +close()
  }
  class ModelBuilder {
    +withArguments(...)
    +setJavaHome(...)
    +addProgressListener(...)
    +get()
  }
  class BuildLauncher {
    +forTasks(...)
    +withArguments(...)
    +setStandardOutput(...)
    +addProgressListener(...)
    +run()
  }
  class TestLauncher {
    +withTests(...)
    +withArguments(...)
    +run()
  }
  GradleConnector --> ProjectConnection
  ProjectConnection --> ModelBuilder
  ProjectConnection --> BuildLauncher
  ProjectConnection --> TestLauncher
```

Tooling API 是 Gradle 官方为 IDE、CI 和其他工具提供的嵌入式 API。Gradle 官方明确说明 IntelliJ IDEA 使用 Tooling API 导入项目并运行任务。

### 7.2 GradleConnector / ProjectConnection

- `GradleConnector` 是入口：指定目标工程目录、Gradle 分发方式、Gradle User Home、Daemon/JVM 配置等，然后建立连接。
- `ProjectConnection` 表示与一个 Gradle Project/Build 根建立的连接。
- 连接可以查询模型、执行 Build、执行测试、监听进度和取消操作。
- 使用完毕必须关闭连接。
- Tooling API 默认识别 Gradle Wrapper，并使用 Wrapper 所指定的 Gradle 版本。
- Tooling API 使用 Gradle Daemon；不同调用在满足 Daemon 复用条件时可以复用长生命周期进程。

不要把 `ProjectConnection` 与 Gradle 的 `Project` 对象混为一谈。前者是客户端连接句柄，后者属于 Gradle Build 的配置模型。

### 7.3 ModelBuilder 与标准 Tooling Models

标准模型应按能力和目标 Gradle 版本选择。常见模型包括：

| 模型 | 用途 |
|---|---|
| `BuildEnvironment` | Gradle 版本、Java/Gradle 环境信息 |
| `GradleBuild` | Build 结构、根项目和 Included Build 等信息 |
| `BasicGradleProject` | 项目层级、路径、名称、目录 |
| `GradleProject` | 项目描述和任务等基础信息 |
| `BuildInvocations` | 可执行任务和默认任务信息 |
| `IdeaProject` / `IdeaModule` | Gradle IDEA 插件模型，常用于 IDE 互操作 |
| `EclipseProject` | Eclipse 项目模型，可作为部分工程信息来源 |

模型可用性取决于目标 Gradle 版本、插件、构建配置及 API 能力。IDE 不应假定每个项目一定提供所有模型。

### 7.4 BuildAction / BuildController

`BuildAction<T>` 是 IDE 聚合模型的重要机制。Action 在 Gradle Build 环境中执行，并通过 `BuildController` 查询默认项目、指定项目和 Included Build 的模型。

适用场景：

- 一次调用读取多个项目模型，减少多次连接/请求开销。
- 需要把多个 Tooling Model 聚合为一个 IDE DTO。
- 需要在同一次 Build Invocation 内执行模型查询与任务。
- 需要访问标准模型之外的插件模型。
- 需要在模型查询失败时保留部分成功结果。

Gradle 当前文档中的 `BuildController.fetch(...)` 是孵化 API，目标 Gradle 版本要求较新：客户端和目标 Gradle 版本需满足官方文档列出的版本要求；Gradle 9.4 起提供更完整的 daemon 侧 Resilient Sync 支持。不能把 `fetch` 当成所有旧版 Gradle 都支持的 API。

### 7.5 Phased Build Action 与 Resilient Sync

Phased Build Action 可以在不同构建阶段返回模型，例如：

- `projectsLoaded`：较早取得 Build 结构。
- `buildFinished`：配置完成后取得更完整的项目模型。

Gradle 9.4 的 Resilient Sync 允许在部分项目配置失败时，尽量返回可用项目模型和结构化失败信息。IDE 可以据此展示部分项目结构，而不是在第一个配置错误处丢弃所有结果。

对 IDE 的启示：

- 同步结果应支持 Partial Success。
- 每个模型应有成功、缺失、不支持、失败等状态。
- 错误应关联到具体 Build / Project / Model。
- 最近一次成功快照可以保留，但必须标记为 Stale。
- 不应把“模型未取得”直接等价为“模块不存在”。

### 7.6 Tooling API 版本与 JVM 兼容矩阵

必须同时考虑四个版本维度：

1. IDE / Tooling API Client 运行的 JVM。
2. Tooling API 客户端库版本。
3. Gradle Daemon 使用的 JVM。
4. 目标工程 Wrapper 指定的 Gradle 版本。

Gradle 官方文档指出 Tooling API 库随 Gradle 发行版发布；客户端库加载在客户端 JVM 中，而 Gradle Daemon JVM 可以不同。通过 BuildAction 发送到 Gradle 进程的类还必须遵守目标 Gradle/JVM 的字节码兼容要求。

不要只用“当前 Gradle 版本”一个字段表达兼容性。ZeroStudio 应分别记录 Client API、Client JVM、Daemon JVM、Target Gradle、AGP 和 BuildAction bytecode target。

## 8. 任务发现、执行和控制台

### 8.1 任务发现

IDEA 将任务视为外部系统任务模型，而不是只维护一份硬编码任务名称列表。任务信息来源于 Gradle Tooling Model / 任务模型扩展，随后被转化为 External System Task 与 Gradle Tool Window 中的树节点。

任务树至少需要表达：

- 所属 Build 和 Project Path。
- Task Path、名称、描述、Group。
- 可执行性、默认任务和任务分类（若模型可得）。
- 最近执行状态与历史。
- 与其他任务的依赖关系（仅在有可靠数据来源时展示）。

### 8.2 GradleTaskManager

源码入口：

- `plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java`

它作为 `ExternalSystemTaskManager` 的 Gradle 实现，承担外部系统任务执行入口。平台发起的任务请求由 Gradle 专用执行器处理，并结合 `GradleExecutionSettings`、目标工程路径、任务名和命令行参数准备执行。

### 8.3 BuildLauncher 与 TestLauncher

| 需求 | Tooling API |
|---|---|
| 执行一个或多个 Gradle Task | `ProjectConnection.newBuild()` / `BuildLauncher` |
| 运行测试类或测试方法 | `ProjectConnection.newTestLauncher()` / `TestLauncher` |
| 读取模型 | `ProjectConnection.model(...)` / `ModelBuilder` |
| 组合模型与任务 | `ProjectConnection.action(...)` / `BuildActionExecuter` |

BuildLauncher 可配置任务、参数、环境、标准输出/错误、进度监听和 Cancellation Token。TestLauncher 则提供测试选择和测试执行相关 API。

### 8.4 进度事件与 Build View

Tooling API 可以报告构建输出与进度事件，包括项目配置、Task 执行、测试执行等。IDE 将这些事件路由到构建进度 UI、任务状态、日志控制台和测试结果视图。

事件体系至少要区分：

- Build / Root Operation。
- Project Configuration。
- Task Execution。
- Test Execution。
- Dependency Download。
- Artifact Transform。
- Work Item。
- Build Problem / Failure。

不要把所有事件压成普通文本日志；结构化事件能支持任务树状态、耗时统计、进度展示、错误定位和测试结果视图。

### 8.5 取消与连接关闭

Tooling API 支持 Cancellation Token 和构建取消。IDE 侧需要明确区分：

- 取消当前任务执行。
- 取消项目同步。
- 取消测试。
- 关闭 ProjectConnection。
- 停止 Gradle Daemon（影响范围更大，不能与取消当前 Build 混淆）。

取消必须是可观测状态转换，并且要防止旧请求取消新请求、UI 仍显示运行中或连接关闭后继续发送 RPC。

## 9. Wrapper、Gradle JVM、Gradle User Home 与执行设置

IDEA 把项目级设置与 IDE 全局设置分开管理，再在每次执行时生成不可含糊的执行上下文。

### 9.1 Gradle Distribution

常见发行版选择：

- Wrapper：优先尊重工程 `gradle/wrapper/gradle-wrapper.properties`。
- Local Installation：使用用户指定的 Gradle 安装目录。
- IDE Bundled Distribution：IDE 提供的 Gradle 发行版（具体可用性依版本和产品而定）。

### 9.2 JVM 与参数

需要分开处理：

- IDE Runtime JVM。
- Gradle Tooling API Client JVM。
- Gradle Daemon JVM。
- Java Toolchain JVM。
- Android SDK/AGP 相关工具使用的 JDK。

单次执行设置还可能包括：

- Gradle User Home / Service Directory。
- Gradle JVM 参数。
- Gradle 项目参数（`-P`）。
- JVM 系统属性（`-D`）。
- 环境变量。
- Offline Mode。
- Dependency Sources / Javadoc 下载策略。
- 并行模型抓取策略。
- 复合构建参与者。
- Build Delegation 选项。

### 9.3 Wrapper 是项目版本事实来源

默认情况下，Tooling API 感知 Wrapper 并使用它指定的 Gradle 版本。IDE 可以允许用户覆盖发行版，但必须清晰显示项目 Wrapper 与当前覆盖设置之间的差异。

IDE 不应为了“统一版本”而静默修改项目的 Wrapper 文件。

## 10. 自动同步与文件监听

GradleManager 实现 `ExternalSystemAutoImportAware`，并委托给带缓存的 `GradleAutoImportAware`。

自动同步的关键点：

1. 识别哪些文件属于 Gradle Build 配置输入。
2. 将变化文件定位到受影响的 Gradle Build Root。
3. 缓存路径归属判断，避免每次文件事件都完整扫描。
4. 对连续文件变化进行防抖和合并。
5. 当 Gradle Service Directory、Gradle Home、Distribution Type 等执行设置变化时，将链接工程标记为 Dirty。
6. 同步完成后刷新外部模型和 IDE 项目数据。

Gradle 配置输入不应只限于 `build.gradle(.kts)`，还要评估 `settings.gradle(.kts)`、Version Catalog、Wrapper、Gradle Properties、Included Build、Build Logic 等文件。

## 11. Source Set、Module 与依赖模型

### 11.1 Source Set 映射

IDEA 官方文档说明：Gradle Source Set 可以作为独立 IntelliJ Module 表示。典型 Java 工程中的 `main` 和 `test` 会分别进入 IDE 模型，依赖配置也会相应映射。

这解决了 IDE 需要表达不同编译/运行 classpath 的问题：

- main 与 test 的源码目录不同。
- test 依赖 main 输出。
- compileClasspath 与 runtimeClasspath 不同。
- 自定义 Source Set 可能有独立依赖与任务。
- Kotlin、Android 等插件可能在 Gradle Source Set 之上引入更复杂的 source variant 概念。

### 11.2 依赖关系不能只保留 Maven 坐标

IDE 模型应表达：

- External Library Dependency。
- Project / Module Dependency。
- File Dependency。
- Source/Javadoc Artifact。
- Dependency Scope。
- Variant / Attribute 选择信息（来源支持时）。
- 未解析依赖和失败原因。
- 依赖传递关系与冲突选择信息（可获得时）。

依赖数据必须区分声明配置与解析结果。比如 `implementation` 是声明配置，最终的 compile/runtime classpath 是经过属性匹配、变体选择和解析后的结果。

### 11.3 复合构建与 buildSrc

复合构建包含多个独立 Build，不能简单地把 Included Build 当作根 Build 的普通子项目。IDEA 的执行设置中会构建 Build Participant 信息，用于在执行时处理关联构建。

`buildSrc`、Included Build 和独立 Build Logic 需要考虑：

- 自身 Gradle Wrapper / Gradle 版本和构建环境。
- 插件与脚本 classpath。
- 与主 Build 的依赖或替换关系。
- 同步顺序和失败隔离。
- 缓存身份与路径归属。

## 12. Build、Run、Test 的委托策略

IDEA 允许选择 Build and Run 使用 Gradle 还是 IntelliJ IDEA 自身的构建设施。默认 Gradle 委托可保证执行真实 Gradle 构建逻辑，包括插件任务和注解处理等；IDEA 自身编译器对部分 Gradle 构建处理不完全支持，因此对纯 Java/Kotlin 场景可能更快，但不能保证等价。

必须区分：

- **Build delegation**：IDE 的 Build/Run 动作是否交给 Gradle。
- **Gradle Task Run Configuration**：把某组 Gradle Task 作为一个可保存、可复用的运行配置。
- **Application/Test Run Configuration**：运行具体应用或测试。
- **Debug/Attach**：调试目标进程，不能简单等同于 Gradle Task 执行。
- **IDE incremental compilation**：IDE 自己的编译能力，不是 Gradle Build Cache 或 Configuration Cache。

对于 Android/AGP、KSP、KAPT、代码生成、资源生成和自定义 Gradle Plugin，真实构建通常应委托给 Gradle，以避免 IDE 内部编译路径漏掉构建逻辑。

## 13. 缓存、性能与可靠性

### 13.1 需要区分的缓存

| 缓存 | 所属层 | 作用 |
|---|---|---|
| Gradle Daemon | Gradle Runtime | 复用长期运行的构建进程 |
| Gradle Configuration Cache | Gradle | 缓存配置阶段结果 |
| Gradle Build Cache | Gradle | 缓存任务输出 |
| Dependency Cache | Gradle | 缓存模块与构件 |
| IDEA External Project Data | IDE | 保存已导入的外部项目模型 |
| IDEA Local Settings | IDE | 本地项目状态、任务历史等 |
| IDE Index / VFS Cache | IDE | 文件索引和代码解析 |

IDE 的项目模型缓存不能替代 Gradle 自己的配置缓存或构建缓存。

### 13.2 性能策略

从 IDEA/Gradle 集成角度应关注：

- 聚合模型请求，减少 Tooling API 往返。
- 只请求编辑器或 UI 真正需要的模型。
- 通过 BuildAction 批量读取多项目模型。
- 并行抓取必须遵循目标 Gradle 版本和模型安全约束。
- 同步和构建对同一个 ProjectConnection/Build 的并发访问需要调度。
- 缓存必须带 Build 身份、配置指纹、Gradle/AGP 版本和 Schema 版本。
- 大型工程分阶段更新 UI，避免同步结束前长时间无反馈。
- 模型转换和索引不能阻塞 UI 线程。
- 失败时保留最近成功快照并标记数据过期。

## 14. 安全边界

Gradle 项目导入不是无害的静态文件读取。构建脚本、Settings Plugin、项目 Plugin、Init Script 和 Build Logic 都可能执行代码。

IDE 需要考虑：

- 首次打开工程的信任提示。
- 不可信项目的 Preview / Restricted Mode。
- 项目同步执行的代码与外部进程权限。
- Gradle Daemon 的 JVM 参数和环境变量隔离。
- 不在日志中暴露 Token、代理密码、仓库凭据。
- Init Script 的来源、内容、注入时机和可审计性。
- 下载 Wrapper / Gradle Distribution 的校验与来源。
- 外部进程退出、取消和超时处理。
- 对项目配置执行和任务执行采用不同权限/确认策略。

官方 IDEA 导入流程说明：不信任的工程会进入受限预览模式；信任工程后才执行构建脚本并将外部模型导入 IDE。这是 IDE 集成必须正视的安全边界。

## 15. IDEA Gradle 集成的源码阅读顺序

建议按以下顺序逐层阅读，避免直接从 1000 行 Resolver 开始：

1. `GradleManager.java`：看懂 ExternalSystem 注册、设置和入口映射。
2. `GradleExecutionSettings.java`、`GradleProjectSettings.java`、`GradleSettings.java`：看懂每次执行的配置从哪里来。
3. `GradleProjectResolver.java`：跟踪同步入口、Tooling API 模型请求和 DataNode 生成。
4. `GradleProjectResolverUtil.java`：理解 Module、依赖、Source Set 和路径映射。
5. `GradleProjectResolverExtension.java`、`CommonGradleProjectResolverExtension.java`：理解扩展链。
6. `GradleExecutionHelper.java`、`GradleInitScriptUtil.java`、`GradleWrapperHelper.java`：理解进程、连接、Wrapper 和 Init Script。
7. `GradleTaskManager.java`：理解任务执行与取消。
8. `service/modelAction/` 与 `service/syncAction/`：理解现代模型抓取和同步阶段扩展。
9. `model/`、`tooling-extension/`：理解 IDE 自定义 DTO 和 Gradle 侧模型生产。
10. `settings/`、`execution/`、`service/task/`：理解设置 UI、Run Configuration、测试和控制台。

推荐从调用关系而非文件名继续追踪：Extension Point 注册 → Manager → Resolver/TaskManager → Tooling API → DataNode → ProjectDataService → IDE Module/Library。

## 16. 对 ZeroStudio 当前架构的映射

本节基于 ZeroStudio 当前仓库的 `tooling/ARCHITECTURE.md`、`settings.gradle.kts` 和现有 Gradle Roadmap 进行对照。这里描述的是仓库文档/源码已经记录的当前结构，不表示已经完整复制 IDEA 的所有能力。

### 16.1 当前 ZeroStudio 已有的相似层

| IDEA 概念 | ZeroStudio 当前对应 | 说明 |
|---|---|---|
| Gradle External System Manager | 尚无完全等价的 IntelliJ Platform ExternalSystemManager | ZeroStudio 是 Android IDE，不直接运行 IntelliJ Platform External System 子系统 |
| Tooling API client/server | `tooling/api`、`tooling/impl` | 通过独立 JVM Tooling Server 执行 Tooling API |
| Gradle Project / Module Model | `tooling/model`、`tooling/builder-model-impl` | 远端项目模型和可传输 DTO |
| Progress / Task Events | `tooling/events` | Build、Task、配置、下载、Transform、Work Item 等事件类型 |
| IDE Workspace Model | `core/projects` | 将远端 `IProject` 转换为 Workspace、GradleProject、AndroidModule、JavaModule |
| Build UI / Service | `core/app` | Android Service、Tooling Server Runner 和 UI 入口 |
| Gradle Plugin / Init Script | `tooling/plugin`、`tooling/plugin-config` | 注入用户 Gradle 工程的插件逻辑 |
| Build System Roadmap | `docs/Development-Plan/gradle/GRADLE_TOOLING_API_AND_BUILD_SYSTEM_ROADMAP.md` | 规划模型、任务、依赖、诊断和构建体验 |

### 16.2 当前必须保留的执行路径差异

ZeroStudio 当前架构文档记录了两条任务执行路径：

- `BuildService.executeTasks(...)`：Android 端通过 `ProcessBuilder` 直接执行项目 `gradlew`。
- `BuildService.execute(ExecutionRequest)`：通过 JSON-RPC 调用独立 JVM 的 `ToolingApiServerImpl`，再使用 Tooling API。

另外，Tooling Server 端存在 `IToolingApiServer.executeTasks(...)`，它也走 Tooling API BuildLauncher，但不能据此声称 Android 端 `executeTasks(...)` 已经转发到该 RPC 方法。

这是当前架构的重要边界。后续应明确每种动作使用哪条路径，并逐步统一执行状态、输出、进度、取消、错误映射和历史记录。

### 16.3 推荐的能力演进顺序

**P0 — 先统一执行与状态语义**

- 统一 Build/Sync/Task/Test 的 Operation ID、状态机、输出通道和取消语义。
- 明确 CLI 与 Tooling API 的职责边界，避免同一动作走两套行为不同的执行器。
- 为每次执行保存 Gradle Wrapper、Gradle JVM、Gradle User Home、参数、环境配置摘要。
- 增加同一 Build 的并发调度与连接生命周期管理。

**P1 — 补齐 IDE Project Model**

- 建立稳定的 Project / Build / Included Build / Project Path / Source Set 模型。
- 依赖模型区分声明配置、解析结果、Artifact、Scope 和 Variant。
- 同步结果支持 Partial Success、Stale Snapshot、模型级错误。
- 为模型添加 Schema Version、Gradle Version、AGP Version 和来源标记。

**P2 — 自动同步与增量模型**

- 建立 Gradle 配置文件清单和文件变更到 Build Root 的映射。
- 对 Wrapper、Settings、Version Catalog、Gradle Properties、Build Logic 和 Included Build 变化触发同步。
- 防抖、合并、取消过期同步请求。
- 先使用全量同步保证正确性，再依据配置指纹引入安全的增量刷新。

**P3 — 任务、测试和诊断体验**

- 任务树按 Build / Project Path 分组。
- 结构化进度事件驱动 Build View。
- 支持 TestLauncher、测试树、失败定位和重试。
- 统一 Gradle Problem、Sync Issue、Task Failure 和环境错误。
- 提供 Build History、依赖视图和性能诊断。

**P4 — Source Set / Variant / Composite Build 完整性**

- 完善 Java/Kotlin Source Set。
- 完善 Android Variant、Artifact 和 Variant Dependencies。
- 正确表示 buildSrc、Included Build、Composite Build 和 Build Logic。
- 为大型工程提供分批模型加载与索引策略。

### 16.4 不建议照搬的部分

- 不要把 IntelliJ 的 `DataNode` API 直接复制进 Android app；应吸收其“外部模型与本地模型分离”的思想，使用 ZeroStudio 自己的稳定数据结构。
- 不要把 Gradle Task 直接当成 UI 控件对象长期持有；任务应使用可序列化 DTO 表示。
- 不要依赖 IDEA 未公开的内部实现或 AGP 私有类。
- 不要只通过解析 Gradle 文件模拟完整项目模型。
- 不要把 Gradle CLI、Tooling API、Init Script 和 Gradle Plugin 四种机制混成一个执行接口。
- 不要把 Gradle Configuration Cache、Build Cache、IDE 模型缓存当成同一缓存。
- 不要把 Build 失败、模型失败、同步失败和 IDE 索引失败压成同一种 Error。

## 17. 与已有 ZeroStudio Gradle 文档的关系

已有文档：

- [Tooling / Gradle / AGP Architecture](../../tooling/ARCHITECTURE.md)：描述 ZeroStudio 当前实现、进程边界、RPC、模型抓取和 Workspace 落地。
- [Gradle Tooling API and Build System Roadmap](../Development-Plan/gradle/GRADLE_TOOLING_API_AND_BUILD_SYSTEM_ROADMAP.md)：描述 ZeroStudio 未来构建系统能力规划。
- 本文：研究 IDEA/IntelliJ Platform 的外部系统抽象和 Gradle 集成源码，作为架构对照和技术依据。

维护原则：当前实现写在 Architecture；未来目标写在 Roadmap；外部项目研究写在 Research。不要把三者合并成一份难以维护的文档，也不要让同一项实现状态在多处出现相互矛盾的描述。

## 18. 参考资料与源码链接

### JetBrains / IntelliJ

1. [IntelliJ Community Source Repository](https://github.com/JetBrains/intellij-community)
2. [Gradle Plugin Source Directory](https://github.com/JetBrains/intellij-community/tree/master/plugins/gradle)
3. [GradleManager.java](https://github.com/JetBrains/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/GradleManager.java)
4. [GradleProjectResolver.java](https://github.com/JetBrains/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolver.java)
5. [GradleProjectResolverUtil.java](https://github.com/JetBrains/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/GradleProjectResolverUtil.java)
6. [CommonGradleProjectResolverExtension.java](https://github.com/JetBrains/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/project/CommonGradleProjectResolverExtension.java)
7. [GradleTaskManager.java](https://github.com/JetBrains/intellij-community/blob/master/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)
8. [External System Integration](https://plugins.jetbrains.com/docs/intellij/external-system-integration.html)
9. [Build Tools Importing Process](https://www.jetbrains.com/help/idea/importing-process.html)
10. [Gradle Projects](https://www.jetbrains.com/help/idea/work-with-gradle-projects.html)
11. [Gradle Settings](https://www.jetbrains.com/help/idea/gradle.html)

### Gradle

12. [Tooling API User Guide](https://docs.gradle.org/current/userguide/tooling_api.html)
13. [GradleConnector Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/GradleConnector.html)
14. [BuildAction Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/BuildAction.html)
15. [BuildController Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/BuildController.html)
16. [Gradle Build Lifecycle](https://docs.gradle.org/current/userguide/build_lifecycle.html)
17. [Gradle Daemon](https://docs.gradle.org/current/userguide/gradle_daemon.html)
18. [Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html)

---

## 19. 验证与后续源码审计清单

本文是架构级研究，不等于对 IDEA 全部 Gradle 源码完成逐文件审计。后续若要达到逐类、逐调用链的源码级复刻研究，建议继续完成：

- [ ] 固定 `intellij-community` 的具体 commit SHA，记录分支和版本。
- [ ] 从 Plugin Descriptor / plugin.xml 追踪 GradleManager 的 Extension 注册位置。
- [ ] 从 ExternalSystemProjectResolver 调用入口追踪 GradleProjectResolver 的完整生命周期。
- [ ] 逐段审计 GradleProjectResolver 的 BuildAction、ModelBuilder、Resolver Extension 和 DataNode 构造流程。
- [ ] 逐类审计 GradleTaskManager、GradleExecutionHelper 和 GradleInitScriptUtil。
- [ ] 追踪 Gradle Tooling Extension 在 Gradle 侧如何注册 ModelBuilder 和返回模型。
- [ ] 追踪 ProjectDataService 如何把 DataNode 写入 Module、Library、Content Root 和 Source Root。
- [ ] 对照 Gradle 7.x、8.x、9.x 的 API 能力与兼容分支。
- [ ] 对照 Gradle 9.4+ Resilient Sync 与旧版 Gradle 的部分失败处理。
- [ ] 对 Composite Build、buildSrc、Source Set、Android Variant、Kotlin DSL 和 Dependency Resolution 分别建立专项时序图。
- [ ] 将源码路径、类名和关键方法与固定 commit 的真实文件逐项核验。

只有完成这些检查后，才能把“源码级全量审计完成”作为研究结论。



## 20. 第二轮源码核验补充

第二轮基于 `msmt2018/intellij-community` 的实际文件进一步确认：当前同步不应被简化为单一 DataNode 导入链。除 `GradleProjectResolver` 生成 External System DataNode 兼容模型外，当前实现还包含 `GradleModelFetchAction`、`GradleModelControllerImpl`、`GradleSyncProjectConfigurator`、`GradleSyncContributor`、`GradleSyncExtension` 和 `WorkspaceModel.update` 构成的分阶段同步路径。详细调用链、类职责、时序图和 ZeroStudio 对照见 [Source Deep Dive](intellij-idea-gradle-integration-source-deep-dive.md)。

源码路径校正：`GradleExecutionHelper`、`GradleInitScriptUtil`、`GradleModelFetchActionRunner`、`GradleIdeaModelHolder` 在当前 master 对应 Kotlin 源文件（`.kt`），Tooling Extension 实现位于 `plugins/gradle/tooling-extension-impl`。


---

## 21. 后续专项研究入口

IDEA Gradle Integration 的后续专项审计已拆分为四篇独立文档：

- [Android Gradle Plugin Project Model](intellij-idea-agp-project-model.md)：AndroidProject、Variant、Artifact、Manifest、Resource、Build Type、Product Flavor 和依赖模型。
- [Kotlin Gradle Tooling Model](intellij-idea-kotlin-gradle-tooling-model.md)：KotlinCompilation、KMP、Source Set、依赖解析、KAPT、KSP。
- [Gradle Build / Test UX](intellij-idea-gradle-build-test-ux.md)：Build Event、Build View、Task Tree、Test Runner、诊断、错误导航和 Debug。
- [Workspace Model Internals](intellij-workspace-model-internals.md)：Entity Schema、SymbolicEntityId、EntitySource、replaceBySource、事务与 eventLog。

源码审计基线分别固定在 IntelliJ Community、Android Plugin 和 Google KSP commit，具体 SHA 见各专项文档。
