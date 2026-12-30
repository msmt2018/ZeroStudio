# ZeroStudio Compose Onboarding / Settings / About 全量重构计划

> 状态：实施基线（2026-12-18）
> 目标分支：`feature/compose-onboarding-settings-rebuild`
> 规范：Jetpack Compose + Material 3；Screen 独立文件；Activity 仅负责 Android 生命周期、Window、Compose 容器与系统入口。

## 1. 重构目标与不可变约束

1. Onboarding 必须严格按 **欢迎 → 权限申请 → 终端初始化 → SDK 工具链安装 → MainActivity**。
2. 参考 HTML/Kotlin 是视觉、布局、动效、文案和交互的验收依据。不得用“相似设计”替代，不得擅自删减、重排或改造交互。
3. 全局 Theme、ColorScheme、Typography、Shapes、Design Tokens、通用控件和大屏适配 API 归入 `core/common`。
4. 每个完整 Screen 一个 Kotlin 文件；可复用 UI 组件独立文件；ViewModel、状态、UseCase、Repository 分层，不把页面、业务和状态塞进单文件。
5. Activity 不持有页面状态、不构建 UI、不承载业务；不得用 Fragment + ComposeView 包装 Compose Screen。
6. 终端初始化、RootFS、会话、命令、终端设置和生命周期能力复用 `terminal:app`，禁止在 core/app 复制终端执行引擎。
7. 每个设置项必须有真实行为、持久化、正确的作用域和测试；没有执行逻辑的入口必须删除或实现，不能保留“空设置”。
8. 迁移期间保持用户已有设置值、模板元数据、项目数据、SDK 状态兼容。删除旧代码前先迁移调用点和数据。
9. 性能优先：首帧不做磁盘扫描/RootFS探测/SDK枚举；IO 放 Dispatchers.IO；状态使用 StateFlow；避免每帧分配、无界重组、阻塞主线程和重复昂贵计算。

## 2. 设计源与权威顺序

同一功能出现冲突时按以下优先级决策：
1. `docs/Development-Plan/Jetpack-compose-UI-screens/onboarding/` 内具体页面 HTML、配套 Kotlin 和完整交互规范；
2. `docs/Development-Plan/Jetpack-compose-UI-screens/settings/` 与 `about/` 中对应 HTML/Kotlin；
3. `material_3_adaptive_design_system.md`、`jetpack_compose_material_3_kotlin.md`、`zerostudio.md`、`zerostudio_jetpack_compose_kotlin.md`；
4. 本计划中的工程约束；
5. Android 官方 API 文档。
参考源的具体尺寸、排版、色彩、圆角、层级、动效时长、交互触发条件应整理为实现 checklist，不得凭感觉调整。

## 3. 目标架构

### 3.1 分层

- **Presentation**：Screen、可复用组件、UiState、UiAction、ViewModel；只渲染状态并派发意图。
- **Domain**：UseCase、业务规则、模型、Repository 接口；不依赖 Android View 或 Compose。
- **Data / Platform**：DataStore、SharedPreferences 迁移、系统权限、应用信息、文件系统与 terminal:app 接口适配。
- **Common UI**：主题、Design Tokens、响应式布局、通用控件、导航/返回手势辅助 API。
- **Feature boundary**：Onboarding、Settings、Personalization、About 分别隔离；终端与 SDK 执行交给现有模块。

### 3.2 状态流

单向数据流：`UserAction → ViewModel → UseCase/Repository → StateFlow<UiState> → Screen`。
- 事件使用 Channel/SharedFlow（一次性 Snackbar、导航、系统 Intent）。
- UI 状态使用不可变 data class。
- 可恢复状态用 SavedStateHandle；长期偏好用 DataStore；不把运行时连接状态写入持久化偏好。
- 权限状态每次 onResume 重新核对，不能只记“用户点过授权”。

## 4. Onboarding 流程规划

### 4.1 页面和行为

| 顺序 | Screen | 必须行为 | 完成条件 |
|---|---|---|---|
| 01 | Welcome | 精确复刻欢迎 HTML；能力入口、主题切换、触觉反馈、页头进度与下一步 | 用户主动继续 |
| 02 | Permissions | 展示权限用途、逐项请求、拒绝/永久拒绝/系统设置跳转、返回后刷新状态 | 必需权限满足；可选权限可跳过 |
| 03 | Terminal Initialization | 从 terminal:app 获取 RootFS/安装/下载/会话状态；按用户选择动态显示 RootFS 类型、镜像、安装、启动等控件；支持重试/日志/取消 | 所需 RootFS 可用且会话已就绪 |
| 04 | SDK Toolchain | 在终端可用后检查 SDK/JDK；展示缺失项、安装源、版本和进度；SDKMAN 与 Java 版本发现/安装通过 terminal:app 执行 | 必需工具链已满足或用户明确采用可延后策略 |
| 05 | MainActivity | 写入原子化完成标记，启动主界面并清理 onboarding back stack | 不可提前跳过必需步骤 |

### 4.2 终端初始化动态控件

UI 必须由 `TerminalInitializationUiState` 驱动，不以多个互相冲突的 Boolean 控件状态拼装：
- `Checking`：只显示探测状态和取消（若底层可取消）。
- `NoRootfs`：显示可用发行版/安装方式。
- `Downloading`：显示下载进度、速率、已完成量、取消。
- `Extracting`：显示解包/配置阶段，避免伪造百分比。
- `ReadyToStart`：显示启动会话动作。
- `StartingSession`：显示会话启动状态。
- `SessionReady`：显示终端摘要、继续按钮及可选打开终端操作。
- `Failed`：显示错误摘要、可复制日志、重试；不显示不适用的安装控件。
所有命令均走 terminal:app 的 session/command API；禁止在 Compose 点击回调中直接启动 shell 进程。

### 4.3 SDK/JDK 与终端的边界

- 终端页面负责 RootFS、会话与 shell 环境就绪。
- 工具链页面负责 SDK/JDK 安装计划和展示。
- JDK 安装命令必须在已经就绪的终端 RootFS 会话执行；不得在 Android 主进程执行 apt/curl/sdk。
- SDK/JDK 探测采用显式刷新或后台任务；不在首次 Compose 组合期间执行。
- 终端断开时禁用安装动作并显示恢复入口；安装期间进度来自真实命令输出/任务状态。

## 5. Settings 信息架构

最终导航由真实功能分组生成，建议分类如下（需逐条对照现有设置和设计 HTML）：

1. **个性化**：颜色模式（系统/白昼/深色）、动态取色、主题预设、Monet、AMOLED、强调色、字体/字号、圆角/密度、动画偏好、预测性返回的应用内动画选项。
2. **界面与工作区**：语言、导航/工具栏、布局密度、窗口/大屏行为。
3. **编辑器**：字体、字号、Tab、自动保存、换行、光标、选区、语法高亮、补全、格式化、诊断等；每项绑定真实 editor API。
4. **代码智能**：语言服务器、补全、诊断、索引、语法树、缓存与性能选项；无实现的开关不显示。
5. **终端**：全部迁移到 `terminal:app` 的正式设置 API；core/app 不重复提供主题、字体、Shell/RootFS 等重复设置。
6. **项目与模板**：保留应用名称、applicationId、模板列表布局/列数。默认值与现有数据兼容；修改后接入模板创建和生成流程。
7. **构建与运行**：Gradle、SDK、JDK、构建输出、运行目标；与 SDK manager 实际逻辑绑定。
8. **隐私与遥测**：统计、诊断、崩溃报告等；明确用途和数据范围。
9. **开发者选项**：日志、性能诊断、调试工具；默认关闭高成本项。
10. **关于**：独立 About Screen；版本、构建信息、许可、贡献者、链接与复制操作必须可用。

### 5.1 设置项审计表

对每个旧设置登记：`key / title / owner module / storage / read path / write path / runtime consumer / migration / test`。
分类结果：
- KEEP：已有真实行为，迁移 UI 后保持行为；
- MOVE：由 core/app 迁移到 terminal:app 或所属 feature；
- MERGE：重复设置合并为单一来源；
- IMPLEMENT：有 UI 无行为，补齐业务；
- REMOVE：无效、过时、重复且无兼容价值；
- DEFER：依赖未完成，必须隐藏入口并记录依赖，不允许展示虚假开关。
移除前先搜索所有 key 和调用点，提供旧 key 迁移，不直接清空用户偏好。

## 6. About 页面

按 About HTML/Kotlin 逐项复刻。独立 Screen；版本号、versionName/versionCode、build type、commit/build info、许可列表、开源致谢、项目链接、复制诊断信息、贡献者入口均需绑定真实数据和动作。禁止 Activity 内手工拼接 UI。

## 7. core/common 公共 Compose API 文件地图

目标路径（按当前包名 `com.zerostudio.idea.common.compose`）：

```
core/common/src/main/java/com/zerostudio/idea/common/compose/
├── theme/
│   ├── ZeroStudioTheme.kt
│   ├── ZeroStudioThemePreferenceStore.kt
│   ├── ZeroStudioVisualTokens.kt
│   └── deviceconnection/
│       ├── DeviceConnectionTheme.kt
│       ├── DeviceConnectionColors.kt
│       └── DeviceConnectionComponents.kt
├── adaptive/
│   ├── ZeroStudioAdaptiveInfo.kt
│   ├── ZeroStudioAdaptiveLayout.kt
│   ├── ZeroStudioAdaptiveNavigation.kt
│   ├── ZeroStudioTwoPaneLayout.kt
│   ├── ZeroStudioFoldableInfo.kt
│   └── ZeroStudioContentConstraints.kt
├── navigation/
│   ├── ZeroStudioPredictiveBack.kt
│   ├── ZeroStudioBackNavigation.kt
│   └── ZeroStudioNavigationTransitions.kt
├── components/
│   ├── LiquidGlassSurface.kt
│   ├── LiquidGlassWell.kt
│   ├── SquircleProgressButton.kt
│   ├── ZeroStudioPreferenceCard.kt
│   ├── ZeroStudioSectionHeader.kt
│   ├── ZeroStudioAdaptiveDialog.kt
│   └── ZeroStudioLoadingContent.kt
└── motion/
    ├── ZeroStudioMotionTokens.kt
    └── ZeroStudioMotionSpecs.kt
```

common 只放真正跨 feature 复用的视觉/布局/API；不放 onboarding 专属文案、设置业务规则或 Android app 的 ViewModel。

## 8. core/app 目标源码文件地图

```
core/app/src/main/java/com/zerostudio/idea/
├── activities/
│   ├── MainActivity.kt                 # Android 入口、生命周期、setContent
│   ├── OnboardingActivity.kt            # 生命周期、setContent、完成后 finish
│   ├── SettingActivity.kt                # ComposeBaseActivity 设置宿主
│   └── AboutActivity.kt                 # 生命周期、setContent
├── feature/onboarding/
│   ├── presentation/
│   │   ├── OnboardingRoute.kt
│   │   ├── OnboardingFlowScreen.kt
│   │   ├── OnboardingWelcomeScreen.kt
│   │   ├── OnboardingPermissionsScreen.kt
│   │   ├── OnboardingTerminalScreen.kt
│   │   ├── OnboardingToolchainScreen.kt
│   │   ├── OnboardingCompleteScreen.kt
│   │   ├── OnboardingViewModel.kt
│   │   ├── OnboardingUiState.kt
│   │   ├── OnboardingAction.kt
│   │   └── components/
│   │       ├── OnboardingHeader.kt
│   │       ├── OnboardingAmbientBackground.kt
│   │       ├── PermissionRow.kt
│   │       ├── TerminalStageCard.kt
│   │       └── ToolchainPackageRow.kt
│   ├── domain/
│   │   ├── OnboardingRepository.kt
│   │   ├── CompleteOnboardingUseCase.kt
│   │   └── ObserveOnboardingReadinessUseCase.kt
│   └── data/
│       ├── DefaultOnboardingRepository.kt
│       ├── AndroidPermissionGateway.kt
│       └── TerminalAppOnboardingGateway.kt
├── feature/settings/
│   ├── presentation/
│   │   ├── SettingsRoute.kt
│   │   ├── SettingsNavigationHost.kt
│   │   ├── SettingsHomeScreen.kt
│   │   ├── SettingsCategoryScreen.kt
│   │   ├── SettingsViewModel.kt
│   │   ├── SettingsUiState.kt
│   │   ├── SettingsAction.kt
│   │   └── components/
│   │       ├── SettingsCategoryCard.kt
│   │       ├── SettingsPreferenceRow.kt
│   │       └── SettingsSearchField.kt
│   ├── personalization/
│   │   ├── PersonalizationScreen.kt
│   │   ├── PersonalizationViewModel.kt
│   │   ├── PersonalizationUiState.kt
│   │   ├── ColorModeSection.kt
│   │   ├── ThemePresetSection.kt
│   │   ├── DynamicColorSection.kt
│   │   ├── TypographySection.kt
│   │   ├── MotionSection.kt
│   │   └── PredictiveBackPreference.kt
│   ├── project/
│   │   ├── ProjectSettingsScreen.kt
│   │   ├── TemplateIdentitySection.kt
│   │   └── TemplateLayoutSection.kt
│   └── data/
│       ├── SettingsRepository.kt
│       ├── SettingsDataStore.kt
│       └── LegacyPreferencesMigration.kt
├── feature/about/
│   ├── AboutScreen.kt
│   ├── AboutViewModel.kt
│   ├── AboutUiState.kt
│   ├── AboutAction.kt
│   └── components/
│       ├── AboutHeader.kt
│       ├── AboutVersionCard.kt
│       ├── AboutLinksSection.kt
│       └── OpenSourceLicensesSection.kt
└── platform/
    ├── permissions/
    └── settings/
```

说明：文件地图是目标拆分边界，不代表所有文件已经创建。若现有真实模块/类已有稳定职责，优先迁移并改名，不复制第二套实现。

## 9. 旧源码迁移与移除清单

### Onboarding
- 盘点并迁移 `activities/OnboardingActivity.kt`、`fragments/onboarding/*`、`OdSdkToolInstallFragment`、相关 ViewModel、XML、Navigation graph、strings/drawables。
- 移除 Fragment、FragmentTransaction、ComposeView、ViewBinding、旧 AppIntro/Slide UI 依赖（确认不再被其它功能引用后）。
- 将权限、RootFS、终端会话、SDKMAN/JDK 安装逻辑提取为可测试的 gateway/use case。
- 检查 MainActivity 启动门禁、StartupStateStore，完成标记只在全部必需步骤成功后写入。

### Settings / About
- 盘点 `SettingActivity`、`IDEPreferencesFragment`、`IPreference*`、`*PrefExts.kt`、旧 XML preference 布局、`AboutActivity` 和相关 adapter。
- 每个 key 做迁移登记；新 Compose UI 先接旧 Repository/存储，确认等价后再移除旧 Preference Fragment 体系。
- 终端设置以 terminal:app 为唯一来源；删除 core/app 重复项。
- 关于页面旧 Activity 的数据/Intent/复制逻辑迁移到 About ViewModel/Action，再移除旧 ViewBinding/RecyclerView。
- 清理未使用 strings/drawables/layout/navigation entries、依赖和 manifest 声明。

### Theme / Style

当前主题实现已收敛到 `core/common/.../common/compose/theme`；`ComposeBaseActivity` 根环境由 `common.app.ComposeActivityThemeController` 应用主题。app UI 不再拥有主题包装器或暗色模式 CompositionLocal。旧 DataStore 主题模式/动态取色设置在 `ZeroStudioThemePreferenceStore` 首次观察时迁移到唯一 SharedPreferences 源，迁移后不再使用旧 `common.ui.theme` 实现。
- 清点 `IThemeManager`、`IDETheme`、`ThemeManager`、AppCompatDelegate 夜间模式、旧 XML Theme/Style、动态颜色与 Monet 适配。
- 新 Compose Theme 成为 Compose UI 的唯一颜色/排版/形状来源；旧主题数据先做迁移映射。
- 传统 View 页面未迁移前使用明确的兼容桥接，不能提前删除旧主题实现。
- 全部 Compose 页面迁移后移除旧主题管理器与冗余 XML style；保留 Android Window 必需的基础 Theme（启动、系统栏、Splash 等）。

## 10. 预测性返回设计与设置项

### 10.1 设置项语义
- `predictive_back_enabled`：是否启用 ZeroStudio 自定义的应用内返回进度动画/导航过渡。
- 默认开启；若系统/导航库支持则使用默认行为。
- 关闭只禁用自定义 progress-driven 动画，不关闭 Android 系统手势、不禁用系统返回桌面/跨 Activity 动画。
- Android 13/14 的系统级动画受开发者选项控制；应用设置不能替代系统开关。
- 设备/API 不支持时显示能力说明，不显示虚假的“已开启系统动画”。

### 10.2 API 策略
- Navigation Compose >= 2.8.0 时优先使用其原生 predictive back 支持。
- Material3 >= 1.3.0 的 SearchBar、ModalBottomSheet、Drawer 等优先使用组件内置行为。
- 仅对自定义面板/自定义转场使用 `PredictiveBackHandler`，收集 Flow 进度时更新轻量状态；取消时恢复起始状态并重新抛出 CancellationException。
- 不在根 Activity 无条件拦截返回；优先处理应用内可关闭的局部层级，空栈时交还系统。
- 手势状态只在内存，不写 DataStore；偏好使用 DataStore。

## 11. 性能、流畅度与响应要求

- 首帧：不进行 RootFS、SDK、JDK、权限全量枚举或文件扫描；只读轻量持久化状态。
- IO：所有文件、网络、包管理、终端命令、数据库操作离开 Main dispatcher。
- UI：LazyColumn/LazyVerticalGrid；稳定 key；不可变 UiState；避免在 Composable 内创建大型集合、正则、格式器和重复排序。
- 动画：使用官方动画 API；进度动画仅更新必要 Modifier/graphicsLayer 属性；避免每帧触发全屏重组。
- 图片/模糊：按设备性能/窗口尺寸控制 blur 半径与采样；不对大面积动态层叠无节制使用实时 blur；低端设备允许降级但不改变布局。
- 终端输出：限流/批量合并 UI 更新，保留完整日志到文件，不把每个字节事件直接写 Compose state。
- 性能基线：Macrobenchmark 启动与滚动；JankStats/FrameTiming；Baseline Profile；Perfetto 检查主线程阻塞和过度绘制。
- 目标：滚动/手势动画以设备刷新率稳定运行；无可见掉帧、输入延迟、主线程磁盘 IO、重复任务或内存泄漏。

## 12. 测试与验收

### 单元测试
- Onboarding 状态转换、完成门禁、权限结果映射、RootFS/Session 故障恢复。
- SDK/JDK 版本解析、安装任务状态、偏好迁移。
- Settings 每个设置 key 的读写与 runtime consumer 绑定。

### Compose UI 测试
- 每个 HTML 页面尺寸/层级/文案/控件/交互逐项核对。
- 权限拒绝/永久拒绝、终端安装中断/失败/重试、工具链缺失/安装失败。
- 设置开关立即生效、重启后持久化、主题切换无闪屏。
- Predictive back 完成/取消/嵌套层级/抽屉/弹窗/根页面。

### 设备矩阵
- 小屏手机、普通手机、横屏、折叠屏闭合/展开/半开、平板、桌面窗口、多窗口。
- API 级别覆盖 Android 13、14、15+；真实手势导航与三键导航。
- 低内存/低刷新率设备验证降级策略。

### 发布门槛
- Debug APK 构建成功；Lint/静态检查通过。
- 所有旧设置 key 有明确迁移/保留/删除结论。
- 不存在空设置入口、重复终端设置、Fragment 包装 Compose Screen。
- 关键 UI/UX 与 HTML 逐项核对通过；性能测试无新增明显 jank。
- 未完成项必须标注，不得以“界面已搭建”宣称完整迁移。

## 13. 分阶段执行计划

| 阶段 | 交付物 | 完成标准 |
|---|---|---|
| P0 基线盘点 | 旧源码清单、HTML 对照表、设置 key 审计、模块依赖图 | 所有旧入口和调用点有归属 |
| P1 公共基础 | Material3 Theme、tokens、adaptive、motion、predictive-back API | common 可独立编译/测试 |
| P2 Onboarding | 四个独立 Screen、ViewModel/UseCase/Gateway、terminal 集成 | 状态闭环和真实安装流程 |
| P3 Settings | 导航、分类、个性化、项目模板、终端设置边界 | 每个设置项可用、持久化 |
| P4 About | 关于页和所有真实操作 | HTML 对照通过 |
| P5 旧体系清理 | Fragment/XML/旧主题/无效设置/重复入口清理 | 无旧调用、兼容数据迁移完成 |
| P6 适配与优化 | 大屏/折叠屏、返回手势、Macrobenchmark | 设备矩阵通过 |
| P7 发布验收 | 构建、测试、性能报告、变更清单 | 可回滚、可追溯、无未声明缺口 |

## 14. 参考文档

- `docs/Development-Plan/Jetpack-compose-UI-screens/onboarding/`
- `docs/Development-Plan/Jetpack-compose-UI-screens/settings/`
- `docs/Development-Plan/Jetpack-compose-UI-screens/about/`
- `docs/Development-Plan/Jetpack-compose-UI-screens/material_3_adaptive_design_system.md`
- `docs/Development-Plan/Jetpack-compose-UI-screens/jetpack_compose_material_3_kotlin.md`
- `docs/Development-Plan/Jetpack-compose-UI-screens/zerostudio.md`
- `docs/Development-Plan/Jetpack-compose-UI-screens/zerostudio_jetpack_compose_kotlin.md`
- https://developer.android.com/develop/ui/compose/system/predictive-back-setup
- https://developer.android.com/develop/ui/compose/system/predictive-back
- https://developer.android.com/develop/ui/compose/system/predictive-back-progress
- https://developer.android.com/develop/ui/compose/system/predictive-back-test
