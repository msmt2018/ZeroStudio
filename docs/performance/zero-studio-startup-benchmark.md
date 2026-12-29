# ZeroStudio 冷启动基准测试与 Baseline Profile

## 目标

为 :core:app 建立可重复的冷启动性能测试。当前用户侧观察到冷启动约 1–3 秒；该数值只是待验证的体验基线，不是 Macrobenchmark 测得的 TTID/TTFD。

测试测量真实 Launcher intent 路径，不用单独 Activity 或 mock screen 代替主应用。

## 已接入内容

- :core:app:baselineprofile：独立 AndroidX Baseline Profile / Macrobenchmark 测试模块。
- ZeroStudioBaselineProfile：从 Launcher 启动应用，采集真实启动热路径，并允许纳入 Startup Profile。
- ZeroStudioStartupBenchmark：使用 StartupTimingMetric + FrameTimingMetric 测量冷启动（无 Profile / 要求 Baseline Profile）与温启动（无 Profile）。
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
- FrameTimingMetric 记录启动期间的帧时长与帧超时，用于定位首屏期间的掉帧；不能只看平均值，应同时查看 p90/p95 与具体 Perfetto trace。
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

## Single-Activity Bootstrap Architecture

The launcher and onboarding routing contract has been superseded by the single-Activity implementation on `feat/single-activity-startup-architecture`.

- `MainActivity` is the only Launcher Activity. `OnboardingActivity` is removed from the application manifest and source.
- First install, interrupted onboarding, completed IDE startup and recovery are root destinations rendered inside MainActivity. No Activity-to-Activity onboarding transition is used.
- The root destination is selected by a state-driven router. Navigation Compose is reserved for feature-internal navigation; it is not the source of truth for installation completion.
- A versioned Preferences DataStore record owns installation phase, integrity version, failure details, onboarding page, completed workflow steps and confirmed toolchain selection.
- Legacy SharedPreferences setup markers are read only during the one-time DataStore migration. Normal startup does not repeat SDK/JDK directory scans or full environment verification.
- A completed installation is committed only after the onboarding workflow and final environment validation succeed. Future schema versions fail closed to Recovery; older supported schemas are migrated before routing.
- The onboarding page index and confirmed toolchain choices are persisted. Process recreation restores the last committed step; background deployment state remains owned by its runtime service rather than by the Activity.
- The root router does not recompose for every onboarding progress write. It changes only when the destination or recovery message changes; the onboarding ViewModel owns step-level UI state.
- `MainViewModel`, recent-project checks and IDE event collection are created only after entering IDE Home. Onboarding ViewModels are created only while the onboarding destination is visible.
- AndroidX SplashScreen is held only while lightweight installation metadata is resolved. Long-lived Flow Event infrastructure starts after the first Compose frame.
- Permission revocation is checked when the protected feature is used or during an explicit recovery/verification operation, not by a full permission scan on every normal launch.

### Startup routing constraints

Persistent state is a cached record of the last successful installation workflow, not a permanent guarantee that all files still exist. Normal launch reads only the small state record and routes directly to IDE Home. Targeted component verification belongs to explicit repair, installation completion, or the feature that needs the component. A damaged or unsupported metadata record routes to Recovery rather than silently masquerading as a new installation.

The `IDEDocumentsProvider` remains a lightweight provider: its `onCreate()` does not initialize IDE features. The app-level `TermuxRuntimePaths` provider is initialized from the application context; it publishes paths only and does not create or scan runtime directories.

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
