# ZeroStudio 启动、环境与功能生命周期架构审查

> **架构更新（2026-12-29）**：本文的目标架构审查基于历史 PR #652 分支，不应被视为当前实现状态。当前启动方案已经进一步收敛为 MainActivity 唯一 Launcher + state-driven root router；OnboardingActivity 已移除，安装状态由版本化 Preferences DataStore 持久化，步骤与工具链选项可恢复。旧文中关于同步 MainActivity 门禁、OnboardingActivity 生命周期和旧 SharedPreferences 状态的描述是历史基线。当前实现和待验证项见 [zero-studio-startup-benchmark.md](./zero-studio-startup-benchmark.md) 与 PR #678。


> 审查对象：PR #652 分支 `perf/zerostudio-startup-baselineprofile`，HEAD `7a5ee0789b321376efe3c23dc1bbb0cde955f8db`。
> 本文区分源码已确认的问题、目标架构与尚待动态验证的事项。静态审查不等于真机性能结论；没有 Perfetto/Macrobenchmark 证据的耗时一律不作推断。

## 1. 架构决策摘要

不采用“把 Environment 全部迁入常驻通知服务/Server”的方案。

Environment 的目录创建、工具链验证、环境索引更新都属于可恢复的后台工作，不需要常驻进程。推荐组合：

- **Application：最小进程级 bootstrap**，只建立进程存活期间确实需要的轻量基础设施，不做目录扫描、工具链验证、网络、子进程或大规模 feature graph 装配。
- **Launcher Activity：异步启动门禁**，先绘制稳定的启动/加载 UI，再从 IO 读取持久化启动状态和环境锚点；不得在 Activity 主线程执行文件元数据检查。
- **Onboarding：状态驱动的异步向导**，先展示 UI，再异步验证能力；工具安装完成后只验证受影响的能力，不重复全量扫描。
- **Environment：纯路径模型 + 能力注册表 + 按需准备流水线**，路径描述、目录准备、能力验证、工具安装和能力可用状态彼此分离。
- **WorkManager：只承接可延后、需要进程死亡后继续或重试的持久任务**，例如用户明确发起的 SDK 下载/安装、较长时间的工具修复。不能为了几个 stat/mkdir 操作启动前台服务或常驻 Server。
- **进程内 Executor/Coroutine Dispatcher：承接短小、按需、可取消的 I/O 与验证任务**。无需通知、不需要跨进程的任务不应提升为 Service。
- **文件变更事件：作为主动失效信号；持久化索引作为缓存而非权威真相**。任何索引都必须能在事件丢失、进程死亡、版本升级、权限变化后按需重建。

目标不是把启动工作“挪到后台就算完成”，而是让启动链路不依赖非必要能力，并保证每项能力第一次真正使用时有明确的 readiness barrier、失败状态和恢复路径。

## 2. 当前源码审查发现

### 2.1 Application

当前 `IDEApplication.onCreate()` 同步执行以下工作：

- `BaseApplication.onCreate()`：Environment 路径发布、PreferenceManager 构造。
- `initializeTermuxRuntime()`：Termux preferences/properties、ShellManager、Termux 文件目录访问/创建检查、AM socket server、shell environment 初始化及环境文件写入。
- Terminal 全局 Application 引用赋值。
- ChatAI Koin 四组模块启动。
- QuickJS native loader 初始化。
- 崩溃处理器安装。
- EventBus 索引安装。
- Flow settings/connectivity bridge 启动。
- AppCompat 夜间模式、DynamicColors、编辑器默认配色初始化。

这些工作目前全部处于 Application.onCreate 的同步调用链上（Flow bridge 的后续协程除外）。Application.onCreate 在主线程，且 Android 必须等待它完成后才会创建 Launcher Activity。后台线程不能使这些同步代码自动变成非阻塞。

**不能直接删除或盲目延迟的依赖：**

- Terminal 全局 `application` 引用目前有 SessionService 静态初始化依赖；必须先审计 Service 创建、Preference object 初始化和启动入口，再决定最小化赋值点。
- ChatAI 的 Koin 与 QuickJS 是 ChatAI 页面/服务的依赖，不应默认成为 IDE 首页依赖；但所有 ChatAI 入口必须先经过同一个幂等 feature bootstrap。
- EventBus 默认实例和索引可能被多个模块访问；需要按订阅者与首次事件发送者建立依赖表，不能只把索引安装移走。
- Locale、Activity Theme、DynamicColors 可能影响首帧资源选择；保留最小且必要的配置，主题管理器内部副作用需要单独审计。
- 崩溃处理器属于进程级基础设施，适合早期安装，但写日志和启动 Crash Activity 只在崩溃时发生，不应混入正常启动工作。

### 2.2 Launcher / MainActivity / Onboarding

当前 PR 已移除 SplashActivity 的中转，并将 MainActivity 设置为 Launcher。这是合理的结构简化，但当前 MainActivity 在 `super.onCreate()` 之前调用 `StartupStateStore.isSetupComplete()`。

该函数同步读取 SharedPreferences，并执行 `File.isFile`、`File.canExecute`、`File.isDirectory`。即使检查数量固定，也仍是主线程文件元数据访问；首次 SharedPreferences 加载也可能涉及磁盘读取。因此当前启动门禁还不是严格的非阻塞门禁。

OnboardingActivity 当前在 `onCreate()` 中同步调用 `SdkChecker.isEnvironmentReadySync()`，并检查权限。完成向导时再次同步验证；`markSetupComplete()` 又重新枚举 JDK、查找 SDK 锚点，造成同一操作重复验证。SDK 安装完成回调也可能再次走同一路径。

**目标：**

1. Launcher Activity 先创建稳定、可绘制的轻量根界面。
2. 在 IO dispatcher 加载启动状态快照并验证固定锚点。
3. 验证成功后初始化 Home；失败/未完成则转入 Onboarding 或显示明确的修复入口。
4. Onboarding 不在 `onCreate/onResume` 执行完整环境扫描。它先渲染向导状态，再异步读取能力状态。
5. 完成按钮只提交当前验证结果，不再次扫描同一目录。验证结果带有环境 generation/version，防止安装过程中旧结果覆盖新结果。
6. 权限是动态状态，按受保护功能的调用边界检查；不要把权限快照当作永久安装完整性状态。

### 2.3 Environment 当前流水线问题

当前 `Environment.init(context)` 已基本做到纯路径发布，但仍保留大量可变 public static File 字段。它们容易被误认为“路径已存在”，也允许 `setProjectDir()` 在运行时修改全局路径。

已发现的具体不一致：

- `prepareDirectoriesAsync()` 仍然尝试创建外部 `PROJECTS_DIR`，而 `ensureProjectsDirectoryAsync()` 又会再次创建；基础私有目录阶段不应依赖共享存储权限。
- `BASE_PREPARATION` 在每次任务完成后都会清空，因此后续调用者会重新执行工具链属性发布和可执行文件检查；它只合并 in-flight 调用，并没有缓存成功的能力结果。
- `SECONDARY_PREPARATION` 成功后会保留已完成 Future；如果目录后来被删除/清理，后续请求仍可能得到旧的成功 Future。
- `DIRECTORY_PREPARATION` 也会缓存成功 Future；如果应用目录被外部清理，单靠再次请求不会修复。
- 工具链验证仍把 Java、Bash、CMake、Ninja、Protoc 放在一个整体任务里，无法按能力独立查询、失效、重试。
- 工具安装、卸载、更新目前没有统一的能力索引失效契约。
- `initSecondaryDirs()` 是 fire-and-forget 兼容入口，调用方无法知道何时成功或失败；应逐步废弃并迁移到显式能力 API。

## 3. 目标架构

### 3.1 EnvironmentPaths：不可变路径快照

新增不可变 `EnvironmentPaths` 值对象，统一保存应用私有路径、工具链路径、可选外部存储 URI/路径等。

要求：

- 对象创建只做路径拼接，不访问文件系统。
- 使用 `val` / final 字段，不暴露可变集合。
- 由 Application Context 构造一次，进程内不可变。
- `Environment.paths` 成为唯一新 API。
- 旧静态 File 字段先作为兼容别名保留，并标记 deprecated；内部新代码全部迁移到 `Environment.paths`。
- `PROJECTS_DIR` 不应作为可被任意修改的全局路径；项目位置应由 Project Storage/SAF URI 或显式配置对象管理。
- 只有当旧 API 全部迁移完成后，才移除 public static File 字段。

### 3.2 EnvironmentCapability：能力粒度状态机

能力至少拆分为：

- `BASE_DIRECTORIES`
- `JAVA_RUNTIME`
- `ANDROID_SDK`
- `ANDROID_NDK`
- `CMAKE`
- `PROTOC`
- `BASH_RUNTIME`
- `KOTLIN_COMPILER`
- `KOTLIN_LSP`
- `EDITOR_RESOURCES`
- `TERMUX_RUNTIME`
- `CHAT_AI_RUNTIME`

每项能力状态独立记录：

`UNKNOWN → CHECKING → READY | MISSING | INVALID | BLOCKED | FAILED`

状态对象还应包含：

- `generation`：能力被安装/更新/卸载/失效时递增。
- `validatedAt`：最近一次验证时间。
- `toolVersion`：可读取时的工具版本。
- `reason`：失败或不可用原因。
- `source`：用户安装、内置资源、系统提供、自动修复等来源。
- `fingerprint`：少量关键文件元数据摘要。

并发请求同一能力时共享一个 in-flight task；不同能力可以并行，但共享目录准备必须有单一幂等 barrier。失败只影响对应能力，不应把整个 Environment 标为失败。能力验证结果通过 StateFlow/Flow 暴露给 UI 与消费者。

### 3.3 持久化 Environment Index

索引是可重建缓存，不是授权凭据或真实性证明。建议字段：

- index schema version；
- app/environment layout version；
- capability id + capability generation；
- tool package revision/version；
- canonical path；
- 文件类型、长度、lastModified、可执行状态；
- 必要时记录关键文件 hash（只对小型 manifest/launcher metadata，不对大型 SDK/JDK 树全量 hash）；
- 上次成功验证时间与结果。

校验策略：

1. **启动路径只读取轻量索引元数据，不递归扫描目录。** 如果存储实现本身可能阻塞，则在 IO 加载；Launcher UI 不等待。
2. **功能调用时执行快速锚点验证。** 比如 Java 可执行文件、SDK package manifest、NDK source.properties、CMake package.xml、Protoc 版本信息。
3. **索引新鲜且锚点一致时跳过完整验证。**
4. **索引缺失、schema/layout 不匹配、锚点改变或 generation 过期时，只重验对应能力。**
5. **安装/升级/卸载/修复成功后，写入新索引；失败时保留旧索引但标记对应能力 INVALID/FAILED，不得误报 READY。**
6. 写索引使用原子替换/事务；避免进程中断留下半写状态。

### 3.4 变更事件与失效

所有会改变环境文件的写入入口都必须经过统一的变更通知：

- SDK/JDK/NDK/CMake/Protoc 安装器；
- 工具升级、卸载、修复；
- ToolsManager 内置资源提取；
- 用户选择/切换 JDK；
- 清理缓存或删除工具目录；
- Project/插件管理器对其拥有目录的更新。

事件处理流程：写操作完成 → 对应 capability generation +1 → 索引标记 stale → 发出状态流事件 → 后台按需重新验证 → 原子提交新索引。

不要只依赖 FileObserver/inotify 监控整棵目录。它可能遇到进程死亡、watch 丢失、事件队列溢出、目录替换和外部存储权限变化。FileObserver 可以作为补充提示，但权威失效必须由应用自身的安装/修改 API 主动发出；再次使用时仍要做锚点 reconciliation。

### 3.5 调度策略：何时用 Executor、协程、WorkManager、Service

| 工作类型 | 调度机制 | 是否需要通知 |
|---|---|---|
| 路径对象创建、内存状态初始化 | 同步、纯内存 | 否 |
| 少量文件 stat、目录准备、工具能力快速验证 | IO dispatcher / 进程内 Executor | 否 |
| 首次打开终端时初始化 shell runtime | Terminal feature bootstrap + IO | 否 |
| 首次进入 ChatAI 时启动 Koin feature graph / QuickJS | ChatAI feature bootstrap | 否 |
| SDK/JDK 大型下载、安装、升级、可恢复修复 | WorkManager（唯一任务、约束、重试、进度） | 视时长和平台要求决定；需要用户可见时显示通知 |
| 用户明确启动的长时间 Gradle 构建 | 现有构建服务生命周期 | 按现有构建通知要求 |
| 需要持续与系统/用户交互的运行时 | 专用 Service | 仅当 Android 生命周期/后台执行规则要求 |

不推荐为环境检查启动常驻前台服务。前台服务会引入通知权限/通知渠道、启动限制、电量和生命周期复杂度；它不会让检查本身更快，也不能保证进程永不被杀。WorkManager 也不适合用来保证首屏前完成检查：它是持久后台任务调度器，不是启动关键路径同步器。

### 3.6 后台任务并非零成本

将任务移出主线程只解决 UI 线程阻塞，不代表它对运行时性能没有影响。目录扫描、解压、校验、native load、索引构建仍会消耗 CPU、存储带宽、内存、线程调度和热预算。交互期间同时启动多个后台任务，仍可能造成滚动掉帧、输入延迟、构建变慢和电量消耗。

调度约束：

- 小型 stat/metadata 检查使用 IO dispatcher；不要为每个能力创建独立无限线程池。
- 目录创建和轻量能力验证使用有限并发、低优先级队列；同一资源的写入串行化。
- 大型解压/下载/索引构建按功能请求触发，并支持取消、进度、重试与幂等。
- 非紧急维护/完整 reconciliation 可延迟到应用空闲、设备空闲或合适的 WorkManager 约束窗口；不要在每次启动后立即全量扫描。
- 首次使用所需任务应由功能入口触发并提供明确加载状态；不能为了降低 TTID 而让首次打开功能无反馈地卡住。
- 通过 Perfetto 检查后台任务与前台交互的 CPU/IO 竞争；必要时暂停、降并发或让出资源。

另外，`Environment.publishSystemProperties()` 在 Stage 2 才设置 `java.io.tmpdir`、`kotlin.home`、`gradle.user.home` 等属性。部分 JVM/库可能在第一次访问时缓存这些属性；必须审计它们的首次读取者和初始化时序，不能假设延迟设置一定对所有消费者生效。对确实需要在进程启动前设置的属性，只保留轻量、无 I/O 的路径字符串赋值；其余属性通过 feature 显式配置，不依赖进程全局属性。

## 4. Application 生命周期职责表

### 必须保留或需证明为进程级必需

- 轻量 Application Context / 进程实例引用。
- 最早安装崩溃处理器（并确认第三方 crash SDK 的初始化要求）。
- Terminal 全局 Application 引用：当前 SessionService 依赖已在源码注释中明确，先保留最小赋值，直到替代依赖完成。
- Locale/Theme 中影响首帧资源和 Activity 创建的最小配置。
- Hilt 生成 Application 本身的必要机制；另行检查 eager singleton 是否导致对象图提前创建。

### 应移出 Application 或改成 feature bootstrap

- Termux 目录检查、创建、环境文件写入和 socket server：终端/命令执行/构建确实需要时准备。
- ChatAI Koin modules：首次进入 ChatAI 前初始化；所有 ChatAI 入口共享一个幂等入口。
- QuickJS native library：第一次真正创建 JS runtime 前加载；native load 失败要有 feature 级错误。
- EditorColorScheme：Editor feature 初始化时加载；若主页面确实引用，拆出最小基础 scheme。
- Editor/ChatAI/Terminal/EventBus 大型索引：按模块订阅者生命周期安装/卸载，避免进程启动时装配所有 feature。
- LogcatReader：只在日志采集功能启用且需要时启动，Application 不应默认启动长期线程。
- 目录/工具链/SDK 检查：全部由 Environment 能力管理器负责。

### 需要审计而非直接删除

- Settings/Connectivity Flow bridge 是否有真正的进程级消费者；若只有对应功能使用，则迁入 feature scope。
- EventBus 默认索引和订阅者是否需要早于首屏事件；逐个列出订阅者和首个发布点。
- DynamicColors 与 AppCompat locale/night mode 是否必须在 Activity 创建前应用。
- BaseApplication PreferenceManager 构造是否触发同步磁盘读取或大量对象创建。
- Manifest 合并后的 ContentProvider、AndroidX Startup Initializer、Firebase/WorkManager/Hilt 组件是否在 Application 前执行；必须以 release merged manifest 和 Perfetto 为准。

## 5. Activity 与首帧目标时序

```text
Process / Providers
  └─ IDEApplication minimal bootstrap
       ├─ publish process references
       ├─ install crash handler
       ├─ minimal locale/theme setup
       └─ no Environment scans / no tool installs / no feature graph

Launcher MainActivity
  ├─ create lightweight root/loading UI
  ├─ load StartupSnapshot on IO
  ├─ validate fixed environment anchors on IO
  ├─ if not onboarded -> OnboardingActivity
  └─ if ready -> render Home shell immediately

OnboardingActivity
  ├─ render wizard shell immediately
  ├─ validate permissions and required capabilities asynchronously
  ├─ install/repair only selected missing capabilities
  └─ persist a new EnvironmentIndex generation after success

Home
  ├─ render interactive home
  ├─ load recent projects asynchronously
  └─ start feature bootstrap only when feature is requested

Terminal / ChatAI / Editor / Build
  └─ request only required capabilities and await readiness off Main
```

Android 系统 SplashScreen 只覆盖启动窗口到 Activity 首帧之间的时间；不应保留一个仅做 Activity 跳转的 SplashActivity，也不应通过固定延时或 KeepOnScreenCondition 掩盖 Application 阻塞。

## 6. 实施顺序与验收标准

### Phase A — 先修正确性和主线程阻塞

- [ ] 从基础私有目录阶段移除外部 PROJECTS_DIR 创建；只在 Project Manager 请求时创建。
- [ ] Onboarding 的 JDK/SDK 检查、权限检查、持久化锚点采集全部迁入 IO；合并重复检查。
- [ ] Launcher 启动门禁的 SharedPreferences 和文件锚点验证不在 MainActivity 主线程执行；先画 UI。
- [ ] 为验证流程增加 generation/token，避免旧任务结果覆盖安装完成后的新状态。
- [ ] 对所有 `.join()`、`.get()`、`runBlocking` 和同步文件 API 做调用线程审计。

### Phase B — Environment API 现代化

- [ ] 引入不可变 EnvironmentPaths，静态 File 字段只作 deprecated 兼容层。
- [ ] 引入 EnvironmentCapability 与可观察的 CapabilityState。
- [ ] 将 Java、SDK、NDK、CMake、Protoc、Bash、Kotlin LSP 验证拆分成独立任务。
- [ ] 目录创建只做一次；能力状态成功结果可缓存，按 generation 失效。
- [ ] 统一所有安装/更新/卸载/修复入口的索引失效事件。
- [ ] 移除 fire-and-forget 的 initSecondaryDirs 兼容入口。

### Phase C — Application / Feature bootstrap

- [ ] 追踪 Terminal SessionService 的所有创建路径，保留最小必要的进程引用初始化。
- [ ] 将 Termux shell/runtime 准备移到 Terminal feature。
- [ ] 将 ChatAI Koin/QuickJS 移到 ChatAI feature，保证所有入口经过同一 bootstrap。
- [ ] 按 feature 生命周期注册 EventBus 索引和 Flow bridge。
- [ ] 将 EditorColorScheme 和编辑器资源准备移至 Editor feature。
- [ ] 审计 ThemeManager/BaseIDEActivity 的重复调用与副作用。
- [ ] 审计合并 Manifest Provider、Hilt eager singleton 和第三方 initializer。

### Phase D — 持久化索引与可恢复任务

- [ ] 定义 EnvironmentIndex schema、原子写入和迁移策略。
- [ ] 在安装器/资源提取/切换工具版本时主动失效对应能力。
- [ ] 对 WorkManager 使用唯一 work name、约束、重试和进度状态；只处理可持久化长任务。
- [ ] 索引丢失、损坏、事件遗漏和进程被杀时可安全重建。

### Phase E — 性能与稳定性验收

- [ ] Release merged manifest / Startup Initializer 完整清单。
- [ ] Perfetto：Application 主线程、Provider、Binder、文件 I/O、锁等待、线程调度、首帧。
- [ ] Macrobenchmark：冷启动 TTID、真正交互完成 TTFD、首次打开项目、首次终端、首次 ChatAI、首次 Editor、首次 Gradle 构建。
- [ ] 报告 median/p90，记录设备、系统版本、温度、APK SHA、Git SHA。
- [ ] 比较优化前后冷启动与首次使用延迟；不得把延迟成本转移到首次使用后就算性能提升。
- [ ] 测试进程中断、任务取消、安装失败、权限撤销、工具目录被删除、索引损坏、并发请求和重复初始化。

## 7. 本次审查的边界

已直接检查 PR #652 当前分支的 Environment、StartupStateStore、SdkChecker、IDEApplication、BaseApplication、MainActivity、OnboardingActivity、MainViewModel、ToolsManager、Manifest、相关测试与性能文档。

仍需结合完整调用图和设备 trace 继续检查：

- 合并后的全部 ContentProvider / App Startup Initializer；
- Hilt module 的 eager singleton 和构造副作用；
- Termux SessionService、AM socket server 的所有调用者和进程生命周期；
- EventBus 索引内所有订阅者及首次事件发送点；
- ThemeManager/BaseIDEActivity 的完整调用链；
- Environment 所有 public static File 字段的仓库内调用者；
- SDK/JDK/NDK/CMake/Protoc 所有安装、更新、删除、修复入口；
- 主界面首帧 Fragment/Compose 和资源读取路径。

在这些调用者审查与真机采样完成之前，不宣称 Application 已经达到最小化，也不宣称冷启动/运行时性能已经得到量化改善。
