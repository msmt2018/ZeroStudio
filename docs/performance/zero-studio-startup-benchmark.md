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
