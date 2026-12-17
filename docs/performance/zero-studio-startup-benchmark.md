# ZeroStudio 冷启动基准测试与 Baseline Profile

## 目标

为 :core:app 建立可重复的冷启动性能测试。当前用户侧观察到冷启动约 1–3 秒；该数值只是待验证的体验基线，不是 Macrobenchmark 测得的 TTID/TTFD。

测试测量真实 Launcher intent 路径，不用单独 Activity 或 mock screen 代替主应用。

## 已接入内容

- :core:app:baselineprofile：独立 AndroidX Baseline Profile / Macrobenchmark 测试模块。
- ZeroStudioBaselineProfile：从 Launcher 启动应用，采集真实启动热路径，并允许纳入 Startup Profile。
- ZeroStudioStartupBenchmark：使用 StartupTimingMetric 对比无 Profile 与要求 Baseline Profile 的编译模式。
- IDEApplication：为 attachBaseContext、BaseApplication、Terminal Runtime、Locale、Koin、QuickJS、EventBus、Flow bridge、Theme、EditorColorScheme 添加稳定 Perfetto trace section。
- MainActivity：为 Activity 基础初始化和最近项目检查添加 trace section。

Trace section 只暴露同步阶段的耗时边界，不会自动优化该阶段；必须结合 Perfetto 主线程、Binder、I/O、锁等待和调度切片分析。

## 构建与采集

在已连接的物理 Android 设备上执行。设备应安装可正常启动的 Release 构建；首次生成 Profile 的设备应完成 ZeroStudio 引导，以覆盖进入 MainActivity 的路径。

```bash
./gradlew :core:app:assembleRelease
./gradlew :core:app:generateReleaseBaselineProfile
./gradlew :core:app:baselineprofile:connectedBenchmarkReleaseAndroidTest
```

如果当前 Android Gradle Plugin / Baseline Profile Gradle Plugin 组合暴露的生成任务名称不同，先运行 ./gradlew :core:app:tasks --all，查找 generate.*BaselineProfile 对应任务，不要手动创建或伪造 profile 文件。

## 测试协议

1. 使用同一台 ARM64 真机、同一 Android 版本、同一 Release APK、同一签名和相同系统动画设置。
2. 记录电量、温度和后台负载；测试期间避免热节流。
3. 每个编译模式至少执行 10 次冷启动；报告 median、p90、min/max，不只报告单次最好值。
4. 分别采集 CompilationMode.None() 与 CompilationMode.Partial(BaselineProfileMode.Require)。
5. 额外做 warm/hot startup 对照，但不要混入 cold startup 样本。
6. 记录设备型号、SoC、RAM、Android build fingerprint、APK versionCode、Git SHA、Profile SHA、温度和测试日期。

## 指标解释

- StartupTimingMetric 当前用于 TTID（Time To Initial Display）：系统启动流程到应用首帧显示。
- TTFD（Time To Fully Drawn）必须在主界面真正达到可交互状态后调用 reportFullyDrawn() 才能可靠测量。当前先不伪造 TTFD，也不把 startActivityAndWait() 返回时间当成 TTFD。
- Perfetto trace 中的 App.* 和 MainActivity.* 区段用于分离 Application / Activity 同步执行成本。
- Baseline Profile 只能减少启动热路径代码的解释执行/JIT 等成本；不能消除同步文件 I/O、目录扫描、子进程启动、Binder 等待、锁竞争、Provider 初始化或人为 Splash 等待。

## 优化顺序

1. 先跑基准并保存原始 Macrobenchmark JSON / Perfetto trace。
2. 以主线程 critical path 为准优化 IDEApplication 和启动 Activity；不能仅凭某个函数 wall-clock 时间就将其移到后台。
3. 将 Terminal Runtime、SDK/JDK 探测、QuickJS native load、ChatAI Koin feature graph、编辑器配色和索引等按依赖关系改为按需初始化；必须验证首次打开对应功能时的 ready 状态、失败重试和并发幂等。
4. 评估移除 SplashActivity 中转和 Onboarding 同步环境探测；路由变更必须覆盖首次安装、已完成引导、权限撤销、SDK 缺失和升级场景。
5. 生成并提交真实 Baseline Profile；同时评估 Startup Profile / R8 优化，不得将其当成 I/O 优化替代品。
6. 每次改动后重复相同基准；只有 TTID/TTFD 中位数和 p90 有可重复改善、且启动后关键功能无回归，才接受优化。

## 当前限制

- 已接入测试代码与 trace section，但尚未在 ARM64 真机运行。
- 尚未生成真实 Baseline Profile 文件；必须由设备测试任务采集。
- 当前 Macrobenchmark 只报告 TTID；TTFD 需在主界面真实首屏完成点补充 reportFullyDrawn() 后再纳入。
- CI 构建成功不能替代物理设备性能测量。

## Launcher 路由与持久化环境就绪状态

启动路由已调整为由 MainActivity 直接承接 Launcher intent，不再创建 SplashActivity：

- 已完成 Onboarding 的用户：MainActivity 读取一个 SharedPreferences completion marker、schema version，以及两个持久化环境锚点（精确的 JDK java executable 和 SDK component directory）。只执行固定数量的文件元数据/权限检查，不枚举 JDK 目录、不扫描 SDK 包目录、不遍历文件树。
- 首次安装或 marker 缺失/过期/关键锚点失效：MainActivity 只负责启动 OnboardingActivity 并 finish；不会创建 ViewModel、扫描项目或启动主界面观察者。
- Onboarding 完成时才执行完整 JDK/SDK 检查，并持久化 marker 和锚点。只有完整检查成功才允许进入 MainActivity。
- 普通启动不再执行 Onboarding 的权限枚举。权限是可由用户在系统设置中随时撤销的动态授权，应在实际使用受保护功能时检查并引导授权，而不是每次启动都把用户送回 Onboarding。
- OnboardingActivity 不再在每次 onResume 重复完整环境检查；用户显式完成引导、SDK 安装完成回调时才执行完整检查。
- marker 带 schema version。未来改变最低工具链要求时递增 schema，令旧状态失效并重新执行必要检查。
- `StartupStateStoreTest` 覆盖 marker 缺失、锚点存在、JDK/SDK 锚点丢失、schema 过期和显式失效。

### 启动路由约束

持久化 marker 不是永久信任凭据。它只缓存上次成功验证的结果；启动时检查两个精确锚点是否仍然存在且可用。完整 SDK inventory、JDK 目录枚举、权限清单和工具版本验证只在首次引导、工具链安装/修复或对应功能确实需要时执行。

Android 的 Application.onCreate 必须在 Launcher Activity 创建之前完成。SplashActivity 无法并行等待 Application 启动；保留 Splash 中转只会在 Application 已完成后再增加一次 Activity 创建/切换。因此直接 MainActivity Launcher 是正确的结构简化，但 Application 内的同步工作仍需独立拆分和延迟。

## Environment staged preparation architecture

`Environment.init(context)` is now a path-publication operation, not a filesystem initialization transaction.

### Stage 0 — synchronous path publication

- Resolve `File` path values from the application context.
- Publish only the minimal JVM home properties (`user.home`, `android.home`, `ANDROID_HOME`) needed by generic startup consumers.
- Do not call `exists()`, `isDirectory()`, `mkdirs()`, `setExecutable()`, enumerate children, create files, or even enqueue filesystem work.
- Publish `INITIALIZED` only after all path fields are assigned.
- The Application startup path does not request any Environment preparation future.

### Stage 1 — base directory creation queue (feature-triggered)

Only a feature that needs disk-backed private Environment paths requests this stage. A dedicated single-thread executor creates `usr`, `home`, `.androidide`, `tmp`, `bin`, and `lib`. It does not touch the external projects root. Project Manager alone requests `ensureProjectsDirectoryAsync()` when the user opens project storage; scoped-storage failure is isolated from private toolchain preparation.

### Stage 2 — toolchain metadata queue

A dependent task runs after directory creation:

1. Publish toolchain-specific JVM properties.
2. Probe/repair executable metadata for Java, Bash, CMake, Ninja and Protoc.

Directory creation and executable validation are distinct Perfetto sections and distinct queue tasks. Neither runs on the launcher thread.

Repeated callers share the same in-flight `CompletableFuture`. Failures clear the cached future so a later feature request can retry. The worker uses Android background thread priority. No caller should join this future from the main thread.

### Stage 3 — secondary directories

Less frequently used directories (Realm DB, Compose, Ktlinc, plugins, Kotlin LSP, server config, editor UI and AndroidIDE properties file) are created by a dependent background stage. This stage is not a launcher prerequisite.

### Feature readiness barriers

- `ToolsManager` waits for Stage 3 inside its existing tooling worker before extracting assets and initializing toolchains.
- Gradle build request preparation waits for Stage 2 inside the build-request worker before the first process launch.
- Launcher and Application code never request or wait for these stages.
- Project Manager awaits `ensureProjectsDirectoryAsync()` on its IO dispatcher when it opens project storage.
- Existing `mkdirIfNotExits` remains a synchronous low-level utility for feature-owned operations; callers must use it only from an I/O/worker context. New startup code must use the asynchronous preparation API.

### Test coverage

`EnvironmentPreparationTest` verifies base directory completion, concurrent request coalescing, and secondary-stage dependency ordering. The tests validate pipeline completion and filesystem results; they do not substitute for Macrobenchmark/Perfetto measurements on ARM64 hardware.

### Remaining design constraint

Public static `File` fields are retained for source compatibility. They are path descriptors, not proof that the corresponding path exists. Consumers that need a directory or executable must await the relevant preparation future off the main thread or perform a feature-specific readiness check. The next refactoring can migrate these globals to an immutable `EnvironmentPaths` value object and typed capability readiness states.


Additional caller-path cleanup:
- Gradle debug logger init-script creation (including tmp/plugin directory access) now runs inside the existing build worker rather than synchronously in `executeTasks()`.
- Ktfmt directory resolution is now a pure path operation; its directory is created only inside the `Dispatchers.IO` download/install stage.
- Legacy synchronous `mkdirIfNotExits`, `createFileIfNotExists`, and `setExecutable` helpers are explicitly marked `@WorkerThread`.


## Follow-up architecture audit (2026-12-17)

The deeper review is documented in [zero-studio-startup-architecture.md](./zero-studio-startup-architecture.md). It supersedes any implication above that the current launcher gate is fully non-blocking: `StartupStateStore.isSetupComplete()` still reads SharedPreferences and performs three filesystem metadata checks synchronously from `MainActivity.onCreate()`; Onboarding also still performs synchronous JDK/SDK discovery. These are identified for the next implementation phase and must be moved to IO before claiming a non-blocking startup gate.

The base directory stage was corrected so it no longer attempts to create `PROJECTS_DIR`; a regression test verifies that project storage is created only after the explicit Project Manager request.

The current Environment futures still do not constitute a persistent capability index. In particular, successful directory futures can become stale after external deletion, and toolchain validation currently re-runs after its in-flight future is cleared. Typed capability state, generation-based invalidation and a durable index remain planned work.
