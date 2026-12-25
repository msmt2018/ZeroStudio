# ZeroStudio Gradle Integration：设置、JVM、Distribution 与项目模型设计

> 状态：架构研究与实现规划（非已实现功能说明）
> 适用范围：ZeroStudio Android IDE 中对外部 Gradle 工程的导入、同步、配置诊断和任务执行。
> 关联文档：[Tooling / Gradle / AGP 当前架构](./ARCHITECTURE.md)
> 设计原则：复用 Gradle 官方运行时语义；IDE 只负责配置管理、模型呈现、执行编排和诊断，不自行仿造 Gradle 的解析器。

---

## 1. 目标与边界

本设计将 Gradle 工程管理划分为六个相互协作的子系统：

1. Gradle Settings：全局默认值、Linked Project 设置、本地覆盖、Gradle 项目配置和执行会话配置。
2. JVM Resolver：IDE Runtime、Gradle Client JVM、Gradle Daemon JVM、Project/Module SDK、Java Toolchain 的发现与选择。
3. Distribution Manager：Wrapper 解析、Gradle Distribution 下载、校验、缓存、安装、版本切换和恢复。
4. Gradle User Home Manager：用户级缓存、Daemon、Init Scripts、Properties、JDK 与 Wrapper Distribution。
5. Dependency Model：Configuration、Repository、Dependency、Component、Variant、Artifact、Version Catalog 和依赖图。
6. Project Adapters：Generic Gradle、Java、Kotlin、Android、Kotlin Multiplatform、Spring Boot、Groovy、Scala 等工程模型适配。

本文件描述目标架构，不表示这些功能已经全部存在于当前源码中。当前 Tooling API RPC、独立 JVM 服务端、模型代理和 Android 端 Workspace 转换链路，参见 [ARCHITECTURE.md](./ARCHITECTURE.md)。

### 1.1 非目标

- 不在 IDE 内重新实现 Gradle 的脚本解释器、依赖冲突解决器或 Variant 匹配算法。
- 不把扫描 build.gradle(.kts) 的文本结果当作最终项目模型。
- 不把 Project SDK、Gradle JVM 和 Java Toolchain 合并成一个 JDK 设置。
- 不在没有兼容性验证的情况下承诺任意 Gradle、AGP、JDK 组合可运行。
- 不因新增 Gradle 子系统而立即拆分成大量独立 Gradle 子工程；先建立清晰 API 和 package 边界。

## 2. 总体架构

```text
Gradle Project Discovery / Linked Project Manager
                         |
                 Gradle Settings
       Global Defaults / Project / Local / Session
                         |
        +----------------+----------------+
        |                |                |
 Distribution       JVM Resolver      User Home
  Resolver          + Toolchains       Manager
        |                |                |
        +----------------+----------------+
                         |
              Resolved Execution Plan
                         |
                Execution Backend
                         |
                Gradle Tooling API
                         |
                 Gradle Daemon
                         |
       +-----------------+------------------+
       |                 |                  |
  Project Model    Dependency Model     Task Events
       |                 |                  |
       +-----------------+------------------+
                         |
              Generic / Language Adapters
                         |
             Workspace / UI / Diagnostics
```

所有设置输入都必须先经过 Resolver。UI 不直接拼接命令行，也不直接修改正在运行的构建会话。

### 2.1 运行时边界

ZeroStudio 当前 Tooling 集成已经存在两个需要明确区分的执行入口：

- Android 端直接启动项目 Wrapper 的任务执行路径。
- Android 端通过 JSON-RPC 调用独立 JVM 中 Tooling API Server，再由 Gradle Tooling API 执行的路径。

这两条路径的配置覆盖能力并不天然相同。尤其是 Tooling API Connector 的 Distribution/JVM 配置，不能假设会自动作用于直接 ProcessBuilder 启动的 gradlew。后续应统一由 Execution Plan 决定采用哪种 Backend，并显式报告配置是否生效。

## 3. Gradle Settings 全链路

### 3.1 设置作用域

| 作用域 | 职责 | 推荐持久化位置 |
|---|---|---|
| IDE Global | 默认 JDK、默认 Gradle User Home、下载目录、代理及默认策略 | IDE 配置存储 |
| Linked Project | 某个已链接 Gradle Build 的 Distribution、Gradle JVM、User Home、导入/执行选项 | IDE 项目配置 |
| Project Local | 设备专属路径、私有环境变量、临时覆盖 | 项目本地且默认不提交 Git 的配置 |
| Gradle Project | Wrapper、Daemon JVM Criteria、Toolchain、Repositories、Tasks 等 | 项目 Gradle 文件 |
| Execution Session | 本次任务的 JVM、参数、环境、任务、取消令牌 | 内存会话；必要时保存诊断快照 |

Linked Project 以 Gradle Build Root 为管理对象。多项目构建、Included Build 和 Composite Build 不应被误识别为多个互不相关的普通目录。

### 3.2 不采用统一的字段覆盖顺序

不能对所有设置套用一个简单的“全局 → 项目 → 本地 → Gradle 文件”覆盖规则。每个配置项有自己的来源和优先级：

- Distribution：Wrapper、Wrapper Task 配置或用户明确选择的本地安装，必须由 Distribution Policy 决定；默认推荐 Wrapper。
- Gradle JVM：IDE 显式 Gradle JVM、Tooling API 请求、Gradle Daemon JVM Criteria、Gradle 属性和环境共同参与；行为受 IDE/Gradle 版本影响。
- Toolchain：由 Gradle 项目构建逻辑和 Toolchain Resolver 决定，不由 Project SDK 自动替代。
- User Home：IDE 显式设置、GRADLE_USER_HOME 和运行环境需要统一解析，并在执行前展示最终路径。
- Repository：由 pluginManagement、dependencyResolutionManagement、buildscript、project repositories 和 Init Scripts 等不同入口管理，不能合并成单一全局仓库列表。

Resolver 必须返回值及其来源，而不仅是最终字符串。

### 3.3 设置数据模型

建议的初始 Kotlin API：

```kotlin
data class GradleGlobalSettings(
    val defaultGradleUserHome: String?,
    val defaultJdkId: String?,
    val distributionCacheRoot: String?,
    val offlineMode: Boolean,
    val defaultDistributionPolicy: DistributionPolicy
)

data class LinkedGradleProjectSettings(
    val buildRoot: String,
    val gradleJdkId: String?,
    val distribution: DistributionConfig,
    val gradleUserHome: String?,
    val buildExecutionMode: BuildExecutionMode
)

data class GradleLocalSettings(
    val buildRoot: String,
    val localJdkPath: String?,
    val environmentVariables: Map<String, String>,
    val overrides: Map<String, String>
)

data class ResolvedValue<T>(
    val value: T,
    val source: SettingSource,
    val isOverridden: Boolean,
    val diagnostics: List<SettingDiagnostic>
)

data class GradleExecutionPlan(
    val buildRoot: String,
    val gradleVersion: String,
    val distribution: ResolvedDistribution,
    val gradleUserHome: String,
    val clientJavaHome: String,
    val daemonJvm: ResolvedJvm,
    val arguments: List<String>,
    val environment: Map<String, String>,
    val requestedTasks: List<String>
)
```

以上是接口设计草案；具体序列化格式、ID 体系和现有项目配置存储方式应在实现前与当前项目设置系统对齐。

### 3.4 设置 UI 信息架构

Gradle 设置页建议按以下分组组织：

- General：Gradle User Home、Offline Mode、Build and Run Using、导入策略。
- Distribution：Wrapper / Wrapper Task / Local Installation、检测版本、Wrapper 文件入口。
- Gradle JVM：JDK 选择、自动检测、下载、兼容性提示。
- Daemon JVM Criteria：项目要求的 Java 版本与供应商、实际匹配结果。
- Execution：Gradle 参数、VM 参数、环境变量、并行构建、Configuration Cache 等状态。
- Diagnostics：配置来源、最终解析值、无效配置和执行环境。

UI 必须区分“用户选择值”“项目声明值”“实际解析值”。当它们不同，应展示原因与来源。设置更改只影响后续创建的 Execution Plan，不得中途更换运行中任务的 JVM 或 Distribution。

## 4. JVM 选择与兼容性

### 4.1 必须区分的 JVM / SDK

| 概念 | 用途 | 不应混淆为 |
|---|---|---|
| IDE Runtime | 运行 ZeroStudio / IDE 平台自身 | 项目 JDK |
| Gradle Client JVM | 启动 Gradle Wrapper/Tooling API 客户端 | 一定等于 Daemon JVM |
| Gradle Daemon JVM | 运行 Gradle Build、配置阶段和任务逻辑 | Java Toolchain |
| Daemon JVM Criteria | 声明 Gradle Daemon 所需 Java 版本/供应商等条件 | Project SDK |
| Project SDK | IDE 项目级默认 SDK、代码模型与语言级别 | Daemon JVM |
| Module SDK | IDE 模块级 SDK 配置 | 全部 Gradle 编译任务的 JDK |
| Java Toolchain | Gradle 任务需要的编译/测试/执行工具链 | Gradle Daemon JVM |

Gradle Client 与 Daemon 可以运行在不同 JVM。Gradle 官方当前文档说明，Daemon JVM 可由 Tooling API 请求或 `org.gradle.java.home` 指定；若提供 Daemon JVM Criteria，则其优先于 `JAVA_HOME` 和 `org.gradle.java.home`。IDE 还可能通过 Tooling API 显式指定 Gradle JVM，因此不能把 Gradle CLI 的选择顺序机械套用到 IDE。

JetBrains 的 Gradle JVM 设置说明明确表示：IDE 的 Gradle JVM 字段指定导入和执行 Gradle 时使用的 JVM，并覆盖其他 Gradle JVM 选择。该行为必须与 Gradle 版本、IDE 版本及 Daemon Toolchain 支持状态一起验证。

### 4.2 Resolver 分层

```text
GradleJvmResolver
  - Resolve IDE-selected Gradle JVM
  - Resolve Tooling API client JVM
  - Inspect Gradle Daemon JVM Criteria
  - Inspect org.gradle.java.home / JAVA_HOME
  - Match Gradle runtime compatibility
  - Return selected daemon JVM + source + diagnostics

ProjectSdkResolver
  - Resolve project SDK
  - Resolve module SDK
  - Resolve language level and IDE model

JavaToolchainResolver
  - Read toolchain requirements from Gradle model
  - Detect installed JDKs
  - Match language version / vendor / implementation
  - Provision missing toolchains only when allowed
  - Report task-specific toolchain selection
```

不要用静态表格硬编码“所有 Gradle 版本支持哪些 JDK”。应基于 Gradle 官方兼容性矩阵、AGP 兼容性要求和实际运行探测生成兼容性结果。

### 4.3 JDK Provisioning

自动下载 JDK 需要独立于 Gradle Distribution 下载器管理：

- JDK 发行商、版本、架构和来源。
- 下载 URL 与校验和。
- 安装目录、锁和并发控制。
- 安装完整性检测及失败回滚。
- 用户确认、网络/存储策略和离线行为。
- Toolchain 自动下载仓库配置与 Gradle 自身自动下载行为的区分。

## 5. Wrapper 与 Gradle Distribution

### 5.1 Distribution 模式

| 模式 | 行为 | 建议 |
|---|---|---|
| Wrapper Properties | 使用项目 `gradle/wrapper/gradle-wrapper.properties` 声明的 Distribution | 默认 |
| Wrapper Task | 根据项目 Wrapper Task 配置更新 Wrapper | 维护 Wrapper 时使用 |
| Local Installation | 使用用户指定的本地 Gradle 安装目录 | 离线/特殊环境 |

Wrapper 是默认推荐方案，能够固定项目使用的 Gradle 版本。

### 5.2 Wrapper 配置解析

重点解析：

- `distributionUrl`
- `distributionSha256Sum`
- `distributionBase`
- `distributionPath`
- `zipStoreBase`
- `zipStorePath`

Wrapper 配置解析器只负责解析和诊断，不应静默改写项目文件。Distribution URL 应限制为受策略允许的 HTTPS 来源；对重定向、非预期主机、浮动版本和不可信归档提供风险提示。

### 5.3 下载、校验和安装流程

1. 定位 Wrapper 文件并解析 Distribution 配置。
2. 解析版本、归档类型、URL 和 SHA-256 预期值。
3. 检查 Gradle User Home 下是否存在可复用的完整安装。
4. 对缺失版本下载到临时文件，支持进度、取消、超时和有限重试。
5. 若配置了 `distributionSha256Sum`，必须校验下载归档；不匹配时拒绝安装。
6. 解压到隔离暂存目录，校验路径、符号链接、目录结构和可执行文件。
7. 安装成功后原子切换/标记可用；保留已有正常版本。
8. 生成带来源、校验值、路径和时间的 Distribution Resolution Result。

Gradle Wrapper 自身具有下载、缓存、解压和校验实现。ZeroStudio 若通过 Wrapper 启动，应尽量委托给官方 Wrapper；若 IDE 需要预下载、展示状态或管理本地安装，则必须保证缓存布局和行为兼容 Gradle，不要重复实现后形成两套不一致缓存。

### 5.4 缓存与异常恢复

典型 Gradle User Home 布局：

```text
GRADLE_USER_HOME/
├── caches/
├── daemon/
├── init.d/
├── jdks/
├── wrapper/
│   └── dists/
└── gradle.properties
```

异常处理要求：

| 故障 | 处理 |
|---|---|
| 下载中断/取消 | 清理或隔离未完成临时文件；不破坏完整缓存 |
| SHA-256 不匹配 | 删除不可信归档并拒绝执行 |
| ZIP 损坏 | 清理临时解压目录并报告原因 |
| 磁盘空间不足 | 中止安装并保留已安装版本 |
| 并发下载同一版本 | 使用跨进程锁或等价协调机制 |
| Wrapper 版本变化 | 新旧版本并存，禁止覆盖正在使用的目录 |
| Gradle 启动失败 | 保存日志和解析快照，不自动删除可用 Distribution |

解压器必须防止 Zip Slip、路径穿越、符号链接逃逸、异常压缩比和磁盘耗尽。清理策略必须避开当前运行会话正在引用的 Distribution。

## 6. Gradle User Home 管理

### 6.1 与 GRADLE_HOME 的区别

- `GRADLE_USER_HOME`：用户级配置、缓存、Wrapper Distribution、Daemon 注册/日志、Init Scripts 等；默认通常为用户目录下的 `.gradle`。
- `GRADLE_HOME`：可选的 Gradle 安装目录，不是用户缓存目录。
- Project Root：项目自身构建文件、Wrapper 配置、Version Catalog 等。
- Project-local cache：Gradle 在项目目录下使用的项目级缓存/状态目录。

### 6.2 管理功能

| 路径/内容 | 职责 | IDE 功能 |
|---|---|---|
| `caches/` | 依赖、插件和构建缓存 | 容量查看、诊断、安全清理 |
| `daemon/` | Daemon 注册信息与日志 | 日志查看、进程诊断 |
| `init.d/` | 全局初始化脚本 | 列表、编辑、启停提示 |
| `jdks/` | Gradle 管理/下载的 JDK | JDK 发现和空间管理 |
| `wrapper/dists/` | Wrapper Distribution | 版本清单、缓存状态、清理 |
| `gradle.properties` | 用户级 Gradle 属性 | 安全编辑、来源解释 |

### 6.3 Properties 和 Init Scripts

Gradle Properties 需要区分命令行参数、系统属性、环境变量、Gradle User Home 属性文件和项目属性等来源。ZeroStudio 应展示来源并将最终语义交给 Gradle 解释，不自行编写一个不完整的属性优先级模拟器。

Init Scripts 在 Gradle 初始化阶段执行，可用于配置仓库、注入插件和企业策略。它们对构建具有广泛影响，因此 UI 必须展示脚本路径、来源、作用范围和安全提示。不得静默注入未知脚本。

### 6.4 Repository Scope

仓库入口至少包括：

- `pluginManagement.repositories`：插件解析。
- `dependencyResolutionManagement.repositories`：项目依赖解析。
- `buildscript.repositories`：传统构建脚本 Classpath。
- Project-level repositories：项目级依赖仓库。
- Init Script 注入的仓库：受初始化脚本作用域影响。

Repository Manager 应能读取和呈现仓库类型、URL、顺序、内容过滤、凭据状态和解析失败信息。密码/Token 应进入安全存储，禁止明文写入日志、普通项目配置或诊断快照。

## 7. Dependency Resolution 与项目依赖模型

### 7.1 核心概念

- Configuration：依赖声明、解析和消费的上下文。
- Repository：组件元数据与制品来源。
- Dependency：External Module、Project、File 等依赖关系。
- Component：被解析的模块或项目组件。
- Variant：组件可提供的不同属性/能力组合。
- Artifact：最终需要获取的文件。
- Version Catalog：依赖别名、版本、Bundle 和插件版本的集中声明。
- Dependency Graph：组件节点、依赖边、选择结果、冲突和失败信息。

### 7.2 Graph Resolution 与 Artifact Resolution

依赖解析至少应区分：

1. Graph Resolution：解析依赖请求、版本约束、冲突、组件元数据、Variant 兼容性并形成依赖图。
2. Artifact Resolution：根据最终选中的组件和 Variant 获取所需 Artifact。

UI 不应把“依赖图已解析”误报为“所有 Artifact 已下载完成”。

### 7.3 Configuration

常见名称包括 `implementation`、`api`、`compileOnly`、`runtimeOnly`、`testImplementation`、`annotationProcessor`、`kapt`、`ksp`、`debugRuntimeClasspath` 等。

这些并非固定穷举集合。插件可创建自定义 Configuration。必须从 Gradle 模型/受控辅助查询中发现实际 Configuration，并记录其 declarable、resolvable、consumable 等角色；不要只根据脚本文本推测。

### 7.4 Variant-aware Resolution

Variant 选择依据包括 Attributes、Compatibility、Disambiguation、Capabilities 等。Android、KMP 和自定义插件可能发布大量不同 Variant。

依赖详情应能展示：

- 请求的组件和属性。
- 被选中的组件与 Variant。
- 最终属性值。
- Capability 与兼容性信息。
- 版本冲突和选择原因。
- 无匹配 Variant 时的诊断。

### 7.5 Version Catalog

解析 `gradle/libs.versions.toml` 以及项目声明的其他 Catalog。支持 versions、libraries、bundles、plugins、version.ref 和 alias。

Version Catalog 是声明与引用机制，本身不是依赖解析图；只有当 Catalog 条目被构建脚本引用并形成依赖声明后，才参与实际解析。

### 7.6 Dependency UI

第一阶段应提供只读能力：

- Configuration 列表。
- Dependency Tree。
- Selected Version / Variant。
- Unresolved Dependencies。
- Conflict 与 Dependency Insight。
- Artifact 下载状态。
- Repository 来源与失败原因。

后续再实现声明编辑、Dependency Locking、Dependency Verification 和版本升级建议。所有解析结果以 Gradle 实际模型为准。

## 8. 通用 Gradle 与语言适配器

### 8.1 分层策略

```text
Gradle Integration Core
       |
Gradle Tooling API / Controlled Model Queries
       |
Generic Gradle Project Model
       |
+------+-------+-------+--------+---------+
Java  Kotlin  Android  KMP   Spring/Groovy/Scala
       |
Workspace / Editor / Run Configurations
```

Generic Adapter 必须优先实现。即使没有专用语言适配器，只要 Gradle 能配置项目，IDE 至少应能导入 Root Project/Subprojects、查看 Tasks、执行任务、查看 Configuration/Dependency、显示日志和诊断错误。

### 8.2 适配器职责

| Adapter | 专用模型 |
|---|---|
| Generic Gradle | Build、Project、Included Build、Task、Configuration、Dependency、日志 |
| Java | SourceSets、Java Toolchain、编译/测试任务 |
| Kotlin | Kotlin 编译任务、KAPT、KSP |
| Android | AGP、Build Types、Product Flavors、Variants、Manifest、APK/AAB |
| Kotlin Multiplatform | Targets、Source Sets、Hierarchy、Framework |
| Spring Boot | BootRun、BootJar、测试与运行配置 |
| Groovy | Groovy SourceSets、编译与测试 |
| Scala | ScalaCompile、Scala 相关工具链与测试 |

Android Adapter 应复用 Java/Kotlin 基础模型，不应重复实现通用 Gradle 生命周期。

### 8.3 Tooling API 的职责与限制

主要 API 包括：

- `GradleConnector`
- `ProjectConnection`
- `BuildLauncher`
- `ModelBuilder`
- `BuildAction` / `BuildActionExecuter`
- `ProgressListener`
- `CancellationTokenSource`

Tooling API 是项目导入、模型查询、任务执行和进度回传的主要接口，但不等于 Gradle 所有内部模型的完整公开镜像。对于 Tooling API 未暴露的插件专用模型，可采用可选的插件适配或受控 Init Script 查询，并明确其版本兼容边界。

## 9. Android 设备执行 Backend

ZeroStudio 运行在 Android 设备上，不能假设其进程、文件系统、JDK 和原生库环境等同于桌面 Linux。

建议抽象：

```kotlin
interface GradleExecutionBackend {
    suspend fun inspectEnvironment(): ExecutionEnvironment
    suspend fun resolveDistribution(): DistributionResult
    suspend fun resolveJvm(): JvmResolutionResult
    suspend fun connect(): GradleConnection
    suspend fun execute(request: GradleExecutionRequest): GradleExecutionResult
    suspend fun cancel(executionId: String)
}
```

候选 Backend：

- Android Runtime Backend：仅在真实设备验证兼容的 JVM/Gradle 组合后启用。
- Linux Userspace Backend：在可用 Linux 用户空间运行构建。
- PRoot Backend：使用受支持的 Rootfs/PRoot 环境；不能把 PRoot 描述为完整 Linux 内核虚拟机。
- Remote Backend：后续远程构建能力。

每个 Backend 必须声明能力：进程创建、文件锁、符号链接、可执行权限、JDK 可用性、网络、Daemon 生命周期、取消能力和路径映射。Execution Plan 在运行前根据 Backend 能力进行校验。

## 10. 推荐逻辑模块与现有源码映射

建议先按逻辑 package/API 边界组织，不要求一次性创建全部 Gradle 子工程：

```text
tooling/
├── api/                    # 现有：RPC 接口与请求/结果契约
├── model/                  # 现有：项目模型契约
├── impl/                   # 现有：Tooling API Server / Connector / 模型构建
├── events/                 # 现有：构建事件模型
├── builder-model-impl/     # 现有：AGP Builder Model 实现
├── plugin/                 # 现有：注入目标 Gradle 工程的插件
├── plugin-config/          # 现有：插件配置
└── gradle-integration/     # 建议新增的逻辑边界
    ├── settings/
    ├── jvm/
    ├── distribution/
    ├── userhome/
    ├── dependency/
    ├── execution/
    └── adapters/
```

推荐职责：

- `tooling/api`：保持 RPC 接口和跨进程 DTO 稳定，不承载 UI 偏好设置。
- `tooling/model`：放置可跨进程传输的 Gradle 项目模型。
- `tooling/impl`：负责 Tooling API 调用和服务端模型采集。
- `core/app`：设置 UI、用户交互、设备环境和服务生命周期。
- `core/projects`：把 Tooling 模型映射到 Workspace/Module。
- 新的 Gradle Integration 逻辑：配置解析、JDK/Distribution 解析、执行计划和诊断；具体落点须先检查当前模块依赖，避免形成循环依赖。

## 11. 分阶段实施与验收

### Phase 1 — Settings / JVM / Wrapper

- [ ] 建立 Settings 数据模型、作用域和持久化接口。
- [ ] 建立 Linked Project 生命周期和多项目隔离。
- [ ] 建立设置来源追踪与解析诊断。
- [ ] 实现 JDK Discovery 与 Gradle JVM Resolver。
- [ ] 解析 Daemon JVM Criteria。
- [ ] 分离 Project SDK、Module SDK、Java Toolchain。
- [ ] 实现 Wrapper Properties Parser。
- [ ] 实现 Distribution Cache 检查、下载、SHA-256 校验和安全安装。
- [ ] 实现并发锁、取消、失败清理和版本并存。
- [ ] 验证 Tooling API 路径与直接 Wrapper 进程路径的配置差异。

验收：打开两个 Wrapper 版本不同的项目，分别选择不同 Gradle JVM；同步和执行时能显示实际 Client/Daemon JVM、Distribution、User Home 和配置来源；下载中断、校验失败和并发请求不会破坏已安装版本。

### Phase 2 — User Home / Execution

- [ ] Gradle User Home 检测与切换。
- [ ] Properties 来源诊断。
- [ ] Init Script 管理和安全提示。
- [ ] Repository Scope 展示。
- [ ] Tooling API Connector 生命周期。
- [ ] Build/Sync 统一 Execution Plan。
- [ ] 进度、日志、取消、超时和错误恢复。

验收：同一用户 Home 下多项目共享兼容缓存；不同项目可独立选择 User Home；执行会话配置不可被 UI 中途修改。

### Phase 3 — Dependency Model / Adapters

- [ ] Configuration 发现。
- [ ] Dependency Graph 与 Artifact 状态。
- [ ] Repository 和版本冲突诊断。
- [ ] Variant-aware Resolution 展示。
- [ ] Version Catalog 读取。
- [ ] Generic Adapter。
- [ ] Java/Kotlin/Android/KMP/Spring/Groovy/Scala 专用适配。

验收：不认识某个插件的 Generic Gradle 项目仍能导入、列出任务、执行任务和展示依赖解析错误；专用适配器只增加领域模型，不破坏通用能力。

### 11.1 测试矩阵

| 测试项目 | 验证重点 |
|---|---|
| Java Gradle | SourceSets、Toolchain、测试 |
| Kotlin JVM | Kotlin 编译任务、KAPT/KSP |
| Android App/Library | AGP、Variants、AAR/APK |
| KMP | Targets、Source Sets |
| Spring Boot | BootRun、BootJar |
| Groovy / Scala | 对应编译与测试任务 |
| Generic Gradle | 自定义 Task/Configuration |
| Multi-project | Root/Subproject |
| Composite Build | Included Build |
| Legacy Wrapper | 老版本 Gradle 与 JDK 兼容 |
| Multi-linked Projects | 多项目设置隔离 |
| Failure Fixtures | 网络中断、校验失败、JDK 缺失、Variant 冲突 |

JDK 测试矩阵应按具体 Gradle 与 AGP 版本组合动态生成，不把 JDK 8/11/17/21/25 与 Gradle 7/8/9 做未经验证的全排列兼容承诺。

## 12. 关键架构决策

1. Gradle Settings 使用按字段定义的解析策略，不使用统一覆盖顺序。
2. Gradle JVM、Daemon JVM、Project/Module SDK 和 Java Toolchain 必须独立建模。
3. Daemon JVM Criteria 是项目级重要输入，必须参与诊断。
4. Wrapper 默认优先；尽可能委托官方 Wrapper 完成 Distribution 获取。
5. Distribution 下载、校验和安装必须原子化且可恢复。
6. Gradle User Home 保持 Gradle 原生目录兼容。
7. 依赖图和 Variant 选择必须来自 Gradle 实际解析模型。
8. Generic Adapter 是所有专用 Adapter 的基础。
9. Tooling API 模型缺口必须显式标记，不用静态脚本扫描结果冒充权威模型。
10. Android 执行环境按 Backend 能力校验，不假设与桌面 Linux 等价。

## 13. 官方参考资料

- [IntelliJ IDEA — Gradle Settings](https://www.jetbrains.com/help/idea/gradle-settings.html)
- [IntelliJ IDEA — Gradle Projects and Integration](https://www.jetbrains.com/help/idea/gradle.html)
- [IntelliJ IDEA — Gradle JVM selection](https://www.jetbrains.com/help/idea/gradle-jvm-selection.html)
- [Gradle — The Gradle Daemon and Daemon JVM Criteria](https://docs.gradle.org/current/userguide/gradle_daemon.html)
- [Gradle — Build Environment Configuration](https://docs.gradle.org/current/userguide/build_environment.html)
- [Gradle — The Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)
- [Gradle — Gradle-managed Directories and Caches](https://docs.gradle.org/current/userguide/directory_layout.html)
- [Gradle — Initialization Scripts](https://docs.gradle.org/current/userguide/init_scripts.html)
- [Gradle — Dependency Resolution](https://docs.gradle.org/current/userguide/dependency_resolution.html)
- [Gradle — Variant-aware Resolution](https://docs.gradle.org/current/userguide/variant_aware_resolution.html)
- [Gradle — Version Catalogs](https://docs.gradle.org/current/userguide/version_catalogs.html)
- [Gradle — Toolchains](https://docs.gradle.org/current/userguide/toolchains.html)

---

**文档维护说明：**当开始实现 Phase 1 时，应同步更新本文件中的状态、实际源码路径、接口定义和测试结果；未实现内容继续标注为设计建议，不得写成已经具备的功能。


## Next-generation implementation module

The implementation home for the new Gradle Integration Platform is the root subproject `:gradle-tooling` at `gradle-tooling/`. The module is intentionally introduced independently from the existing `tooling/api`, `tooling/model`, and `tooling/impl` modules so that new execution and workspace contracts do not inherit the legacy JSON-RPC/Gson transport design.

The normative implementation plan is [`gradle-tooling/ARCHITECTURE.md`](../gradle-tooling/ARCHITECTURE.md). It defines the Execution Plane, Workspace Plane, Technology Plane, settings scopes, Wrapper/distribution and Gradle User Home management, JVM selection, Tooling API lifecycle, script integration, runtime PoC, security, migration and acceptance criteria.

The existing architecture in this document is retained as historical/current-state context until the replacement has passed the staged migration gates. Do not claim that old RPC, remote project proxies, the independent Tooling JAR, or the duplicate direct-Wrapper task path have already been removed.

