# core/common — Jetpack Compose BaseActivity 开发规范

> **文档状态：目标设计与开发要求 / 待实施和验证**  
> 本文定义 ZeroStudio 公共 BaseActivity 的重构目标。不是现有代码能力清单，也不授权直接复用根目录 `editor/` 下的旧 Activity 源码。

## 1. 目标

将 `core/common` 中的 BaseActivity 重构为面向 Jetpack Compose 的统一 Activity 基类，作为 ZeroStudio 应用级公共能力的**宿主与协调层**。

目标不是简单地把旧 `AppCompatActivity` 改成调用 `setContent {}`，而是建立可组合、可测试、可替换的公共基础设施，减少各 Activity 重复编写主题、系统 UI、窗口适配、语言和事件订阅等代码。

所有新 UI 使用 Jetpack Compose 与 Material 3。BaseActivity 不应承载具体页面业务，也不应成为包含所有逻辑的巨型类。

## 2. 必须统一协调的能力

### 2.1 Compose 宿主与生命周期

- 提供统一的 Compose 内容安装入口和默认主题/根容器接入点。
- 正确关联 Activity、Lifecycle、SavedState、ViewModel 和状态恢复。
- 统一处理配置变化、Activity 重建、进程恢复及 Compose 内容重新创建。
- 避免在 Activity 生命周期之外持有 Activity/Context 强引用。
- Flow/事件收集必须遵循生命周期，页面进入后台时按策略暂停或停止收集。
- 对一次性事件、可恢复 UI 状态和持久化业务状态作出区分。
- 子类只声明页面内容/路由入口及少量明确的页面策略，不重复实现 Compose 初始化样板。

### 2.2 Material 3 主题与全局颜色模式

统一管理全局主题状态，并向整个 Compose 树提供一致的 `MaterialTheme`：

- 跟随系统浅色/深色模式；
- 用户手动选择浅色、深色或跟随系统；
- 全局品牌色/种子色和 Material 3 `ColorScheme`；
- Typography、Shapes 和组件默认样式；
- 主题偏好变化时运行时更新，不要求重启 Activity；
- 主题状态应可持久化，并在进程重建后恢复；
- 系统栏图标明暗、系统栏背景/透明策略应与实际主题协调。

颜色模式必须是明确的状态模型，不应散落在各 Activity 的 if/else 中。

### 2.3 动态颜色提取与回退

- Android 12（API 31）及以上，在用户启用动态颜色时支持 `dynamicLightColorScheme()` / `dynamicDarkColorScheme()`。
- 低于 API 31 或动态颜色不可用时，使用项目定义的静态 Material 3 主题回退。
- 用户关闭动态颜色时必须遵循品牌/用户自定义配色。
- 动态颜色、手动主题模式、AMOLED 模式之间定义明确优先级，避免互相覆盖。
- 对动态颜色结果进行必要的可读性和对比度检查；不能仅因为系统返回颜色就忽略文本/图标可辨识度。
- 不在每个页面重复读取壁纸或创建 ColorScheme。

### 2.4 AMOLED 纯黑模式

- 提供独立的 AMOLED/纯黑模式开关，不将普通深色模式误当作纯黑模式。
- 启用后，对应暗色主题中的指定背景/大面积表面角色使用真正的 `#000000`（或明确规定的纯黑色值）。
- 保留前景文字、图标、分割线、容器层级、状态色和交互状态的可读性。
- 纯黑模式不能导致所有 Surface、Dialog、Popup、BottomSheet 和导航区域失去层次。
- 动态颜色与 AMOLED 模式同时启用时，AMOLED 背景策略应具有清晰且可测试的覆盖规则；强调色仍可保留动态方案。
- 主题预览和截图测试应覆盖普通深色与 AMOLED 两种模式。

### 2.5 窗口信息与自适应布局

BaseActivity 负责统一接入窗口信息，并向 Compose 内容提供可观察的窗口布局状态：

- 使用应用窗口尺寸，而不是设备型号或物理屏幕尺寸作为布局决策依据。
- 监听窗口尺寸、方向、分屏/自由窗口尺寸变化。
- 获取并分发窗口尺寸类别、可用区域、密度和必要的折叠设备姿态/铰链信息。
- 窗口状态变化应触发布局重新计算，不应要求重建 Activity。
- 统一接入 `core/common` 的 Adaptive Layout 公共 API。
- 让各页面使用同一套断点/策略定义，避免每个页面自行发明窗口宽度阈值。

BaseActivity 不负责决定每个页面的具体窗格内容，也不把页面布局写死在基类中。

### 2.6 系统 UI、Edge-to-edge 与 Insets

- 统一接入 Edge-to-edge，兼容目标 SDK 35+ 的系统强制行为。
- 统一配置状态栏、导航栏、对比度/图标明暗和系统栏外观。
- 正确处理 system bars、display cutout、safe drawing、safe gestures、IME 等 Insets。
- Insets 应由 Compose 页面/组件在正确层级消费，避免 BaseActivity 对整个页面重复添加安全区 Padding。
- 支持输入法弹出/收起时的同步布局和动画。
- 处理手势导航、三键导航、横屏、挖孔屏和边到边绘制。
- 避免多个容器重复消费相同 Insets，避免内容被系统栏遮挡或出现双重留白。

### 2.7 本地化与 Locale 管理

- 提供统一的应用语言模式：跟随系统或用户指定语言。
- 语言偏好持久化，并在运行时以受控方式应用。
- 保证 Compose 字符串资源、格式化、日期/数字等本地化行为一致。
- 正确处理 Locale 变化引起的 Activity/资源配置更新和状态恢复。
- 页面不得各自维护互相冲突的语言状态。
- 布局必须适应翻译后更长的文本、RTL 布局方向和字体差异。

### 2.8 事件订阅与应用级事件协调

- 统一接入项目现有事件总线/事件流（先审计现有实现和模块依赖，不重复造轮子）。
- 区分应用级事件、Activity 生命周期事件和页面局部状态。
- 事件订阅必须明确作用域、生命周期和取消时机。
- 避免 Activity 泄漏、重复订阅、重复消费和配置变化导致的重复副作用。
- 一次性事件应有明确消费语义；可恢复状态应通过 StateFlow/状态持有者等状态模型表达。
- 事件模块不应依赖 Compose UI；Compose 层只负责收集并呈现状态。

### 2.9 其他公共能力

在审计现有 `core/common` 后，统一协调适合放在 Activity 公共层的能力，例如：

- 系统 Back 行为与 Predictive Back 接入；
- Activity Result/权限请求的公共封装；
- Window/屏幕方向/键盘状态等平台状态；
- 日志、错误边界和诊断上下文；
- 统一的无障碍基础配置；
- 公共导航宿主或页面根容器接入（若项目导航架构需要）。

不得为了“统一”而把与 Activity 无关的业务逻辑放进 BaseActivity。

## 3. 推荐分层与职责边界

推荐采用“薄 Activity + 可组合根节点 + 独立控制器/服务”的结构。以下为逻辑分层建议，实际包路径应根据 `core/common` 现有结构确定。

| 层 | 职责 | 不应承担 |
| --- | --- | --- |
| BaseActivity | Activity 生命周期、Window/平台入口、Compose 安装、公共协调 | 具体页面 UI、所有主题算法、所有业务事件处理 |
| ComposeAppRoot / AppContentHost | 建立统一 Composition 根、注入主题和全局 CompositionLocal | 直接访问/修改底层存储或业务仓库 |
| ThemeController / ThemeState | 主题模式、动态色、品牌色、AMOLED 和 ColorScheme 计算 | Window Insets 或页面导航 |
| AdaptiveWindowController | 窗口指标、尺寸类别、折叠姿态与布局状态 | 决定某页面的业务窗格内容 |
| LocaleController | 应用语言偏好、Locale 状态和应用策略 | 页面文案硬编码 |
| SystemUiController | Edge-to-edge、系统栏外观、Insets 策略协调 | 页面内容布局 |
| EventCoordinator | 生命周期感知的事件订阅/分发协调 | 把所有事件转为全局可变单例 |
| ActivityCapability / ResultHost | 权限、Activity Result、Back 等平台能力接入 | 页面业务状态 |

逻辑结构示意：

```text
Activity
  └── ComposeBaseActivity
        ├── Window / Lifecycle integration
        ├── SystemUi + Edge-to-edge integration
        ├── AdaptiveWindowController
        ├── LocaleController
        ├── EventCoordinator
        └── setContent
              └── ComposeAppRoot
                    ├── ThemeController -> MaterialTheme
                    ├── Adaptive Environment
                    ├── App-level CompositionLocals
                    └── Screen Content
```

### 3.1 可复用 Adaptive API 放置位置

窗口自适应和流式响应布局应在 `core/common` 提供可复用公共能力，而不是只作为 BaseActivity 私有实现。

建议的概念分层：

- `adaptive/api`：WindowLayoutInfo、WindowSizeClass、LayoutBreakpoint、AdaptiveLayoutPolicy、LayoutConfiguration、ResponsiveLayoutPolicy 等稳定模型/接口；
- `adaptive/compose`：窗口状态 Compose 接入、AdaptiveLayout、ResponsiveFlow/FlowLayout、AdaptiveNavigation 等 Composable；
- `adaptive/platform`：Android WindowMetrics、折叠特征等平台采集适配。

这些名称是设计建议，不表示仓库中已存在同名文件。最终 API 必须避免重复封装官方库已经提供的能力；优先在官方 API 之上补充 ZeroStudio 的统一策略和可复用抽象。

## 4. 推荐公共 API 形态（概念示例）

以下只用于说明调用边界，不是要求照抄的最终源码：

```kotlin
abstract class ComposeBaseActivity : AppCompatActivity() {
    final override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCommonWindowBehavior()
        setContent {
            ZeroStudioAppRoot {
                ScreenContent()
            }
        }
    }

    @Composable
    protected abstract fun ScreenContent()
}
```

实际实现应评估 Kotlin/Compose 对抽象 Composable 成员的兼容性、Activity Result 注册时机、SavedState、主题状态来源和测试替身。ZeroStudio 使用 AppCompatActivity 作为 Compose 宿主是有意的：AppCompatActivity 本身继承 ComponentActivity，仍可通过 activity-compose.setContent 承载 Compose；同时提供 AppCompatDelegate 的应用语言与资源配置集成。这里不是自定义 ComposeActivity 与 AndroidX Activity 的二选一，因为 Jetpack Compose 并未提供独立的 ComposeActivity 平台基类。若抽象 Composable 设计不合适，可采用 final `setContent` + 子类提供 Composable lambda/内容描述的模式。

子类目标使用方式应尽量精简，例如只提供页面内容和必要的页面级配置，不重复调用 `enableEdgeToEdge()`、不重复建立 MaterialTheme、不重复收集全局主题/语言/窗口状态。

## 5. 状态、优先级与配置变化

必须明确以下状态的单一来源：

- ThemeMode：System / Light / Dark；
- DynamicColorEnabled；
- AmoledBlackEnabled；
- BrandSeed/用户颜色配置；
- AppLocale：System / 指定 Locale；
- WindowAdaptiveInfo；
- SystemUi appearance / Insets policy。

主题计算建议采用确定性的优先级：

1. 先解析用户主题模式或系统主题；
2. 决定是否使用动态颜色，若不可用则回退品牌静态配色；
3. 若为 Dark 且启用 AMOLED，则覆盖约定的大面积背景/表面角色；
4. 统一生成 Material 3 ColorScheme、Typography、Shapes；
5. 由统一系统 UI 协调器更新系统栏图标和相关外观。

主题、语言和窗口状态变化必须可观察、可测试，并避免在多个 Activity/Composable 中各自缓存互相矛盾的副本。

## 6. 线程、内存与泄漏要求

- Activity/Window 操作只在合法生命周期和主线程执行。
- I/O、配置持久化、复杂主题资源计算等按需放到合适调度器，不能阻塞主线程。
- 控制器不应永久持有 Activity；需要 Context 时优先使用 Application Context，Window 绑定必须随 Activity 生命周期解绑。
- 所有 Flow collector、回调、监听器和 Window 回调必须在销毁时取消。
- 不使用静态 Activity 实例、全局 Activity Context 或无界事件队列。
- 避免每次重组重新注册平台监听器；使用正确的 remember/DisposableEffect/生命周期收集模式。
- 对窗口/主题/Locale 高频变化做去重，避免无意义重组。

## 7. 测试与验收矩阵

### 7.1 Activity / Lifecycle

- 首次创建、旋转、窗口尺寸变化、前后台切换、进程重建；
- 多 Activity 往返、Activity finish、配置变化后的事件订阅数量；
- Activity 销毁后无 Context/Window/collector 泄漏；
- Back 与 Predictive Back 行为一致。

### 7.2 Theme

- System/Light/Dark 三种模式；
- Android 12+ 动态颜色开/关；
- 不支持动态颜色的平台回退；
- AMOLED 开/关；
- 动态色 + AMOLED + 用户种子色组合；
- Dialog、Popup、BottomSheet、Snackbar、系统栏与主页面颜色一致；
- 文字、图标和交互状态对比度。

### 7.3 Adaptive / Responsive

- Compact / Medium / Expanded；
- 手机、平板、折叠设备；
- 横屏/竖屏、分屏、多窗口、自由窗口连续缩放；
- 折叠姿态和铰链区域；
- 不同字体缩放、超长本地化字符串、RTL；
- 工具栏换行、溢出、滚动和触摸目标尺寸。

### 7.4 System UI / Insets

- Android 15+ edge-to-edge 强制场景；
- Android 14 及以下兼容场景；
- 手势/三键导航；
- 状态栏、导航栏、挖孔和横屏；
- IME 动画与输入焦点；
- safeDrawing/safeGestures/systemBars 不重复消费。

### 7.5 Locale / Events

- 跟随系统和用户指定语言；
- 运行时切换语言与进程恢复；
- RTL 和资源回退；
- 重复订阅、重复消费、取消订阅和生命周期边界；
- 快速页面切换时不出现旧 Activity 收到事件。

**验收要求：** 所有公共能力由公共模块提供；新 Activity 不重复实现基础设施；BaseActivity 保持薄层；状态来源唯一；窗口/主题/语言变化运行时正确反映；无明显泄漏、重复订阅或 Insets 双重留白。

## 8. 实施阶段

1. **现状审计**：检查 `core/common`、`core/app`、现有 Activity 基类、主题管理、事件总线、Locale、系统栏和 Insets 代码，建立重复实现清单。
2. **公共契约**：定义 ThemeState、WindowAdaptiveInfo、LocaleState、SystemUiPolicy 等必要公共模型，确定模块依赖方向。
3. **Compose 根宿主**：建立 ComposeBaseActivity 和 ComposeAppRoot，确保生命周期/状态恢复正确。
4. **主题系统**：接入 Material 3、动态颜色、静态回退、AMOLED 纯黑和系统栏同步。
5. **Adaptive API**：建立公共窗口状态采集和 Adaptive/Responsive Compose 布局能力。
6. **系统 UI**：统一 edge-to-edge、Insets、IME 与 Back 行为。
7. **Locale 与事件**：接入应用语言状态和生命周期感知事件订阅。
8. **逐步迁移调用方**：先迁移测试 Activity，再逐个迁移应用 Activity；移除重复实现。
9. **自动化验证**：建立主题截图、窗口尺寸、Insets、Locale、生命周期和泄漏测试。

## 9. 官方开发资料

以下链接是实现和代码审查时的首要参考。应以当前项目采用的 AndroidX/Compose 版本及官方 API reference 为准，标记为 Experimental 的 API 需显式评估稳定性。

### Compose 与 Activity / 生命周期

- [Jetpack Compose documentation](https://developer.android.com/develop/ui/compose)
- [Lifecycle in Jetpack Compose](https://developer.android.com/develop/ui/compose/lifecycle)
- [State and Jetpack Compose](https://developer.android.com/develop/ui/compose/state)
- [Activity — Android Developers](https://developer.android.com/reference/androidx/activity/ComponentActivity)

### Material 3 / Theme / Dynamic Color

- [Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3)
- [Theming in Compose with Material 3 Codelab](https://developer.android.com/codelabs/jetpack-compose-theming)
- [Material 3 Color Scheme](https://developer.android.com/develop/ui/compose/designsystems/material3#color-scheme)

### Adaptive / Responsive

- [Build adaptive apps](https://developer.android.com/develop/adaptive-apps/guides/get-started-with-adaptive-apps)
- [Adaptive do's and don'ts](https://developer.android.com/develop/adaptive-apps/guides/adaptive-dos-and-donts)
- [Compose Material 3 Adaptive release notes and APIs](https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive)
- [Window size classes](https://developer.android.com/develop/ui/compose/layouts/adaptive)

### Edge-to-edge / Insets / System UI

- [Set up edge-to-edge](https://developer.android.com/develop/ui/compose/system/setup-e2e)
- [About window insets](https://developer.android.com/develop/ui/compose/system/insets)
- [Set up window insets](https://developer.android.com/develop/ui/compose/system/insets-ui)
- [WindowInsets API reference](https://developer.android.com/reference/kotlin/androidx/compose/foundation/layout/WindowInsets)

### Locale / Platform configuration

- [Per-app language preferences](https://developer.android.com/guide/topics/resources/app-languages)
- [Configuration changes](https://developer.android.com/topic/architecture/views/resources/runtime-changes)

### Events / State / Architecture

- [Architecture recommendations](https://developer.android.com/topic/architecture/recommendations)
- [State holders and UI state](https://developer.android.com/topic/architecture/ui-layer/stateholders)
- [Kotlin Flow with lifecycle](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)

## 10. 相关文档

- [新编辑器架构与开发要求](../editor/NEW_EDITOR_ARCHITECTURE.md)
- [Android Developers — Compose](https://developer.android.com/develop/ui/compose)

---

## 11. 扩展的 Activity 平台职责（补充要求）

以下能力属于 Activity 平台协调层的完整性要求。它们不意味着所有实现都必须写进 BaseActivity；应由基类统一接入、由独立组件负责具体实现。

### 11.1 统一任务调度与结构化并发

- Activity 必须有唯一的 Activity-owned SupervisorJob 和统一任务调度入口。
- 提供 Main.immediate、Default、IO 调度入口；禁止子类自行创建无父 Job 的 CoroutineScope。
- 所有 Activity-owned Job 必须在 onDestroy 中取消并等待必要的清理完成；长任务若需要跨配置变化，应迁移到 ViewModel；若需要跨 Activity/进程，则由 Repository/Application/Service 明确持有。
- STARTED/RESUMED 级别的收集器使用 repeatOnLifecycle；STOP 后停止 UI 事件收集，重新 START 后按定义重新订阅。
- 一个子任务失败不能取消无关任务；异常必须进入统一诊断回调，UI 操作回到 Main.immediate。
- 不允许无界重试、无界 Channel、无上限并发或 Activity 退出后仍运行的孤儿任务。
- 对需要并行的子任务提供明确的并发上限、取消策略和超时策略；默认遵循结构化并发。

### 11.2 统一资源所有权与释放

- Activity 绑定的 Window、WindowInsets listener、WindowInfoTracker collector、折叠姿态观察器、系统服务回调、BroadcastReceiver、ContentObserver、传感器监听器、键盘监听器和临时文件句柄必须有明确的所有者。
- 资源注册与释放应成对出现，释放操作必须幂等。
- 优先使用 Lifecycle-aware API；没有生命周期 API 的资源由统一 Disposable/Closeable 注册表托管。
- Activity 销毁后不得保留 Activity、View、Window、ComposeView 或 Activity Context 的静态/单例强引用。
- 配置变化时区分可重建的 Activity 资源与应由 ViewModel 保留的状态，不得重复注册全局观察器。

### 11.3 Activity Result、权限与系统返回

- 所有 Activity Result Launcher 必须在 Activity 至少达到 STARTED 前注册，优先在属性初始化阶段完成注册。
- 结果回调只负责校验平台结果并转交 ViewModel/UseCase，不在回调中堆积业务流程。
- 权限请求必须统一处理已授予、首次拒绝、永久拒绝/不再询问、系统限制和权限撤销状态；不得把权限弹窗直接散落到页面业务组件。
- Back 与 Predictive Back 使用 OnBackPressedDispatcher/平台回调，不再实现或调用已弃用的 Activity.onBackPressed。
- 页面级 Back 行为由生命周期绑定的 callback 管理，Activity 销毁后自动移除；优先级和启用条件必须可观察、可测试。
- 外部 Intent、文件选择、拍照/媒体选择等平台结果均应有类型化契约和失败处理。

### 11.4 系统 UI、IME 与输入焦点协调

- BaseActivity 只建立 Edge-to-edge 和 WindowInsets 的统一入口，不得把 systemBars Padding 全局硬编码到根容器。
- 提供统一的 Insets 状态访问/策略，页面在正确层级消费 systemBars、displayCutout、ime、safeDrawing 和 safeGestures。
- IME 动画、窗口 resize、焦点变化和滚动到可见区域必须保持一致；不得同时使用多套互相冲突的键盘高度计算逻辑。
- 系统栏图标明暗应跟随最终生效的 Material 3 主题，而不是只跟随系统夜间模式。
- 多窗口、自由窗口、横竖屏和窗口连续缩放期间，窗口状态应通过 Compose 状态更新，不应通过强制 recreate 实现布局适配。

### 11.5 多窗口、画中画和窗口能力

- 窗口尺寸以当前 Activity Window 为准，不使用物理屏幕尺寸或设备型号推断布局。
- 统一接入折叠/展开姿态、分屏、自由窗口、画中画状态及窗口焦点状态；页面仅订阅自己需要的能力。
- 窗口状态快照必须去重，避免重复回调导致无意义重组。
- 多 Activity 同时可见时，每个 Activity 的前台任务、Back 行为、IME 和 Window 引用必须彼此隔离。

### 11.6 应用事件与页面事件的边界

- Application 级事件 Runtime 由 Application 持有，Activity 不能启动或关闭全局 Runtime。
- Activity 仅收集当前生命周期可见的事件；事件源优先使用项目 Flow Event 契约。
- 新 Compose Activity 禁止默认注册 Greenrobot EventBus，也不得为了接收主题事件而注册一个没有订阅方法的对象。
- 对仍保留 EventBus 的旧 View Activity，订阅必须显式 opt-in，且注册/反注册必须严格成对。
- 一次性事件必须有明确消费语义；可恢复 UI 状态应建模为 StateFlow/State，不得依赖一次性广播恢复页面。

### 11.7 诊断、错误边界与可观测性

- BaseActivity 为启动、首帧、恢复、窗口变化和销毁提供统一 Trace/日志上下文。
- 任务异常、Activity Result 失败、权限拒绝、Window/Insets 接入失败和资源释放失败必须分类记录。
- 可恢复页面错误交给页面状态模型呈现；不可恢复错误由统一错误处理策略处理，不得静默吞掉 Throwable。
- 日志不得包含访问令牌、凭据、用户文件内容或其他敏感数据。
- 性能诊断至少覆盖首帧时间、主线程阻塞、重组热点、Activity 重建次数、活动 Job 数量和资源注册/释放数量。

### 11.8 无障碍、字体和输入设备

- 统一保留系统字体缩放、显示缩放、触摸目标、键盘 Tab/方向键导航和 TalkBack 语义。
- RTL、超长本地化文本、高对比度/颜色校正和横屏下不得依赖固定宽高。
- 窗口尺寸和字体缩放变化只更新 Compose 状态，不应清空 ViewModel 或用户输入。
- Activity 根节点不得覆盖页面语义树或无障碍焦点。

## 12. 新基类实现约束与当前实施状态

新基类文件为：

- `core/common/src/main/java/com/zerostudio/idea/app/ComposeBaseActivity.kt`
- `core/common/src/main/java/com/zerostudio/idea/app/ActivityTaskScheduler.kt`
- `core/common/src/main/java/com/zerostudio/idea/app/ActivityResourceScope.kt`
- `core/common/src/main/java/com/zerostudio/idea/app/ComposeActivityWindowController.kt`
- `core/common/src/main/java/com/zerostudio/idea/app/ComposeActivityRoot.kt`

实现边界：

- 新基类直接继承 AppCompatActivity。AppCompatActivity 是 ComponentActivity 的子类，Compose 通过 `activity-compose` 的 `setContent` 安装；保留 AppCompatDelegate 的应用语言与资源配置能力，不额外发明 ComposeActivity 平台类。
- `EdgeToEdgeIDEActivity` 保留原源码与继承关系，并标记 `@Deprecated`；仅供尚未迁移的旧 View Activity 维持构建兼容。新 Compose Activity 不得继承或调用它；迁移完成后再另行评估删除。
- Compose Activity 只能由 `ComposeActivityWindowController` 使用 AndroidX `WindowCompat.enableEdgeToEdge(window)` 统一配置 Window，不得复制旧类的 WindowInsets/系统栏实现。
- 仍采用 View 的旧页面可暂时继续继承已 Deprecated 的 `EdgeToEdgeIDEActivity`，以保证迁移期间兼容；新建或已迁移的 View 页面应独立使用 AndroidX Window API，不得让 ComposeBaseActivity 继承旧 View Activity 基类。
- 新基类不继承旧 `BaseIDEActivity`，不提供旧 View 布局绑定，也不自动注册 Greenrobot EventBus。
- 新基类持有 Activity 级任务调度器；STARTED 收集器、WindowInfoTracker 折叠特征观察均受生命周期约束。
- Material 3 主题复用现有 `ZeroStudioThemePreferenceStore` 和 `ZeroStudioTheme`，不重复创建主题持久化机制。
- 窗口尺寸类别通过当前 Compose 根约束计算，并通过 `LocalAdaptiveWindowInfo` 提供给页面；Insets 仍由页面/组件在正确层级消费。
- Activity Result 与 Back callback 提供统一注册入口，具体业务契约仍由子类声明。
- `onBeforeSuperOnCreate`、`onComposeHostCreated` 与 `onActivityResumed` 是唯一允许子类接入对应生命周期阶段的受控 Hook；生命周期入口本身保持 final，避免子类绕过统一资源和状态刷新。
- 新基类及其独立控制器已经包含 Window/Insets、IME、Locale、运行时与特殊权限、Material 3 主题/对比度审计、Flow Event 和启动/首帧诊断的初版实现；在 Gradle 编译、自动化测试和设备矩阵验证完成前，这些能力仍不得标记为最终验收。
- MainActivity 与 SdkManagerActivity 已迁移到 ComposeBaseActivity；其他现有 Activity 仍须在逐项审计其 View/Compose、Window、Insets、主题和生命周期职责后迁移。迁移期间保留 Deprecated 的 EdgeToEdgeIDEActivity，确保未迁移 View Activity 可继续构建。

**变更规则：** 新增或调整 BaseActivity 的公共职责、主题优先级、窗口策略和状态来源时，必须同步更新本文。不得通过在各个 Activity 复制逻辑绕过公共架构。


## 13. MainActivity 与 SettingActivity 的统一主题契约

`ComposeBaseActivity` 是新 Compose Activity 的唯一全局 UI 根入口。其内部 `ComposeActivityRoot` 只订阅一次 `ZeroStudioThemePreferenceStore`，并将最终主题策略应用到 Material 3、系统栏外观和全局 CompositionLocal。主题持久化仍由 `ZeroStudioThemePreferenceStore` 管理，不得在 Activity 或页面中创建第二套主题存储。

| 责任 | 唯一所有者 | 页面侧约束 |
| --- | --- | --- |
| Activity 生命周期、Window、Insets/IME、Activity 级资源 | `ComposeBaseActivity` 及其控制器 | Activity 不得重复调用 `enableEdgeToEdge()` 或自行安装公共 Window 监听 |
| 全局主题设置观察 | `ComposeActivityRoot` | 页面通过主题 CompositionLocal / `MaterialTheme` 消费，不再套 `ZeroStudioTheme` |
| Light / Dark / System 解析 | `ComposeActivityThemeController` | 页面不得自行解析系统主题并应用另一套主题 |
| Android 12+ 动态取色及静态回退 | `ComposeActivityThemeController` + `ZeroStudioTheme` | 页面只修改 `ZeroStudioThemePreferenceStore` 的设置 |
| AMOLED 暗色表面策略 | `ComposeActivityThemeController` + `ZeroStudioTheme` | 页面不得覆盖全局 Surface/ColorScheme |
| 字体、Shapes、Material 3 ColorScheme | `ZeroStudioTheme` | 页面只使用 `MaterialTheme` 和 ZeroStudio 扩展 CompositionLocal |
| 页面导航与业务状态 | 对应 Screen / ViewModel | 不持有全局主题控制器，不重复持久化主题 |

### 13.1 MainActivity

`MainActivity` 直接继承 `ComposeBaseActivity`，只实现启动/主页面的 `ScreenContent` 与必要生命周期 Hook。它不再承担主题初始化、动态取色、全局模式解析或 edge-to-edge 安装；这些行为均由 Compose 根环境统一提供。

### 13.2 SettingActivity

`SettingActivity` 直接继承 `ComposeBaseActivity`。`onComposeHostCreated` 只负责确保 `IDEPreferences` 根分组初始化，`ScreenContent` 只呈现 `SettingsNavigationHost`。不再直接继承 `ComponentActivity`，也不再调用 `enableEdgeToEdge`、`setContent` 或 `ZeroStudioIDETheme`。

### 13.3 PersonalizationScreen

个性化页是全局主题设置的编辑器，而不是第二个主题宿主：

- 使用 `ZeroStudioThemePreferenceStore.observe(context)` 与 `collectAsStateWithLifecycle()` 观察唯一的主题状态。
- 用户操作只调用 `ZeroStudioThemePreferenceStore.write(context, next)`；StateFlow 更新后，`ComposeActivityRoot` 与当前页面同时收到新状态。
- 不在页面内部嵌套 `ZeroStudioTheme`，预览直接读取当前全局 `MaterialTheme.colorScheme`。
- 系统模式、动态取色、AMOLED、预设主题、Monet 和自定义种子色均由全局主题控制器统一应用。
- `MainActivity`、`SettingActivity` 及其它 `ComposeBaseActivity` 子类共享同一套主题状态和策略；页面不得各自缓存主题副本或重复包装 MaterialTheme。

新建 Compose Activity 的验收标准：只继承 `ComposeBaseActivity` 并实现 `ScreenContent`；除非是有明确隔离目的的特殊 UI（例如固定视觉规范的 onboarding 仪表盘），否则不得创建第二层应用主题入口。


## 14. core/app UI 主题实现收敛到 core/common

`core/app/src/main/java/com/zerostudio/idea/ui/` 不再维护应用级主题实现、暗色模式状态或第二套 MaterialTheme。主题 API 的唯一实现位置为 `core/common`：

- `common.compose.theme.ZeroStudioTheme`：全局 Material 3 ColorScheme、Typography、Shapes、动态取色、Monet、预设/自定义种子色、AMOLED 和解析后的 `LocalZeroStudioDarkMode`。
- `common.compose.theme.ZeroStudioThemePreferenceStore`：全局主题设置持久化及 StateFlow 广播。
- `common.compose.theme.ZeroStudioAppTheme`：非 `ComposeBaseActivity` View/Fragment Compose 宿主使用的共享主题入口。
- `common.app.ComposeActivityThemeController`：`ComposeBaseActivity` 根环境使用的策略解析、主题安装和 WCAG 对比度审计。
- `common.compose.theme.deviceconnection`：设备连接功能的语义颜色适配器；`DeviceConnectionTheme` 只从当前 `MaterialTheme.colorScheme` 派生功能色，不覆盖 MaterialTheme、不强制深色。

迁移约束：

1. 删除 app 层 `ZeroStudioIDETheme` 包装，不再保留仅转发 common 主题的空壳。
2. 删除 app 层基于 `AppCompatDelegate` 的 `LocalDarkMode` / `ProvideDarkMode`。需要判断明暗的组件统一读取 common 的 `LocalZeroStudioDarkMode`。
3. 编辑器音频、视频、Web 预览等仍由 View/Fragment 托管的 Compose 内容，使用 common `ZeroStudioAppTheme`；不得在宿主中再套默认 `MaterialTheme` 或自建夜间模式状态。
4. `SettingsScreen`、`PersonalizationScreen` 等 Screen 不负责安装全局主题，只消费父级提供的 `MaterialTheme`；主题设置页面只写入 `ZeroStudioThemePreferenceStore`。
5. app 中仍需保留的旧 AppCompat 主题兼容实现移至 `core/app/.../legacy/theme`，不得放在 `ui/`，也不得进入新 Compose UI 调用链。
6. `core/common` 是公共主题和 UI 基础能力的唯一归属；feature 级颜色只允许作为从全局 `MaterialTheme` 派生的语义适配层，不得覆盖应用全局模式。


### 14.1 Activity 与设置页面落实情况

- `MainActivity`、`SettingActivity`、`TerminalRuntimeActivity` 均直接继承 `ComposeBaseActivity`；页面不再自行安装根主题。
- `GeneralSettingsScreen` 不再提供 Appearance / Dynamic color 的第二套入口；全局外观仅由 `PersonalizationScreen` 修改 `ZeroStudioThemePreferenceStore`。
- 旧 `common.ui.theme.ZeroStudioThemeRepository` 数据源已从活动代码路径移除；首次观察主题时由 common 唯一主题 Store 将旧 DataStore 的模式/动态取色值迁移到当前存储，现有当前存储值优先。
- `ZeroStudioAppTheme` 使用 `collectAsStateWithLifecycle()`，用于仍由 View/Fragment 托管的 Compose 预览内容。
