# Design System: ZeroStudio Core Actions

> 适用范围：`:core:actions`、`:core:actions:compose`、Action Toolbar、Action List、菜单、命令交互、操作状态反馈。
>
> 本文是 UX/UI 行为契约，不是单纯视觉参考。所有控件必须定义状态、反馈、无障碍和测试行为。实现状态以源码地图、路线图和精确 HEAD CI 为准。

## 1. Visual Theme & Atmosphere

ZeroStudio Actions 采用 **Precision Tooling / 精密工具界面** 设计语言。

- Atmosphere：专业、精确、稳定、低干扰。
- Density：6/10，适合开发工具及高频操作。
- Visual Variance：3/10，保持可预测的组件布局。
- Motion Intensity：4/10，反馈迅速、轻量、自然。
- Visual hierarchy：通过 Material 3 色彩角色、字体权重、表面层级与间距区分功能优先级。
- Interaction philosophy：每次有效交互必须产生与动作语义匹配的视觉反馈；触觉反馈根据操作语义触发，而不是所有点击都机械震动。

采用 Jetpack Compose Material 3，支持 Light/Dark Theme、动态颜色、系统动画设置和不同 Android 设备的触觉能力差异。

## 2. Color Palette & Roles

颜色优先使用 Material 3 ColorScheme Token，不在每个组件中独立硬编码颜色。

| Token | Functional Role |
|---|---|
| Primary / OnPrimary | 主要操作、激活状态及其内容 |
| Secondary | 次级操作与辅助交互 |
| Tertiary | 特殊功能状态，谨慎使用 |
| Surface / SurfaceContainer | 控件、工具栏、列表与分组容器 |
| OnSurface | 主要文字和图标 |
| OnSurfaceVariant | 辅助文字、非主要图标 |
| Outline / OutlineVariant | 控件边框、分隔线和低强调结构边界 |
| Error / OnError | 明确错误状态、危险操作提示及其内容 |

### State Layer

所有可交互控件必须定义 Hover、Focus、Pressed、Selected、Disabled、Error 状态。Pressed 使用短暂 State Layer；Selected 使用持续的颜色/容器/指示器；Disabled 不响应交互；Error 必须有文字或语义提示，不能只改变颜色。

禁止霓虹外发光、无语义渐变、随机色彩和纯装饰性高饱和色。

## 3. Typography Rules

使用 Material 3 Typography Token：Display、Headline、Title、Body、Label。

- 控件文字优先 `labelLarge` / `labelMedium`。
- 列表标题使用 `titleMedium`。
- 辅助说明使用 `bodySmall`。
- 错误和辅助文本不得仅靠颜色区分。
- 支持系统字体缩放；禁止固定高度裁切动态字体。

## 4. Component Interaction Specifications

### 4.1 Buttons

适用 `ActionButton`、Filled/FilledTonal/Outlined/Text Button、IconButton、FAB、Toolbar Action。

| State | Visual Behavior |
|---|---|
| Default | 标准 Material 3 容器与内容 |
| Pressed | State Layer；可选轻量压缩，scale 不低于 0.98 |
| Focused | 可见焦点状态 |
| Hovered | 低强调状态层 |
| Disabled | 降低内容与容器强调，禁止派发 |
| Loading | 保留按钮尺寸，显示局部加载，不允许重复提交 |
| Success/Error | 仅在明确操作结果时显示；提供文字/语义反馈 |

Motion：按压约 80–120 ms，释放约 120–180 ms；优先 Material Ripple/Indication。禁止夸张弹跳、持续缩放和高幅度位移。

Haptic：普通点击可选轻量反馈；成功用 Confirm，失败用 Reject；禁用和 Pending 重复点击无反馈；取消通常无反馈。按钮组件本身不知道异步结果，结果触觉由唯一的 Host/结果边界触发，禁止在点击回调和结果回调重复触发。

### 4.2 IconButton

用于 Toolbar、编辑器工具和快捷命令。触控目标至少 48dp；图标视觉尺寸通常 20–24dp；必须提供语义化 contentDescription。Tooltip 仅补充图标含义，不替代无障碍描述。选中状态必须明确。

Haptic：普通工具点击可选；Toggle 使用 ToggleOn/ToggleOff；成功/失败由操作结果边界发出 Confirm/Reject。

### 4.3 ActionListItem

用于操作列表、设置列表、命令列表和操作选择器。

- Hover：低强调 State Layer。
- Pressed：标准 Material 3 按压状态。
- Selected：选中容器或指示器。
- Disabled：不可交互且语义明确。
- Error：仅错误语义使用 Error Token。
- 最小触控高度 48dp；主操作与次级操作必须有独立触控区域。
- 禁止嵌套点击造成重复执行；长按仅在存在上下文操作时启用。

Haptic：普通选择可用 SegmentTick；上下文菜单用 ContextClick；操作结果用 Confirm/Reject。列表 renderer 不推断异步结果。

### 4.4 Checkbox / Switch / Radio

| Control | Interaction | Haptic |
|---|---|---|
| Checkbox | 勾选/取消 | ToggleOn/ToggleOff |
| Switch | 开启/关闭 | ToggleOn/ToggleOff |
| Radio | 选项切换 | SegmentTick |
| Tri-state Checkbox | 状态切换 | 按实际状态转换 |

状态改变后立即更新视觉状态；禁用时不触发；仅在真实状态改变时触发。若 Material/Foundation 控件已产生系统触觉，不得在外层再叠加同一事件。

### 4.5 Tabs / Navigation

Tab Row、Navigation Bar、Navigation Rail 的 Selected Indicator 必须清晰；切换动画不超过 250ms；indicator 平滑变化；禁止过度弹性、液态效果和高频重绘。内容切换不得闪烁。

离散切换可用 SegmentTick；当前已选项再次点击不触发；页面滑动不得每帧触觉。

### 4.6 Menus / Dropdown / Context Menu

菜单使用 Material 3 Surface；显示/关闭使用短时淡入和轻微缩放；菜单项满足触控要求；菜单与触发控件保持空间关系。关闭动画不得阻塞后续操作。

打开上下文菜单可用 ContextClick；长按开启使用 LongPress；菜单项按语义使用 Confirm 或 SegmentTick；普通关闭默认无触觉。

### 4.7 Dialog / Bottom Sheet

Dialog 明确标题、内容和操作层级；Primary 与 Cancel 区分。Bottom Sheet 支持标准拖动、关闭、状态恢复。关闭动画期间不得重复执行业务操作。

Dialog 主操作确认使用 Confirm；危险操作仅在确认执行时反馈。Sheet 跨越拖动阈值可用 GestureThresholdActivate，完成关闭可选 GestureEnd；取消通常无触觉。

### 4.8 Slider / Segmented Control

连续 Slider 不逐帧触觉；离散刻度可用 SegmentTick；高频刻度使用 SegmentFrequentTick 且限频；边界不持续震动。视觉值、业务值、语义描述同步。

Segmented Control 选中状态明确；切换使用短时动画；状态真实改变时可用 SegmentTick；重复点击当前项不触发。

### 4.9 Drag / Reorder / Gesture

- Drag Start：超过系统拖动阈值后可触发 GestureThresholdActivate；被拖元素提升层级，原位置显示占位，预览持续可见。
- Drag Move：只更新视觉位置；不在 Pointer Event 每帧触发触觉；排序阈值跨越可低频 SegmentTick；自动滚动不产生持续震动。
- Drag End：成功放置可用 Confirm 或 GestureEnd；无效放置可用 Reject；取消恢复原状态且不触发成功反馈。

禁止高频触觉、重复业务执行、预览透明/消失和触觉阻塞拖动帧率。

### 4.10 Async Actions / Operation State

统一状态：`Idle → Pending → Success / Error / Cancelled`。

- Pending：局部 Loading，禁止重复提交，控件尺寸不变。
- Success：短暂完成状态。
- Error：可理解的错误信息和可恢复操作。
- Cancelled：恢复可操作状态。
- Progress 更新无触觉；不得从 100% 自行推断 Success。

| Transition | Haptic |
|---|---|
| Idle → Pending | 默认无 |
| Pending → Success | Confirm |
| Pending → Error | Reject |
| Pending → Cancelled | 默认无 |
| Progress Update | 无 |
| Retry | 不自动重复触发 |

## 5. Haptic Feedback System

### 5.1 Architecture

Compose 层提供统一 `ActionHapticFeedback`、`ActionHapticPolicy`、`ActionHapticEvent`。Core JVM 不依赖 Android/Compose，不保存 HapticFeedback、Context 或 UI 对象。

1. 业务结果提供语义。
2. Host/Compose UI 边界按语义触发。
3. 策略与组件外观解耦。
4. 用户策略可关闭反馈。
5. 遵循系统触觉与设备能力；不支持时静默降级。
6. 同一事件只有一个触发所有者，避免业务层与组件层重复触发。

### 5.2 Semantic Mapping

| Semantic Event | Compose HapticFeedbackType |
|---|---|
| Confirmed Action | Confirm |
| Rejected Action | Reject |
| Toggle On / Off | ToggleOn / ToggleOff |
| Long Press | LongPress |
| Context Menu | ContextClick |
| Gesture Threshold | GestureThresholdActivate |
| Gesture End | GestureEnd |
| Tab / Discrete Selection | SegmentTick |
| Frequent Slider Tick | SegmentFrequentTick |

Android 使用 Compose `LocalHapticFeedback` 和平台支持的 `HapticFeedbackType`。Apple Taptic Engine 是 Apple 硬件术语，不是 Android API；Android 设备的效果由系统、硬件和用户设置决定。

### 5.3 Haptic Anti-Patterns

禁止所有点击强震动、每帧动画触觉、滚动逐项震动、Loading/Progress 更新震动、禁用控件震动、无状态变化 Toggle 震动、成功反馈重复触发，以及把 Taptic Engine 专有 API 名称误作 Android API。

## 6. Motion & Animation

Motion 必须表达状态变化、层级或操作结果；不得干扰开发工作流。尊重系统动画缩放/减少动画偏好，优先 Material 3 Motion Scheme 或统一 Motion Token。优先 alpha、scale、translation；动画不得造成点击区域漂移。

| Token | Duration | Usage |
|---|---:|---|
| Instant | 0–80ms | 高频状态反馈 |
| Short | 100–180ms | 点击、按钮、选中 |
| Medium | 180–250ms | 菜单、Tab、Sheet |
| Long | 250–350ms | 页面层级转换 |
| Drag | Interactive | 跟随手势 |

Spring 使用中高 stiffness、接近 1 的 damping；禁止过长回弹和无意义无限循环动画。

## 7. Accessibility & Input

必须支持 TalkBack、Keyboard Navigation、D-pad、Switch Access、系统字体缩放、高对比度、48dp 最小触控目标、清晰 ContentDescription、Selected/Disabled/Error 语义，以及无触觉设备/关闭触觉时的完整交互。焦点顺序符合视觉与操作逻辑；视觉反馈不能成为唯一状态表达。

## 8. Layout Principles

基于 Material 3；工具栏顺序稳定；主要操作优先、次级操作收纳；高密度列表使用分隔线和间距；触控区域可大于视觉尺寸；避免嵌套交互与区域重叠；支持横屏、窄屏、平板和窗口尺寸变化。

## 9. Testing & Acceptance Criteria

### Visual
- Default / Pressed / Focused / Hovered / Disabled。
- Selected / Loading / Success / Error。
- Light / Dark / Dynamic Color。
- fontScale、RTL、窗口尺寸与高对比度。

### Haptic
- 策略关闭时不触发。
- 无触觉设备不崩溃。
- 状态改变时恰好一次。
- 重复点击不重复触发。
- 异步成功/失败语义正确。
- Drag 无高频震动。
- Progress 更新无触觉。

### Interaction
- 点击区域正确；无重复事件；无焦点丢失。
- 动画不造成点击偏移。
- UI 状态与业务状态一致。
- 手势取消正确恢复。

### Performance
- Pointer Event 热路径不创建额外对象。
- 触觉不阻塞主线程。
- 动画不引起明显掉帧。
- 列表滚动和拖动稳定。

## 10. Anti-Patterns (Banned)

禁止同一触觉强度套用所有控件、无语义触觉、每帧触觉、无限循环装饰动画、过度弹跳、颜色作为唯一状态提示、不可访问图标按钮、小于 48dp 触控目标、异步重复提交、Material 默认反馈与自定义反馈叠加、业务层散落触觉逻辑，以及用 Demo/半成品代替生产级组件。

## 11. Implementation & Governance

所有 `:core:actions:compose` 控件必须遵循本规范。实施顺序：

1. 建立 Compose-only Haptic Policy 与 Motion Tokens。
2. 组件状态矩阵及触觉语义映射。
3. 逐个接入 Button、List、Menu、Selection、Navigation、Dialog/Sheet、Gesture。
4. Compose UI 与触觉行为测试。
5. 更新源码地图、Material 3 组件目录、路线图和 README。
6. 只有精确 HEAD 的 CI/设备证据通过后，才能更新为 CI_VERIFIED/阶段验收。

本规范不授权 Core JVM 引入 Compose/Android 依赖；不允许 renderer 持有业务 Handler、Activity/Fragment 或 TaskOwner。
