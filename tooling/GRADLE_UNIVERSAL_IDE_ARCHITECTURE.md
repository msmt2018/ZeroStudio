# ZeroStudio 通用 Gradle IDE：整体架构与重构设计

> **文档状态：目标架构 / 重构规范**
>
> **适用范围：** ZeroStudio Android IDE 对任意 Gradle Build 的发现、导入、配置、模型读取、脚本支持、依赖理解、构建、测试、运行和扩展。
>
> **设计定位：** 本文定义 ZeroStudio 从“以固定项目模型和 Android 构建为中心的 IDE”演进为“以 Gradle 为通用构建平台的 Android IDE”的目标架构。它是后续源码重构、模块拆分、API 设计和验收测试的统一依据，不代表文中规划的能力已经全部实现。
>
> **核心原则：** Gradle 负责构建语义；Gradle Tooling API 是 IDE 集成 Gradle 的主要官方接口；ZeroStudio 不重新实现 Gradle，不建立自定义远程对象代理协议，不要求项目先转换为某个固定项目类型才能构建。

---

## 目录

1. [愿景与产品定位](#1-愿景与产品定位)
2. [当前架构问题与重构动因](#2-当前架构问题与重构动因)
3. [核心架构原则与不可违反的约束](#3-核心架构原则与不可违反的约束)
4. [目标总体架构](#4-目标总体架构)
5. [第一层：Gradle Execution Integration](#5-第一层gradle-execution-integration)
6. [第二层：Gradle Workspace Integration](#6-第二层gradle-workspace-integration)
7. [第三层：Technology / Project Integrations](#7-第三层technology--project-integrations)
8. [Gradle Tooling API 的集成边界与运行时方案](#8-gradle-tooling-api-的集成边界与运行时方案)
9. [AGP / Android Integration 设计](#9-agp--android-integration-设计)
10. [Gradle Script Integration：Kotlin DSL 与 Groovy DSL](#10-gradle-script-integrationkotlin-dsl-与-groovy-dsl)
11. [项目导入、模型获取与增量同步](#11-项目导入模型获取与增量同步)
12. [依赖解析与 Dependency Model](#12-依赖解析与-dependency-model)
13. [Gradle Settings、JVM、Wrapper 与 Distribution](#13-gradle-settingsjvmwrapper-与-distribution)
14. [事件、输出、取消与任务生命周期](#14-事件输出取消与任务生命周期)
15. [目标源码模块结构](#15-目标源码模块结构)
16. [现有源码迁移映射](#16-现有源码迁移映射)
17. [性能、内存与按需初始化](#17-性能内存与按需初始化)
18. [兼容性、安全与故障隔离](#18-兼容性安全与故障隔离)
19. [实施阶段与迁移顺序](#19-实施阶段与迁移顺序)
20. [测试矩阵与验收标准](#20-测试矩阵与验收标准)
21. [架构决策记录](#21-架构决策记录)
22. [术语与官方资料](#22-术语与官方资料)

---

## 1. 愿景与产品定位

### 1.1 产品目标

ZeroStudio 的长期目标不是只支持 Android Gradle Plugin（AGP）项目的移动构建工具，而是一个运行在 Android 设备上的通用 Gradle IDE。

用户应当能够导入并操作任意可由目标 Gradle 版本配置的 Gradle Build。项目可以使用 Java、Kotlin、Android、Kotlin Multiplatform、Groovy、Scala、Spring Boot、Native 或自定义 Gradle Plugin，也可以是这些技术的混合工程。

ZeroStudio 应具备类似 IntelliJ IDEA / Android Studio 的 Gradle 集成能力：

- 发现并链接 Gradle Build。
- 识别 Wrapper、Gradle 版本、构建环境和 JVM。
- 导入多项目构建、Included Build 和 Composite Build。
- 获取项目层级、任务、依赖配置、依赖关系和构建环境。
- 执行任意 Gradle Task，不要求预先识别项目类型。
- 提供构建输出、进度、失败诊断和取消能力。
- 支持 Gradle Groovy DSL 与 Kotlin DSL。
- 将 Android、Kotlin、Java、KMP 等作为独立技术集成扩展。
- 允许未知或第三方 Gradle Plugin 的通用任务和构建能力继续工作。
- 允许 IDE 专属模型能力逐步增强，而不成为 Gradle 构建成功的前置条件。

### 1.2 两种能力必须分开

**构建执行能力**与**IDE 项目理解能力**是两个独立但协同的子系统。

构建执行的前提是 Gradle 能够配置目标 Build 并执行任务。它不应依赖 ZeroStudio 是否已经识别 Android Variant、Java Module 或任何内部项目模型。

IDE 项目理解则需要额外的模型读取、脚本语义、依赖展示、源代码根目录、运行配置、资源导航等能力。这些能力由 Workspace 和技术适配器提供。

例如，一个 ZeroStudio 尚未认识的自定义 Gradle Plugin 项目：

- 可以通过 Gradle Tooling API 查询环境、任务并执行构建。
- 可以展示通用 Gradle Build / Project / Task 信息。
- 可以运行插件注册的自定义 Task。
- 对插件专属的编辑器语义和 UI，允许暂时没有专用适配器。
- 不应因为没有 `ICustomProject` 或对应 DTO 而拒绝打开或构建。

### 1.3 产品能力边界

| 能力 | 所属系统 | 是否影响通用构建 |
|---|---|---|
| Gradle Wrapper / Distribution | Execution Integration | 是，执行环境的一部分 |
| Gradle JVM / Daemon | Execution Integration | 是，执行环境的一部分 |
| Task 查询与执行 | Execution Integration | 是，核心能力 |
| Build / Project / Task 通用模型 | Workspace Integration | 否，模型失败应降级 |
| Dependency Graph 展示 | Workspace / Dependency Integration | 否 |
| Kotlin DSL 补全 | Script Integration | 否 |
| Android Variant 展示 | Android Integration | 否 |
| Android Manifest / Resource 导航 | Android Integration | 否 |
| 第三方插件专属 UI | Technology Plugin | 否 |

---

## 2. 当前架构问题与重构动因

### 2.1 当前实现基线

当前仓库的 `tooling/ARCHITECTURE.md` 记录了以下实现链路：

```text
Editor / ProjectHandlerActivity
        |
        v
GradleBuildService（Android 进程）
        |
        v
ToolingServerRunner
        |
        +---- 启动独立 Java 进程
        |        java -jar tooling-api-all.jar
        |
        v
stdin / stdout 双向管道
        |
        v
LSP4J JSON-RPC + Gson
        |
        v
ToolingApiServerImpl（独立 JVM）
        |
        v
Gradle Tooling API Connector
        |
        v
Gradle Daemon / Target Build
```

当前工程模型路径还包含远程模型代理和多次转换：

```text
Gradle / AGP Tooling Models
        |
        v
Tooling JVM 内的 ProjectImpl / AndroidProjectImpl
        |
        v
JSON-RPC 远程代理 / Gson 序列化
        |
        v
Android 进程中的 IProject / IAndroidProject
        |
        v
core/projects WorkspaceModelBuilder
        |
        v
Workspace / GradleProject / AndroidModule / JavaModule
```

当前任务执行还存在两条路径：

1. Android 端 `BuildService.executeTasks(...)` 直接通过 `ProcessBuilder` 启动项目 `gradlew`。
2. Android 端 `BuildService.execute(ExecutionRequest)` 经 JSON-RPC 调用独立 JVM，再由 Tooling API 执行。

这两条路径的配置、生命周期和事件语义并不天然一致，必须在重构中统一。

### 2.2 当前架构带来的问题

| 问题 | 具体表现 | 目标改进 |
|---|---|---|
| 自定义 RPC 层 | LSP4J JSON-RPC、请求/通知、双向代理 | 取消业务 RPC 层 |
| 反射式序列化 | Gson、多态适配器、File 等自定义 Adapter | 不再序列化远程对象图 |
| 固定项目代理 | IProject、IAndroidProject 等远程接口 | 不以远程代理作为项目架构 |
| 多次模型复制 | Gradle/AGP Model → Proxy → DTO → Workspace | 直接消费 Tooling API 模型并在 IDE 本地按需投影 |
| AGP 模型耦合 | 固定 DTO 和 Default* Builder Model 实现 | 动态能力和版本适配 |
| 执行入口分裂 | ProcessBuilder Wrapper 与 Tooling API 两条路径 | 统一 Execution Service |
| 启动链路复杂 | 解压 JAR、启动 JVM、建立 RPC、初始化代理 | 以 ART 可行性验证为前提尽量简化 |
| IDE 与构建耦合 | 项目模型初始化与执行链路存在关联 | 构建执行独立于 Workspace |
| 维护负担 | AGP DTO、序列化 Adapter、代理接口持续维护 | 优先使用 Gradle 官方模型和插件扩展机制 |

## 3. 核心架构原则与不可违反的约束

### 3.1 总体原则

| 编号 | 约束 |
|---|---|
| G-01 | Gradle Execution 不依赖任何项目 DTO、Project Type 或 Workspace Model |
| G-02 | Gradle Tooling API 是 IDE 与 Gradle Build 集成的主要官方接口 |
| G-03 | ZeroStudio 不重新实现 Gradle Tooling API，不仿造 Gradle Daemon 协议 |
| G-04 | 不再以 LSP4J JSON-RPC + Gson 作为 Gradle 集成的核心业务架构 |
| G-05 | 不再使用 IProject / IAndroidProject 远程对象代理作为项目数据边界 |
| G-06 | Gradle/AGP 运行时对象不跨运行时边界直接传递 |
| G-07 | IDE 本地 Workspace 是本地索引与 UI 数据，不是远程代理模型 |
| G-08 | 项目模型、技术适配器和脚本语义失败不得直接阻断 Gradle 构建 |
| G-09 | Android / AGP 是扩展能力，不是通用 Gradle 核心的基础类型 |
| G-10 | Kotlin DSL / Groovy DSL 的脚本语义支持独立于 AGP DTO |
| G-11 | 所有构建入口统一使用 Gradle Execution Service 的会话和配置体系 |
| G-12 | Gradle JVM、IDE Runtime、Tooling Client Runtime、Java Toolchain 必须区分 |
| G-13 | 不把未验证的 ART 兼容性、JVM 启动能力或任意版本兼容性写成已实现能力 |
| G-14 | 能力按需发现、按需查询、增量更新；避免默认全量加载 |
| G-15 | 目标工程插件只通过 Gradle 官方扩展点或受控注入机制运行 |
| G-16 | UI 不直接依赖 Gradle Daemon、AGP 内部实现类或 Tooling API 内部状态 |

### 3.2 不代理模型的准确含义

本设计所说的“不代理任何模型”是指：

- 不把 Tooling JVM 中的对象包装成 `IProject`、`IAndroidProject` 远程接口。
- 不让 Android 端通过 RPC 代理方法访问远端对象。
- 不建立自定义序列化协议来复制任意 Gradle/AGP 对象图。
- 不让 UI 持有 Gradle Daemon 内部对象或 AGP 内部对象。
- 不把项目类型接口作为构建执行的必要条件。

这不意味着 IDE 完全不需要任何本地数据结构。IDE 仍然需要 Workspace、索引、编辑器和 UI 使用的本地数据；这些数据应是**按需读取、可增量更新、来源明确的本地投影**，不是远程对象代理，也不能反过来成为 Gradle 构建的前置条件。

---

## 4. 目标总体架构

### 4.1 三层架构

```text
                    ZeroStudio Android IDE
                              |
                 Editor / Project / Build UI
                              |
                 Gradle Integration Facade
                              |
        +---------------------+---------------------+
        |                     |                     |
        v                     v                     v
  Gradle Execution      Gradle Workspace      Gradle Script
    Integration           Integration          Integration
        |                     |                     |
        |             Local Workspace Model         |
        |                     |                     |
        +---------------------+---------------------+
                              |
                 Technology Integration Registry
                              |
          +-------------------+--------------------+
          |                   |                    |
          v                   v                    v
      Generic              Android               Kotlin
      Gradle                AGP                  / KGP
          |                   |                    |
          +-------------------+--------------------+
                              |
                    Gradle Tooling Integration
                              |
                 Tooling API Client / Backend
                              |
                    Gradle Daemon / Build JVM
                              |
             Target Build / Plugins / Tasks / Artifacts
```

逻辑层次：

1. **Gradle Execution Integration**：连接、配置、执行、取消和监听任意 Gradle Build。
2. **Gradle Workspace Integration**：把 Gradle 提供的模型按需组织为 IDE 本地可消费的通用 Workspace。
3. **Technology / Project Integrations**：Android、Java、Kotlin、KMP、Groovy、Scala、自定义插件等专属语义和功能。

Gradle Script Integration 是横向能力：它使用当前 Build 的 Gradle API、插件 Classpath、脚本访问器和类型信息，为 Groovy/Kotlin DSL 提供语义能力；它不应被塞进 AGP DTO 层。

### 4.2 依赖方向

- Execution Integration 不依赖 Workspace。
- Execution Integration 不依赖 Android、Kotlin 或 Java Adapter。
- Workspace 依赖通用 Gradle 模型读取能力，不依赖具体技术插件。
- Technology Adapter 可以向 Workspace 贡献实体、关系和能力。
- Script Integration 可以使用 Gradle 环境与插件 Classpath，但不依赖 Android Project DTO。
- UI 依赖 ZeroStudio 稳定的本地 API，不直接依赖 Gradle 内部实现。
- Gradle 构建本身由 Gradle/AGP/KGP 负责；IDE 模型获取只为 IDE 功能服务。

### 4.3 核心故障隔离

```text
Gradle Build Execution
        |
        +-- success / failure：由 Gradle 构建结果决定
        |
        +-- Workspace import：可独立失败或部分成功
        |
        +-- Android adapter：可独立失败或能力降级
        |
        +-- Kotlin/Groovy script support：可独立降级
        |
        +-- Indexing / UI projection：可独立延迟或重试
```

除非 ZeroStudio 注入到目标 Build 的插件、Init Script 或环境配置本身改变了构建行为，否则 IDE 模型查询失败不得被包装成 Gradle 构建失败。

---

## 5. 第一层：Gradle Execution Integration

### 5.1 职责

这是通用构建执行核心，面向任何 Gradle Build，不要求识别项目类型。

职责包括：

- Gradle Build 定位与连接。
- Gradle Wrapper 和 Distribution 解析。
- Gradle Client / Daemon JVM 配置。
- Gradle User Home 和环境变量。
- Gradle 参数、系统属性和项目属性。
- Task 查询、Task 执行、Build 执行。
- Test 执行和测试结果。
- 构建输出、进度事件、任务事件。
- 构建取消、连接关闭和进程状态。
- Composite Build / Included Build 连接上下文。
- 失败结果、异常和诊断信息。

### 5.2 统一内部 API

以下是 ZeroStudio 内部 Facade 的形态示意，不是 Gradle Tooling API 原始签名：

```kotlin
interface GradleIntegration {
    suspend fun connect(
        request: GradleConnectionRequest
    ): GradleConnection

    suspend fun inspectEnvironment(
        connection: GradleConnection
    ): GradleEnvironment

    suspend fun queryBuild(
        connection: GradleConnection,
        request: BuildQuery
    ): GradleBuildResult

    suspend fun queryTasks(
        connection: GradleConnection,
        request: TaskQuery
    ): TaskQueryResult

    suspend fun execute(
        connection: GradleConnection,
        request: GradleExecutionRequest
    ): GradleExecutionResult

    suspend fun executeTasks(
        connection: GradleConnection,
        tasks: List<String>,
        options: GradleExecutionOptions = GradleExecutionOptions()
    ): GradleExecutionResult

    suspend fun runTests(
        connection: GradleConnection,
        request: GradleTestRequest
    ): GradleTestResult

    suspend fun cancel(executionId: ExecutionId)

    fun events(connectionId: ConnectionId): Flow<GradleEvent>

    suspend fun close(connection: GradleConnection)
}
```

内部 API 的设计目标：

- 使用 Kotlin 类型表达 ZeroStudio 的调用语义。
- 事件优先使用 Kotlin Flow 等本地异步机制。
- 请求、结果和事件只表达必要的稳定值，不包装远端对象代理。
- Tooling API 原始类型只出现在底层实现模块，不泄漏给 UI。
- 不要求构建调用先获得 AndroidProject 或 JavaProject。
- 支持按需查询、取消、超时和连接生命周期管理。

### 5.3 统一执行入口

```text
Editor Build Button ---------+
Gradle Tool Window ----------+
Run Configuration -----------+
Test Runner -----------------+---- Gradle Execution Service
Terminal Gradle Command -----+               |
Build Automation ------------+               v
                                      Tooling API Backend
                                               |
                                               v
                                          Gradle Daemon
```

IDE 构建按钮、任务窗口、测试运行器和自动化任务必须共享：

- 同一 Wrapper / Distribution 解析规则。
- 同一 Gradle JVM 解析规则。
- 同一 Gradle User Home。
- 同一参数与环境配置体系。
- 同一执行会话、取消、输出和事件生命周期。
- 同一诊断结构和结果状态。

### 5.4 Tooling API 与 CLI 的关系

常规 Gradle 构建、任务执行、模型查询应优先使用 Tooling API。

真实终端模式可能要求保留任意 stdin、TTY、Shell 交互、终端控制序列或特殊命令行行为。这些需求可以由 CLI Backend 处理，但它必须属于同一个 Execution Service，并共享解析后的 Execution Plan、Wrapper/JVM/环境配置、输出流、取消和诊断生命周期。

不得保留两个互不相干的 BuildService：

- 一个只会 ProcessBuilder 启动 Wrapper；
- 一个只会 RPC 调用 Tooling API。

CLI Backend 是同一执行系统的可选后端，不是第二套 Gradle 产品架构。

### 5.5 构建请求不需要项目 DTO

以下操作必须在没有 Android Adapter、Java Adapter 或 Workspace Snapshot 的情况下工作：

- 查询 Gradle 版本和构建环境。
- 查询根项目和子项目。
- 查询任务。
- 执行 `help`、`tasks`、`projects`、`properties`。
- 执行 `build`、`test`、`check` 或插件注册的任意任务。
- 传入 Gradle 参数、系统属性和环境变量。
- 取消当前构建。
- 获取标准输出、标准错误、进度和失败原因。

### 5.6 Tooling API 能力映射

底层应优先使用官方 API 能力，而不是自行模拟：

| Gradle Tooling API 能力 | ZeroStudio 使用场景 |
|---|---|
| GradleConnector | 创建目标 Build 连接 |
| ProjectConnection | 管理连接生命周期和查询/执行入口 |
| BuildEnvironment | 读取 Gradle 版本、Java 等环境信息 |
| ModelBuilder | 获取官方或自定义模型 |
| BuildAction / BuildController | 组合模型查询和跨模型查询 |
| BuildLauncher | 执行 Build / Task |
| TestLauncher | 执行测试（目标版本/API 能力允许时） |
| BuildProgressListener | 构建进度与 Operation 事件 |
| CancellationTokenSource | 取消运行中的操作 |
| Gradle distribution / Wrapper 配置 | 选择目标 Gradle 发行版 |
| Composite Build 模型 | 处理 Included Build 和复合构建 |

实际可用模型和方法受 Tooling API 版本及目标 Gradle 版本约束，必须做运行时能力检测，不能假设所有版本均支持同一组模型。

---

## 6. 第二层：Gradle Workspace Integration

### 6.1 目标

`core/projects` 不应继续以固定 `IProject`、`IAndroidProject`、`IJavaProject` 项目类型作为核心模型边界。

也不能只是把这些接口改名为 `GradleProject`、`AndroidProject`、`JavaProject`，然后继续要求预先注册固定类型和 Builder。

目标是一个动态 Workspace：以实体、关系、能力、来源和增量修订表达项目结构。

### 6.2 通用实体

通用模型优先表达 Gradle 自身可识别的概念：

- Build
- Included Build
- Project
- Task
- Configuration
- Dependency
- Component
- Variant（通用组件变体概念，具体技术语义由 Adapter 扩展）
- Artifact
- Repository
- Plugin
- SourceSet / Source Root
- Language
- Platform
- Toolchain
- Build Logic
- Script
- Test Suite / Test Task

并非每个 Gradle 项目都提供上述所有实体。缺失时应明确标记 unavailable / unsupported，而不是伪造默认数据。

### 6.3 本地 Workspace 模型示意

```kotlin
data class WorkspaceSnapshot(
    val build: BuildIdentity,
    val revision: Long,
    val roots: List<WorkspaceEntityId>,
    val capabilities: Set<WorkspaceCapability>
)

data class WorkspaceEntity(
    val id: WorkspaceEntityId,
    val kind: String,
    val attributes: Map<String, WorkspaceValue>,
    val source: ModelSource,
    val revision: Long
)

data class WorkspaceRelation(
    val from: WorkspaceEntityId,
    val type: String,
    val to: WorkspaceEntityId
)

data class WorkspaceCapability(
    val id: String,
    val version: String?,
    val provider: String,
    val supportedFeatures: Set<String>,
    val availability: CapabilityAvailability
)
```

以上为架构示意。正式模型需要进一步定义类型安全的 Entity Schema、索引、持久化、增量更新、删除语义和数据版本迁移。

### 6.4 能力组合而非互斥项目类型

同一个 Gradle Project 可以同时拥有：

```text
Project: sample
  - Java capability
  - Kotlin capability
  - Android capability
  - KSP capability
  - Compose capability
  - Native capability
  - Custom Plugin capability
```

项目能力由实际 Build 环境和已应用插件动态发现。能力是可组合的，不能用一个互斥 ProjectType 代替。

### 6.5 Contributor 扩展机制

```kotlin
interface WorkspaceModelContributor {
    val id: String

    suspend fun supports(
        context: WorkspaceImportContext
    ): AdapterSupport

    suspend fun contribute(
        context: WorkspaceImportContext,
        writer: WorkspaceModelWriter
    ): ContributionResult
}

interface WorkspaceModelWriter {
    fun putEntity(entity: WorkspaceEntity)
    fun putRelation(relation: WorkspaceRelation)
    fun addCapability(capability: WorkspaceCapability)
    fun reportDiagnostic(diagnostic: WorkspaceDiagnostic)
}
```

Contributor 只能向本地 Workspace 贡献数据，不能决定 Gradle 是否允许执行任务。

### 6.6 模型来源与可信度

每项模型数据都应记录来源，例如：

- Gradle 标准 Tooling Model。
- Gradle 自定义 Tooling Model。
- Android Adapter。
- Kotlin Adapter。
- Script Classpath / Type Information。
- 文件系统静态发现（仅作为辅助信息）。
- 用户配置或手工覆盖。

当来源之间存在冲突时，必须保留来源信息和解析策略。静态扫描脚本不能覆盖 Gradle 实际配置后的解析结果。

### 6.7 Workspace 增量与按需读取

不要求首次导入就获取所有实体。

建议采用：

1. 首次轻量导入：Build、Project 层级、环境、基本 Task 能力。
2. 打开依赖窗口时：按需读取 Configuration 和 Dependency Graph。
3. 打开 Android 模块时：加载 Android 能力、Variant 和 SourceSet。
4. 打开脚本时：加载该脚本的 Classpath 和符号。
5. 打开资源/Manifest 功能时：加载相关资源与 Artifact 信息。
6. 文件变更或 Build 配置变化后：按影响范围重新查询和更新。

---

## 7. 第三层：Technology / Project Integrations

### 7.1 适配器职责

技术适配器负责解释某种 Gradle 插件生态，并将其语义贡献给 Workspace、Script Integration、Run Configuration、UI 和索引。

适配器不负责：

- 启动或管理 Gradle Daemon。
- 重新实现 Gradle 任务执行。
- 维护独立的项目构建引擎。
- 要求通用构建层识别它的 DTO。
- 因自身不支持某个版本而阻止通用 Gradle 构建。

### 7.2 首批技术适配器

| Adapter | 主要语义 |
|---|---|
| Generic Gradle | Build / Project / Task / Configuration / Dependency |
| Java | Java SourceSet、编译输出、Test、Toolchain |
| Kotlin | Kotlin Plugin、Kotlin SourceSet、Compiler、KAPT、KSP |
| Android / AGP | Android Variant、Manifest、Resources、APK/AAB、Android Test |
| Kotlin Multiplatform | Targets、Source Sets、Hierarchy、Framework |
| Groovy | Groovy SourceSet、Groovy DSL |
| Scala | Scala SourceSet、Compiler / Test |
| Native | C/C++、CMake、NDK、Native Target |
| Spring Boot | Boot Plugin、运行任务、可执行 Artifact |
| Custom Plugin | 自定义能力、模型和任务展示 |

### 7.3 适配器发现

适配器可通过以下信息判断支持情况：

- Gradle Build Environment。
- 应用插件 ID。
- 插件版本（可获取时）。
- 标准模型是否可用。
- 自定义 Tooling Model 是否可用。
- 目标 Build 中实际存在的能力。

适配器应返回能力矩阵，而不是只有简单的 true/false。

---

## 8. Gradle Tooling API 的集成边界与运行时方案

### 8.1 必须保留的进程边界

移除自定义 JSON-RPC 并不等于 Gradle Daemon 可以变成 Android Service 内的普通对象。

需要区分：

- ZeroStudio Android App / ART Runtime。
- Tooling API Client Runtime。
- Gradle Daemon / Build JVM。
- 目标 Build 中的插件和任务运行环境。

Gradle Daemon 仍是独立的构建进程。构建插件、AGP、KGP 和目标项目的构建逻辑由目标 Gradle 环境加载和执行。

### 8.2 目标：Tooling API Client 尽量直接集成 APK

期望架构是：

```text
ZeroStudio Android Service
        |
        v
ZeroStudio Gradle Integration
        |
        v
Gradle Tooling API Client
        |
        v
Gradle Daemon / Build JVM
```

即将 Tooling API 作为 Android 侧 Gradle Integration 的直接依赖进行可行性验证，尽量避免独立 `tooling-api-all.jar`、独立业务 JVM Worker 和自定义 IPC 模型层。

但**字节码可以 DEX 化，不代表 Tooling API Client 的完整运行时行为一定兼容 Android ART**。官方 Tooling API 对 Java 客户端的支持，也不能直接推导出 Android ART 是受支持的客户端环境。

因此，最终是否能将 Tooling API Client 直接运行在 APK DEX 中，必须通过独立 PoC 决定。

### 8.3 ART Feasibility PoC

必须验证：

1. Tooling API 及完整传递依赖能否构建、转换和打包。
2. Android ART 能否加载依赖并完成类初始化。
3. `GradleConnector` 能否正常创建连接。
4. 文件系统、权限、路径、锁、临时目录和 Wrapper 下载能否工作。
5. 能否启动、发现、连接和管理 Gradle Daemon。
6. Tooling Client 与 Daemon 的通信机制是否依赖 ART 不支持的行为。
7. Gradle Client JVM 与 Daemon JVM 的版本组合是否可用。
8. 多个 Gradle Distribution 是否能并存和切换。
9. Build Cancellation、Progress Listener、Model Fetch 是否正常。
10. Android 不同 API Level、ABI 和设备厂商环境的行为。
11. 进程被系统回收、Service 重启、应用进入后台后的恢复行为。
12. 内存、CPU、启动耗时和持续构建稳定性。

PoC 至少覆盖一个简单 Java Gradle 项目、一个 Kotlin DSL 项目和一个 Android Gradle 项目；并覆盖至少两个不同 Gradle Distribution 版本。

### 8.4 运行时决策

| 验证结果 | 方案 |
|---|---|
| ART 可稳定承载完整 Tooling API Client | 优先采用 APK 内直接集成 |
| ART 只能运行部分依赖或存在不可绕过限制 | 评估最薄 JVM Client Backend |
| ART 无法稳定运行 Tooling API Client | 使用最小 JVM 执行后端作为兼容方案 |

如果不得不保留 JVM Worker，它只能承担 Tooling API Client 的运行时职责：

- 创建 GradleConnector / ProjectConnection。
- 调用官方 Tooling API。
- 将必要的稳定值结果返回调用方。
- 传递构建输出、进度和取消状态。

它不应再承担：

- IProject / IAndroidProject 远程代理。
- Gson / LSP4J JSON-RPC 业务模型传输。
- 大型 Workspace 构建和缓存。
- AGP DTO 的二次复制。
- IDE 项目对象生命周期。
- UI 和索引模型管理。

不得在 ART PoC 之前把“已取消独立 Worker”写成已完成事实，也不得因为 PoC 暂时失败就恢复原有大型 RPC 架构。

### 8.5 Tooling API 版本与依赖策略

- 以官方 Tooling API 为集成基础，不复制其 API。
- 评估 Tooling API Client 版本与目标 Gradle Distribution 的兼容关系。
- 连接时使用目标工程 Wrapper 或用户选择的 Distribution。
- 不将某一个 AGP 版本的实现依赖绑定为通用 Tooling Core 依赖。
- 版本不兼容时返回明确诊断，不静默降级为不正确的模型。
- 对可选 API 和模型使用能力检测，避免无条件调用新版本才有的接口。

---

## 9. AGP / Android Integration 设计

### 9.1 Android 是技术适配能力，不是通用项目类型

Android Adapter 需要逐步覆盖：

- Android Application / Library / Dynamic Feature。
- Android Manifest。
- Build Types。
- Product Flavors。
- Variants。
- Compile SDK / Min SDK / Target SDK。
- Android Source Sets。
- Java / Kotlin Source Roots。
- Resource Sets 与资源索引。
- Build Features。
- APK / AAB。
- Android Dependencies。
- Android Artifacts。
- Signing Config（遵循敏感信息边界）。
- Android Unit Test / Instrumentation Test。
- Compose。
- R8 / ProGuard。
- NDK / CMake / Native Build。
- 安装、运行配置和设备部署。

### 9.2 区分 AGP 相关 API

| API / Artifact | 定位 | 目标使用方式 |
|---|---|---|
| `com.android.tools.build:gradle-api` | AGP 公开扩展 API | 目标 Build 中的扩展插件编译 API |
| `builder-model` | Android 构建模型接口 | 仅在确实需要的模型适配中使用 |
| `builder` | AGP 构建实现和内部实现 | 不作为 APK 核心默认依赖 |
| Gradle Tooling Model | IDE 查询目标 Build 模型的机制 | Android 模型主要通道 |
| `AndroidComponentsExtension` | AGP Variant / Artifact 等公开扩展点 | 目标 Build 中的 Android 扩展 |
| `ToolingModelBuilder` | Gradle 自定义模型提供机制 | 按需扩展 IDE 查询能力 |

不要因为需要读取 Android 项目信息，就把完整 AGP `builder` 和多版本实现类全部打进 APK。这样会把 DTO 维护问题转换为依赖冲突、APK 体积和内部 API 兼容问题。

### 9.3 双通道模型

**通道 A：Tooling Model 查询**

用于读取目标 Build 已经提供的模型：

- Android Project / Module 信息。
- Variant。
- SourceSet。
- Dependencies。
- Artifacts。
- Build Features。
- 可用的 SDK / Build 配置。
- Android 测试与任务信息。

应按需读取，避免默认抓取所有 Variant 的大型对象图。

**通道 B：目标 Build 中的 AGP 扩展**

在确有必要时，通过目标 Build 的 Gradle 插件扩展：

- 使用 AGP 公开 API。
- 使用 Android Components / Variant / Artifacts API。
- 注册 ZeroStudio 自定义 Tooling Model Builder。
- 提供标准 Tooling Model 没有暴露的必要 Android 专属数据。
- 对版本和能力进行检测。

目标 Build 插件必须由目标 Gradle 插件 Classpath、受控 Init Script、Settings Plugin 或其他明确的 Gradle 注入机制加载。编译进 APK 的类不会自动成为目标 Gradle Daemon 中的插件。

### 9.4 自定义 Tooling Model

可以设计稳定、只读、版本化的 Android Tooling Model，例如：

```kotlin
interface ZeroStudioAndroidModel {
    val schemaVersion: Int
    val agpVersion: String?
    val capabilities: Set<String>
    val variants: List<AndroidVariantModel>
    val sourceSets: List<AndroidSourceSetModel>
}

interface AndroidVariantModel {
    val name: String
    val buildType: String?
    val productFlavors: List<String>
    val applicationId: String?
}
```

这只是模型形态示意。实际 Tooling Model 必须遵循 Gradle Tooling Model 的类型、类加载和兼容规则。它不是把任意 AGP 对象序列化，也不是远程对象代理。

### 9.5 能力检测与版本兼容

不要假定所有 AGP 版本都提供相同字段或 API。

建议每次 Android Integration 返回能力清单：

| 能力 | 检测结果 |
|---|---|
| Android Project Detection | Available / Unavailable |
| Build Types | Available / Unavailable |
| Product Flavors | Available / Unavailable |
| Variants | Available / Unavailable |
| SourceSets | Available / Unavailable |
| Manifest | Available / Unavailable |
| APK / AAB Artifacts | Available / Unavailable |
| Android Dependencies | Available / Unavailable |
| Android Tests | Available / Unavailable |
| Signing Metadata | Available / Restricted / Unavailable |
| Native Build | Available / Unavailable |

新 AGP 版本新增能力时，可以先通过通用 Gradle 构建继续工作，再逐步增强 Adapter。不能因某个新字段尚未适配就让整个项目同步失败。

### 9.6 APK 内置与插件分发边界

| 位置 | 职责 |
|---|---|
| APK 内置 Android Adapter API | 稳定接口、能力发现、Workspace Contributor、UI 模型 |
| APK 内置兼容层 | 必要的模型适配、版本检测、能力映射 |
| 可选插件包 | 高级 AGP 扩展、额外模型、特定版本兼容能力 |
| 目标 Gradle Build | 真正运行的 AGP 插件、Tooling Model Builder 和构建任务 |

APK 内置适配器不应直接引用目标 Daemon 中的 AGP 实现对象。

---

## 10. Gradle Script Integration：Kotlin DSL 与 Groovy DSL

### 10.1 独立的脚本集成系统

Kotlin DSL / Groovy DSL 的语法、类型、ClassPath 和补全，不应依赖 AndroidProject DTO。

建议建立独立 Gradle Script Integration：

```text
Gradle Script Integration
  |
  +-- Script Detection
  |     +-- build.gradle
  |     +-- build.gradle.kts
  |     +-- settings.gradle
  |     +-- settings.gradle.kts
  |     +-- init.gradle
  |     +-- init.gradle.kts
  |
  +-- Script Classpath Resolver
  +-- Gradle API Symbols
  +-- Plugin DSL Symbols
  +-- Kotlin DSL Type-Safe Accessors
  +-- Kotlin DSL Compiler Integration
  +-- Groovy DSL Integration
  +-- Script Diagnostics
  +-- Completion
  +-- Navigation
  +-- Refactoring
```

### 10.2 Kotlin DSL 语义来源

Kotlin DSL 脚本由 Gradle 自身编译和执行。脚本的有效类型上下文来自：

- 当前 Gradle 版本提供的 Gradle API。
- `plugins {}` 应用的插件 API。
- Buildscript / Plugin Classpath。
- Kotlin DSL 生成的 Type-Safe Accessors。
- Settings、Project、Init Script 等不同脚本上下文。
- 目标 Build 实际解析后的脚本依赖和类型信息。

ZeroStudio 不应通过硬编码 AGP DSL 字段表来模拟完整 Kotlin DSL 语义。

### 10.3 新 AGP DSL 语法兼容

当新 AGP 版本增加 DSL 属性或扩展时：

1. Gradle 负责解析和编译目标脚本。
2. Script Integration 尽量从目标 Build 的实际 Classpath 和符号信息获得新 API。
3. 编辑器根据实际类型信息提供补全、导航和诊断。
4. Android Adapter 可以逐步增加 UI 专属语义。
5. 即使 Android Adapter 尚未认识新字段，Gradle 自身仍可执行构建。

### 10.4 语义支持分级

| 等级 | 能力 |
|---|---|
| L0 | 文件识别、基础语法高亮 |
| L1 | 语法解析、括号/结构诊断 |
| L2 | Gradle API 和插件 Classpath |
| L3 | 类型解析、成员补全、导航 |
| L4 | DSL 语义诊断、重命名和安全重构 |

不能把“语法高亮”描述成“完整 Kotlin DSL 支持”。完整语义支持需要目标 Gradle/插件 Classpath 和模型导入配合。

---

## 11. 项目导入、模型获取与增量同步

### 11.1 导入流程

```text
User selects project directory
        |
        v
Gradle Build Discovery
        |
        +-- settings.gradle(.kts)
        +-- gradlew / wrapper properties
        +-- build.gradle(.kts)
        +-- included builds
        |
        v
Resolve Gradle Settings / Distribution / JVM
        |
        v
Create Tooling API connection
        |
        v
Inspect Build Environment
        |
        v
Fetch generic Gradle models
        |
        +-- Build / Project hierarchy
        +-- Tasks / Build Invocations
        +-- Available dependencies / configurations
        |
        v
Create / update local Workspace
        |
        v
Detect Technology Capabilities
        |
        +-- Android Adapter
        +-- Kotlin Adapter
        +-- Java Adapter
        +-- Other adapters
        |
        v
Load optional models on demand
        |
        v
Editor / Indexing / Build UI
```

### 11.2 通用导入优先

任何 Gradle 项目都先尝试通用导入：

- Build Root。
- Gradle Version / Build Environment。
- Project hierarchy。
- Included Build（可用时）。
- Task / Build Invocation。
- 通用模型和诊断。

然后才加载 Android、Kotlin、Java 等专属能力。

### 11.3 部分成功

大型多项目 Build 中，某个模型或某个子项目查询失败，不应自动导致所有项目模型丢失。

需要区分：

- Build Connection Failure。
- Gradle Configuration Failure。
- Generic Model Fetch Failure。
- Single Project Model Failure。
- Adapter Failure。
- Script Classpath Failure。
- Indexing Failure。

每一类错误应有独立状态、重试入口和降级策略。

### 11.4 增量同步

- 记录 Build Identity 和 Workspace Revision。
- 仅更新变化的实体与关系。
- 区分文件变化、Gradle 配置变化、插件变化和环境变化。
- 对昂贵模型按需查询。
- 对无效缓存设置明确失效条件。
- 不将一次导入结果永久视为当前真实构建状态。

---

## 12. 依赖解析与 Dependency Model

### 12.1 依赖信息来自 Gradle

ZeroStudio 不自行实现 Gradle 依赖冲突解决、Variant 匹配或仓库解析算法。依赖模型必须尽量基于 Gradle 实际解析结果。

核心概念：

- Configuration。
- Dependency。
- Component。
- Repository。
- Variant Attributes。
- Artifact。
- Dependency Graph。
- Version Catalog。
- Dependency Locking。
- Dependency Verification。

### 12.2 图解析与制品解析

需要区分：

1. **Graph Resolution**：解析组件、版本约束、冲突、Variant 匹配和依赖关系。
2. **Artifact Resolution**：下载或定位最终选中组件的实际制品。

不能把“依赖图已解析”误报为“所有 Artifact 已下载”。

### 12.3 动态 Configuration

不能只硬编码 `implementation`、`api`、`runtimeOnly`、`testImplementation` 等常见名称。Gradle 插件可以创建任意 Configuration。

应从 Gradle 实际模型或受控查询中发现 Configuration，并尽可能识别其声明、解析和消费角色。

### 12.4 Dependency UI

第一阶段只读展示：

- Configuration 列表。
- Dependency Tree。
- Selected Component / Version / Variant。
- Artifact。
- Repository 来源。
- Unresolved Dependency。
- Version Conflict。
- Dependency Insight。
- 解析错误和失败原因。

后续再支持声明编辑、版本升级、Locking 和 Verification 管理。

---

## 13. Gradle Settings、JVM、Wrapper 与 Distribution

### 13.1 设置作用域

| 作用域 | 内容 |
|---|---|
| IDE Global | 默认 Gradle JVM、默认 User Home、下载策略、代理 |
| Linked Build | 当前 Build 的 Distribution、JVM、User Home、导入策略 |
| Project Local | 设备路径、私有环境变量、本机覆盖 |
| Gradle Project | Wrapper、Gradle Properties、Toolchain、Repositories |
| Execution Session | 本次任务参数、环境、JVM 参数、取消令牌 |

### 13.2 JVM 必须分开管理

| JVM 概念 | 用途 |
|---|---|
| IDE Runtime | 运行 ZeroStudio |
| Tooling API Client Runtime | 运行 Tooling API 客户端（ART PoC 成功时可为 Android Runtime） |
| Gradle Daemon JVM | 运行 Gradle Build、配置阶段和插件 |
| Project SDK | IDE 项目代码模型和语言级别 |
| Module SDK | 模块级代码模型 |
| Java Toolchain | Gradle 编译/测试任务要求的工具链 |

不能把上述概念合并成一个 JDK 配置。

### 13.3 Wrapper 优先

默认使用项目 `gradle/wrapper/gradle-wrapper.properties` 指定的 Gradle Distribution。

解析并展示：

- `distributionUrl`
- `distributionSha256Sum`
- `distributionBase`
- `distributionPath`
- `zipStoreBase`
- `zipStorePath`

如 IDE 提供 Distribution 预下载、缓存或本地安装管理，必须与 Wrapper 行为兼容，支持校验、取消、并发锁和失败恢复。

### 13.4 Gradle User Home

管理：

- `caches/`
- `daemon/`
- `init.d/`
- `jdks/`
- `wrapper/dists/`
- `gradle.properties`

必须区分 `GRADLE_USER_HOME`、可选 `GRADLE_HOME`、Project Root 和 Project-local cache。

### 13.5 兼容性解析

不应使用单一静态表格宣称任意 Gradle / AGP / JDK 组合都兼容。应结合：

- 目标 Gradle Distribution。
- Tooling API Client 能力。
- Daemon JVM 要求。
- AGP 兼容要求。
- KGP / 其他插件要求。
- Java Toolchain。
- Android 设备运行环境限制。

最终执行结果和 Gradle 自身诊断是权威来源。

---

## 14. 事件、输出、取消与任务生命周期

### 14.1 统一事件模型

Android 本地调用层可使用 Kotlin Flow 等机制向 UI 提供事件。事件应覆盖：

- Connection Started / Ready / Closed。
- Build Started / Finished。
- Task Started / Progress / Finished。
- Test Started / Finished。
- Dependency Resolution。
- Download / Transform（目标版本提供时）。
- Standard Output / Standard Error。
- Diagnostic / Failure。
- Cancellation Requested / Confirmed。

### 14.2 事件边界

事件是本地应用层状态，不应重新演变为大型远程对象代理。

如果 Tooling API Client 必须运行在独立 JVM Worker 中，才需要定义极薄的稳定事件和值传输边界；不得将整个 Workspace、Project、AGP 对象图通过事件管道搬运。

### 14.3 生命周期

每个 Execution Session 应具有：

- 唯一 Session ID。
- Build Identity。
- Execution Plan 快照。
- 开始时间和结束时间。
- 任务列表和参数。
- 当前状态。
- 事件流。
- 取消状态。
- 结果与诊断。

连接关闭、Activity 重建和应用后台化不得导致状态混乱。UI 可以重新订阅会话事件或读取最近会话快照。

---

## 15. 目标源码模块结构

以下是目标职责结构，不要求每个目录立即成为独立 Gradle Module。拆分应依据当前依赖图、编译边界和 APK 体积决定。

```text
ZeroStudio/
|
+-- core/
|   +-- projects/
|       +-- workspace/
|       +-- entities/
|       +-- relations/
|       +-- capabilities/
|       +-- indexing/
|       +-- incremental/
|       +-- persistence/
|
+-- tooling/
|   |
|   +-- gradle-api/
|   |   +-- connection/
|   |   +-- execution/
|   |   +-- models/
|   |   +-- events/
|   |   +-- settings/
|   |   +-- diagnostics/
|   |
|   +-- gradle-impl/
|   |   +-- tooling-api/
|   |   +-- connector/
|   |   +-- model-fetch/
|   |   +-- build-execution/
|   |   +-- progress/
|   |   +-- cancellation/
|   |
|   +-- gradle-runtime/
|   |   +-- android-art-backend/
|   |   +-- jvm-client-backend/
|   |   +-- cli-backend/
|   |
|   +-- gradle-script/
|   |   +-- detection/
|   |   +-- classpath/
|   |   +-- kotlin-dsl/
|   |   +-- groovy-dsl/
|   |   +-- symbols/
|   |   +-- diagnostics/
|   |
|   +-- adapters/
|       +-- generic/
|       +-- java/
|       +-- kotlin/
|       +-- android/
|       |   +-- api/
|       |   +-- detector/
|       |   +-- tooling-model/
|       |   +-- variants/
|       |   +-- artifacts/
|       |   +-- dependencies/
|       |   +-- manifest/
|       |   +-- resources/
|       |   +-- compatibility/
|       +-- kotlin-multiplatform/
|       +-- groovy/
|       +-- scala/
|       +-- native/
|       +-- extensions/
|
+-- plugins/
|   +-- gradle-adapter-api/
|   +-- android-gradle-extension/
|   +-- kotlin-gradle-extension/
|   +-- third-party/
|
+-- terminal/
    +-- gradle/
    +-- process/
    +-- output/
```

### 15.1 模块边界要求

- `gradle-api`：ZeroStudio 内部稳定 API，不暴露 Tooling API 内部实现。
- `gradle-impl`：官方 Tooling API 的具体调用。
- `gradle-runtime`：ART / JVM / CLI 后端的运行时适配。
- `gradle-script`：脚本 Classpath、DSL 语义和诊断。
- `adapters/generic`：通用 Gradle Workspace Contributor。
- `adapters/android`：Android 专属语义，不反向依赖通用执行核心。
- `core/projects`：本地 Workspace、实体关系、索引和持久化。
- `plugins`：可选的 IDE 适配器与目标 Build 插件工件，二者要区分部署位置。

---

## 16. 现有源码迁移映射

本节以仓库当前 `tooling/ARCHITECTURE.md` 记录的源码职责为迁移起点。实际修改前仍需以当前源码和 Gradle 依赖图逐文件核验。

| 当前模块 / 类 | 当前职责 | 目标处理方向 |
|---|---|---|
| `tooling/api` | RPC 接口、请求参数、Launcher、Gson | 拆分稳定 Gradle Facade；删除 RPC/序列化职责 |
| `tooling/model` | IProject / IAndroidProject 等模型契约 | 逐步移除远程代理契约；迁移为本地 Workspace 数据或按需模型查询 |
| `tooling/events` | Gradle 操作与进度事件 | 保留必要事件语义，改为本地事件 API |
| `tooling/impl` | JVM Server、Tooling API Connector、模型构建 | 保留 Tooling API 实现职责；移除 RPC Server / 代理 / Gson 业务层 |
| `tooling/builder-model-impl` | AGP Builder Model Default* 实现 | 逐项确认调用者；不再作为通用核心模型复制层 |
| `tooling/plugin` | 注入用户工程的 Gradle 插件 | 评估并保留确实需要的目标 Build 扩展；限制注入范围 |
| `tooling/plugin-config` | 插件共享配置 | 按目标插件实际需求保留或合并 |
| `core/projects` | 远端 IProject 转 Workspace / Module | 重构为通用 Workspace + 动态 Contributor |
| `GradleBuildService` | Android Service、构建入口和 Tooling API Client | 成为统一 Gradle Execution Service 宿主 |
| `ToolingServerRunner` | 启动独立 JVM、建立 RPC | ART 成功后删除；否则缩减为最薄 JVM Client Backend |
| `ToolingApiLauncher` | JSON-RPC / Gson Launcher | 删除 |
| `ToolingApiServerImpl` | RPC Server 和 Tooling API 业务执行 | 拆出纯 Tooling API Backend，删除 Server/RPC 职责 |
| `AndroidProjectModelBuilder` | 抓取 AGP 模型并转换自定义项目模型 | 拆分为 Android 能力查询和 Workspace Contributor |
| `ProjectImpl / AndroidProjectImpl` | 远程项目代理实现 | 删除代理职责 |
| `WorkspaceModelBuilder` | IProject 转本地项目模型 | 重构为基于通用模型和 Contributor 的本地 Workspace 构建 |

### 16.1 删除前的调用点审计

不得仅凭类名直接删除模块。每个旧类必须完成：

1. 全仓库引用搜索。
2. Gradle 依赖声明搜索。
3. Android Service / Activity / ViewModel 调用点搜索。
4. 事件订阅和 Lookup 注册点搜索。
5. 单元测试和集成测试搜索。
6. 资源、Manifest、Build Logic、Assets 打包任务搜索。
7. 替代 API 实现和测试通过后再删除。

### 16.2 迁移期间的兼容策略

可以短期保留旧接口作为内部迁移适配层，但必须：

- 标记 Deprecated / Migration Only。
- 禁止新功能继续依赖旧代理。
- 不再增加新的 Gson Adapter 或 DTO。
- 迁移一个功能域后删除对应代理和转换代码。
- 不允许兼容层成为长期双架构。

---

## 17. 性能、内存与按需初始化

### 17.1 不预设内存归因

现有 Editor Activity 的高内存现象不能未经测量就全部归因于 JSON-RPC/Gson。需要分别测量：

- Android App Java Heap。
- Android App Native Heap。
- Android App PSS。
- Tooling Client / Worker 进程内存（若存在）。
- Gradle Daemon 进程内存。
- Editor、LSP、索引、资源缓存。
- Workspace 和依赖图缓存。
- JSON / DTO 临时分配（旧实现基线）。

### 17.2 延迟初始化

打开 Editor Activity 不应自动启动完整 Gradle Runtime。

建议：

- 打开文件：仅初始化编辑器所需组件。
- 打开项目：轻量发现 Build，不立即执行完整同步。
- 请求 Gradle Project View：连接 Tooling API 并查询通用模型。
- 打开 Dependencies：再查询依赖图。
- 打开 Android Variant UI：再查询 Android 模型。
- 执行 Build：按 Execution Plan 创建会话。
- 关闭项目：释放连接、取消无用查询、回收可释放缓存。

### 17.3 性能测试阶段

| 阶段 | 指标 |
|---|---|
| Application 启动 | 基础 PSS / Heap / 首屏耗时 |
| Editor Activity | 首屏耗时和额外内存 |
| 打开普通文件 | 编辑器内存增量 |
| 打开 Gradle 项目 | Build Discovery 耗时 |
| 首次通用导入 | 模型耗时、峰值内存、分配速率 |
| 第二次导入 | 缓存命中、增量同步耗时 |
| Dependency Graph | 图规模、耗时、内存 |
| Android Adapter | 额外耗时与内存 |
| Build | App / Client / Daemon 各自峰值 |
| 关闭项目 | 可释放内存和残留连接 |

### 17.4 对照基准

至少对照：

- A：当前 JSON-RPC + Gson + 独立 Tooling JAR。
- B：目标直接 Tooling API Client（ART PoC 成功时）。
- C：最薄 JVM Client Backend（仅作为 ART 失败或兼容后端）。
- D：CLI Backend（仅用于终端语义对照）。

---

## 18. 兼容性、安全与故障隔离

### 18.1 任意项目不等于任意环境保证成功

ZeroStudio 的目标是通用 Gradle 集成，而不是承诺所有插件、Gradle、AGP、JDK 和 Android 设备组合都可运行。

以下情况必须给出可诊断结果：

- Gradle Distribution 不兼容。
- Daemon JVM 不满足要求。
- 插件依赖下载失败。
- 构建脚本配置失败。
- 自定义插件需要缺失的环境。
- Tooling API 目标版本不支持某个模型。
- Android Adapter 不支持某个 AGP 能力。
- Script Classpath 解析失败。
- ART / 设备环境限制。

### 18.2 插件注入安全

目标 Build 插件和 Init Script 可以影响目标构建行为，必须：

- 明确显示注入来源、用途和作用范围。
- 允许用户查看和关闭可选注入。
- 不静默修改用户构建脚本。
- 不默认上传项目文件或构建信息。
- 不把 Signing 密钥、仓库密码、Token 输出到日志。
- 对模型查询插件失败和构建执行失败分别报告。

### 18.3 文件与路径安全

Wrapper Distribution、Gradle User Home、Artifact 和临时文件处理应防止：

- 路径穿越。
- 不可信压缩包解压逃逸。
- 符号链接越权。
- 未校验的 Distribution 执行。
- 凭据写入日志。
- 并发清理正在使用的文件。
- 不受控的临时文件增长。

### 18.4 故障隔离表

| 故障 | 应有行为 |
|---|---|
| Android Adapter 不可用 | 通用 Gradle 项目仍可打开和构建 |
| Kotlin Adapter 不可用 | 通用任务执行继续工作 |
| Workspace 模型查询失败 | 显示模型诊断，可重试；不伪装成 Build Failure |
| Dependency Graph 查询失败 | 依赖 UI 降级；不阻断 Build |
| Script Classpath 失败 | 降级补全和诊断；不阻断 Gradle 自身执行 |
| Tooling API 连接失败 | 执行层报告连接错误 |
| Gradle Configuration 失败 | Gradle Build Failure |
| Task 执行失败 | 返回 Gradle 真实任务失败 |
| 取消操作 | 通过 Tooling API 取消并结束会话 |
| 可选模型插件失败 | 只影响对应模型能力，除非插件本身破坏 Build |

---

## 19. 实施阶段与迁移顺序

### Phase 0：源码与依赖盘点

- 核验 `tooling/api`、`tooling/model`、`tooling/impl`、`tooling/events`、`tooling/builder-model-impl`。
- 核验 `core/projects` 和 `GradleBuildService` 的所有调用点。
- 标记 JSON-RPC、Gson、远程代理和 DTO 转换链。
- 记录当前 Build / Sync / Task / Test / Cancel 的实际行为。
- 建立当前构建、同步和内存基线。

**退出条件：** 有完整的源码依赖图和迁移清单，且没有把历史文档当作当前代码事实。

### Phase 1：建立 Gradle Integration Facade

- 建立统一 Gradle 内部 API。
- 建立 Connection、Execution Session、Environment、Events、Diagnostics。
- 定义执行层不依赖 Workspace 的架构测试。
- 统一 BuildService 的调用入口和配置解析。
- 先使用现有后端实现 Facade，保证行为不回退。

**退出条件：** Build、Task、Cancel、Output、Progress 均通过统一 API 工作。

### Phase 2：Tooling API ART Feasibility PoC

- 建立最小 Android 测试应用或隔离模块。
- 验证 Tooling API 依赖 DEX 化和 ART 类加载。
- 验证 GradleConnector、Wrapper、Daemon 启动和连接。
- 验证 Model Fetch、Build、Progress、Cancel。
- 验证不同 Gradle Distribution 和 JVM 组合。
- 测量内存、耗时和稳定性。
- 根据证据确定 ART Backend 或最薄 JVM Client Backend。

**退出条件：** 有设备测试日志、依赖清单、版本矩阵和明确决策记录。

### Phase 3：移除自定义 RPC 与远程模型代理

- 移除 LSP4J JSON-RPC 业务架构。
- 移除 Gson 多态模型序列化和自定义远程 File Adapter。
- 移除 IProject / IAndroidProject 远程代理职责。
- 删除 ToolingApiLauncher 的 RPC Launcher 职责。
- 删除不再需要的 ToolingApiServer RPC Server。
- 若仍需 JVM Backend，只保留最薄 Tooling API Client 执行职责。

**退出条件：** 新执行路径不再依赖 JSON-RPC、Gson 或远程项目代理。

### Phase 4：Generic Gradle Workspace

- 建立 Build / Project / Task / Configuration 等通用实体。
- 建立实体关系和 Capability。
- 实现 Generic Workspace Contributor。
- 支持 Included Build / Composite Build 的可用模型。
- 实现按需查询和增量更新。
- 允许未知插件项目通用导入和任务执行。

**退出条件：** 一个不含 AGP 的 Gradle Java/Kotlin 项目可以完整通用导入和构建。

### Phase 5：Android / AGP Adapter

- 拆分 Android 模型获取与 Workspace Contributor。
- 实现 AGP 版本和能力检测。
- 建立 Android Tooling Model 扩展通道。
- 使用 AGP 公开 API 开发目标 Build 扩展。
- 逐步支持 Variant、SourceSet、Manifest、Dependencies、Artifacts、APK/AAB、Tests、Compose、R8、NDK/CMake。
- 对不支持的能力返回明确状态。

**退出条件：** Android 专属功能不再决定通用 Gradle 执行是否可用。

### Phase 6：Gradle Script Integration

- Groovy DSL / Kotlin DSL 检测。
- Script Classpath Resolver。
- Gradle API / Plugin API 符号。
- Kotlin DSL Type-Safe Accessors。
- 语义补全、导航、诊断。
- 适配新 Gradle / AGP 插件 Classpath。

**退出条件：** Kotlin DSL 支持不再依赖固定 AGP DTO 字段。

### Phase 7：其他生态与 IDE 功能

- Java / Kotlin / KMP / Groovy / Scala / Native 等适配器。
- Dependency Explorer。
- Gradle Task Explorer。
- Test Runner。
- Run Configuration。
- Build Analyzer。
- 插件能力分发和兼容机制。

**退出条件：** 新增技术生态无需修改 Gradle Execution Core。

---

## 20. 测试矩阵与验收标准

### 20.1 通用 Gradle 项目

至少覆盖：

- 单项目 Gradle Build。
- 多项目 Gradle Build。
- Groovy DSL。
- Kotlin DSL。
- Java 项目。
- Kotlin 项目。
- Java + Kotlin 混合项目。
- 自定义 Gradle Plugin 项目。
- Included Build / Composite Build。
- 自定义 Task 和自定义 Configuration。

验收：

- 不需要 Android Adapter。
- 不需要 IProject / IAndroidProject。
- 可以查询通用项目结构和任务。
- 可以执行任意可用 Gradle Task。
- 可以获取输出、进度、取消和失败原因。

### 20.2 Android / AGP

覆盖不同 AGP 版本和项目形态：

- Android Application。
- Android Library。
- 多 Module。
- Build Types。
- Product Flavors。
- 多 Variant。
- Android Test / Unit Test。
- Compose。
- NDK / CMake。
- APK / AAB Artifact。
- 不同 AGP 模型能力缺失场景。

验收：

- Android Adapter 缺失不影响通用 Gradle Build。
- AGP 能力按实际版本检测。
- 模型查询失败有独立诊断。
- Android 模型不依赖完整 AGP Builder 实现被打包进 APK。

### 20.3 Tooling API

覆盖：

- Connector 创建和关闭。
- Wrapper / Distribution。
- BuildEnvironment。
- 标准模型。
- 自定义 Tooling Model。
- BuildLauncher。
- TestLauncher（可用时）。
- Progress Listener。
- Cancellation。
- 多 Gradle 版本连接。
- 连接异常和 Daemon 异常恢复。

### 20.4 架构测试

必须建立以下约束测试或静态检查：

1. `gradle-impl` 不依赖 Android Adapter。
2. Gradle Execution API 不依赖 Workspace。
3. Gradle Execution API 不引用 IAndroidProject。
4. Generic Adapter 不要求 AGP 存在。
5. Android Adapter 不能控制 Task Execution 的可用性。
6. UI 不引用 AGP 内部实现类。
7. 新代码不引入 JSON-RPC / Gson 项目模型代理。
8. 不新增把 Gradle/AGP 对象图跨运行时传输的机制。
9. 模型查询失败与 Gradle Build Failure 使用不同状态类型。
10. Tooling API ART 支持状态必须来自真实 PoC 结果。

### 20.5 最终验收目标

ZeroStudio 达到以下状态时，才可认为完成核心架构迁移：

- 可以打开一个 ZeroStudio 从未专门适配过的 Gradle 项目。
- 可以查询其通用 Build / Project / Task 信息。
- 可以执行项目提供的任意 Gradle Task。
- 不要求预先构造 Android / Java / Kotlin 项目 DTO。
- 不依赖 JSON-RPC + Gson 远程代理来完成核心流程。
- Android / Kotlin / Java 等功能通过独立适配器增强。
- Kotlin DSL 语义支持使用真实 Gradle / Plugin Classpath。
- 模型查询失败不会被误判为构建失败。
- 构建执行、终端、测试和 UI 共享统一会话管理。

---

## 21. 架构决策记录

### ADR-001：Gradle 是通用构建引擎

**决策：** 不在 ZeroStudio 内重新实现 Gradle 配置、依赖解析和任务执行语义。通过官方 Tooling API 集成目标 Gradle Build。

**理由：** Gradle 本身已经负责插件、DSL、任务图、依赖解析和执行。IDE 应复用这些语义。

### ADR-002：不再以远程 Project Proxy 作为项目架构

**决策：** 移除 IProject / IAndroidProject 远程代理模式。IDE 需要的项目数据通过 Tooling API 模型读取，并按需投影为本地 Workspace 数据。

**理由：** 远程代理和序列化模型复制增加复杂度，并把 IDE 项目结构与跨进程协议绑定。

### ADR-003：取消 JSON-RPC + Gson 业务层

**决策：** 不再将 LSP4J JSON-RPC + Gson 作为核心 Gradle 集成协议。

**理由：** 目标是直接集成 Tooling API，消除自定义远程模型系统，而不是优化自定义协议。

### ADR-004：Tooling API Client 优先尝试 APK / ART 集成

**决策：** 以直接集成 APK DEX 为目标，但必须先验证 ART 兼容性。若不可行，使用职责极薄的 JVM Client Backend。

**理由：** DEX 化不等于运行时兼容，必须基于 PoC 结果决策。

### ADR-005：Gradle Daemon 保持独立

**决策：** 不把 Gradle Daemon 变成 Android Service 内对象。保留 Gradle 要求的独立构建 JVM 和进程边界。

**理由：** 目标 Build 的插件和任务需要 Gradle 构建运行环境。

### ADR-006：Workspace 使用动态实体与 Capability

**决策：** 不采用互斥项目类型作为扩展机制。通过动态实体、关系、Contributor 和 Capability 描述技术组合。

**理由：** 同一个 Gradle Project 可以同时使用多种语言和插件；未知插件不应阻断通用构建。

### ADR-007：Android / AGP 是技术扩展

**决策：** Android 专属能力独立于通用 Execution Core。优先使用公开 API 和 Tooling Model，不把完整 AGP 实现作为 APK 默认依赖。

**理由：** 降低 AGP 版本耦合，避免 Android 特有模型决定通用构建能力。

### ADR-008：Kotlin DSL 独立集成

**决策：** 建立独立 Gradle Script Integration，使用目标 Build 实际 Gradle / Plugin Classpath 和脚本类型信息。

**理由：** Kotlin DSL 语义不是 Android DTO 字段映射问题。

### ADR-009：构建执行与模型导入故障隔离

**决策：** Workspace、Android Adapter、Dependency Model、Script Classpath 的失败不自动等于 Gradle Build Failure。

**理由：** IDE 项目理解能力不能反向成为 Gradle 本身构建的必要条件。

## 22. 术语与官方资料

### 22.1 术语

| 术语 | 含义 |
|---|---|
| Gradle Build | Gradle 配置和执行的构建整体 |
| Build Root | Gradle Build 的根目录 |
| Included Build | 通过 Gradle Composite Build 纳入的其他 Build |
| Project | Gradle Build 中的项目节点 |
| Task | Gradle 注册的可执行任务 |
| Tooling API | Gradle 为 IDE 和其他集成工具提供的官方 Java API |
| Tooling Model | 通过 Tooling API 查询的标准或自定义模型 |
| Workspace | ZeroStudio 本地用于项目结构、索引和 UI 的模型 |
| Contributor | 向本地 Workspace 贡献技术语义的适配器 |
| Capability | 项目实际具备的技术能力 |
| AGP | Android Gradle Plugin |
| KGP | Kotlin Gradle Plugin |
| DSL | Gradle Groovy DSL / Kotlin DSL |
| Daemon JVM | 运行 Gradle Build 的 JVM |
| Toolchain | Gradle 任务使用的编译或执行工具链 |

### 22.2 官方资料

以下资料用于实现时核验具体 API 和版本约束。文档中的架构目标不代表所有 API 在所有目标版本均可用。

- [Gradle Tooling API User Manual](https://docs.gradle.org/current/userguide/embedding.html)
- [Gradle Tooling API Javadoc](https://docs.gradle.org/current/javadoc/)
- [Gradle ProjectConnection API](https://docs.gradle.org/current/javadoc/org/gradle/tooling/ProjectConnection.html)
- [Gradle BuildController API](https://docs.gradle.org/current/javadoc/org/gradle/tooling/BuildController.html)
- [Gradle ToolingModelBuilder API](https://docs.gradle.org/current/javadoc/org/gradle/tooling/provider/model/ToolingModelBuilder.html)
- [Gradle Kotlin DSL Primer](https://docs.gradle.org/current/userguide/kotlin_dsl.html)
- [Gradle Compatibility Matrix](https://docs.gradle.org/current/userguide/compatibility.html)
- [Android Gradle Plugin API](https://developer.android.com/reference/tools/gradle-api)
- [Android Gradle Plugin Extension Guide](https://developer.android.com/build/extend-agp)
- [IntelliJ IDEA Gradle Projects](https://www.jetbrains.com/help/idea/gradle.html)

---

## 最终架构结论

ZeroStudio 应演进为：

**以 Gradle Tooling API 为核心集成接口、以 Gradle Execution 为通用构建入口、以动态 Workspace 为 IDE 本地项目理解基础、以 Technology Integrations 为生态扩展体系的通用 Gradle IDE。**

最重要的边界是：

1. **Gradle Execution 不依赖项目模型。**
2. **Workspace 是本地 IDE 数据，不是远程对象代理。**
3. **Android / AGP 是扩展能力，不是通用 Gradle 核心。**
4. **Kotlin DSL / Groovy DSL 由独立 Script Integration 支持。**
5. **Tooling API 优先直接集成 APK，但 ART 兼容性必须以 PoC 为准。**
6. **Gradle Daemon 保留独立运行环境。**

这份文档定义目标架构。后续源码改造必须以此为约束，先建立统一执行 Facade 和 ART PoC，再迁移 Workspace、AGP 与 Script Integration；不能先删除旧实现导致构建链路中断，也不能在新代码中继续扩大旧代理架构。


## Implementation module and architecture authority

The executable implementation is being staged in the root Gradle subproject `:gradle-tooling` (`gradle-tooling/`). The complete module architecture and delivery gates are maintained in [`gradle-tooling/ARCHITECTURE.md`](../gradle-tooling/ARCHITECTURE.md).

The module begins as one Kotlin/JVM library with strict package boundaries. Logical subsystems are not automatically split into dozens of Gradle projects; physical module boundaries will be introduced only when runtime isolation, dependency direction, testing, or release lifecycle requires them.

The following rules are binding for implementation:

1. Generic Gradle execution is independent of Workspace and technology adapters.
2. The official Tooling API is the primary integration interface; ZeroStudio must not reimplement Gradle's build engine.
3. Tooling API client JVM, Gradle Daemon JVM, and project task toolchains are distinct runtime selections.
4. Android ART hosting is a hypothesis until the documented device PoC passes.
5. The Gradle Daemon remains Gradle-managed and separate from the Android Activity/Service lifecycle.
6. Workspace data is local IDE state, not a remote proxy object graph.
7. Android/AGP and all language/framework integrations are optional capabilities.
8. Legacy `tooling/*` paths are migrated incrementally and removed only after behavior and lifecycle regression tests pass.

