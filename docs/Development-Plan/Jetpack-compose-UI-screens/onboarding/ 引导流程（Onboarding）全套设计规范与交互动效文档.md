# ZeroStudio 引导流程（Onboarding）全套设计规范与交互动效文档

> **适用范围**：ZeroStudio Android 客户端首次启动引导流程（4 页 Compact 竖屏流程：`390×884` 基准视口）
> **覆盖页面**：
> 1. **引导页 1 — 欢迎** (`screens/onboarding-welcome/OnboardingWelcome.html`)
> 2. **引导页 2 — 权限申请** (`screens/onboarding-permissions/OnboardingPermissions.html`)
> 3. **引导页 3 — SDK 与工具链配置** (`screens/onboarding-toolchain/OnboardingToolchain.html`)
> 4. **引导页 4 — 终端初始化** (`screens/onboarding-terminal/OnboardingTerminalInit.html`)

---

## 1. 全局架构与视觉系统 (Global Architecture & Design Tokens)

### 1.1 视口、安全区与 Edge-to-Edge 布局
* **基准视口**：`390px × 884px`（Android Compact 窗口等级，`min-h-screen` 纵向弹性满屏布局）。
* **外边距与节奏**：页面容器统一使用 `px-gutter-lg`（`16px`）与 `py-gutter-lg`（`16px`），主区域内部采用 `gap-gutter-md`（`12px`）或 `gap-gutter-lg`（`16px`）垂直节奏，禁止使用外边距堆叠。
* **Android 端侧适配**：启用 `enableEdgeToEdge()`，顶部 Header 避让 `statusBarsPadding()`，底部操作坞避让 `navigationBarsPadding()`，确保氛围渐变光球全屏穿透至系统栏下方。
* **强制流程约束**：由于 ZeroStudio 为本地 Android IDE 与终端编译环境，**欢迎页不提供“跳过引导”按钮**，确保用户完成权限授予与工具链初始化。

### 1.2 色彩系统（Light / Dark 双模语义 Token）

| 语义角色 | Light Mode Token & 色值 | Dark Mode Token & 色值 | 使用场景 |
| :--- | :--- | :--- | :--- |
| **主背景 / 画布** | `light-surface` (`#FDF7FF`) | `dark-surface` (`#141218`) | 根容器底色（深色禁用纯黑 `#000000` 防止文字晕光） |
| **主品牌强调色** | `light-primary` (`#4F378A`) | `dark-primary` (`#CFBCFF`) | 主图标透镜底色、进度条填充、高亮状态文字 |
| **主色上文字/图标** | `light-on-primary` (`#FFFFFF`) | `dark-on-primary` (`#381E72`) | 箭头透镜、闪电图标、已授予标签文字 |
| **次级容器** | `light-secondary-container` (`#E1D4FD`) | `dark-secondary-container` (`#4D4465`) | 进度计数胶囊、已选中工具链选项、能力图标底盒 |
| **正文主色** | `light-on-surface` (`#1D1B20`) | `dark-on-surface` (`#E6E0E9`) | 标题、按钮主文案、列表主标签 |
| **次要说明文字** | `light-on-surface-variant` (`#494551`) | `dark-on-surface-variant` (`#CBC4D2`) | 副标题、版本号、权限说明文案 |
| **终端日志暗色窗** | `dark-surface-container-lowest` (`#0F0D13`) | `dark-surface-container-lowest` (`#0F0D13`) | 第 4 页 PTY 实时日志容器（恒定深色终端对比） |
| **进度弧高亮黄** | `#EAB308`（Active）/ `rgba(234,179,8,0.34)`（Done） | `#EAB308`（Active）/ `rgba(234,179,8,0.34)`（Done） | 自定义超椭圆进度按钮外围四段式弧线 |

### 1.3 字体排版规范（Typography Scale）
所有可见文本节点均绑定 `data-design-text-token`，数字、版本号、比例计数与终端输出统一启用 `tabular-nums` 等宽数字对齐：

| Token | 字体族 (`fontFamily`) | 字号 / 行高 / 字重 | 典型用途 |
| :--- | :--- | :--- | :--- |
| `display-lg-mobile` | `Red Hat Text` | `28px / 36px / 600` | 第 1、2 页主标题（「欢迎」「权限申请」） |
| `headline-md` | `Red Hat Text` | `24px / 32px / 500` | 第 3、4 页标题（「SDK 与工具链」「终端初始化」） |
| `title-md` | `Instrument Sans` | `16px / 24px / 600` | 卡片主标题、底部主按钮文案、环境状态标题 |
| `body-md` | `Instrument Sans` | `14px / 20px / 400` | 副标题与权限功能描述（配合 `text-pretty`） |
| `label-lg` | `Instrument Sans` | `14px / 20px / 500` | 流水线项目名、授权进度标题 |
| `label-sm` | `Instrument Sans` | `12px / 16px / 500` | 能力胶囊、状态标签（「已授予」「去授权」）、附加配置标签 |
| `mono-sm` | `Source Code Pro` | `12px / 16px / 500` | 步骤指示 `01 / 04`、触觉遥测、下拉版本号、PTY 日志 |

---

## 2. 液体玻璃材质与视觉特效系统 (Liquid Glass & Visual Effects)

### 2.1 三层级液体玻璃表面规范

| 组件层级 | CSS 类名 | 模糊与饱和度 | 背景渐变与边框 | 阴影与高光 |
| :--- | :--- | :--- | :--- | :--- |
| **轻量胶囊** | `.liquid-glass-pill` | `blur(18px) saturate(185%)` | 浅色 `135deg` 白 `0.62→0.28`；深色紫灰 `0.16→0.55`；`1px` 半透明高光边 | 外投影 `0 8px 24px -6px` + 顶部 `1px` 内高光 |
| **内容卡片** | `.liquid-glass-card` | `blur(16px) saturate(170%)` | 浅色 `rgba(255,255,255,0.72~0.74)`；深色 `rgba(33,31,36,0.72~0.74)` | 柔和弥散阴影 + 顶部 `1px` 玻璃折光边 |
| **高折射主控件** | `.liquid-glass-cta` | `blur(24px) saturate(210%)` | 浅色三段 `145deg` 渐变 (`0.76→0.30→0.56`)；深色 (`0.22→0.06→0.15`) | 强透镜内高光 `inset 0 2px 3px` + 底部微暗棱边 |

> **Android Jetpack Compose 实现建议**：Android 12+ 使用 `Modifier.graphicsLayer { renderEffect = RenderEffect.createBlurEffect(...) }` 或 `Haze` 库实现实时背景模糊，叠加 `Brush.linearGradient` 模拟玻璃高光边框与 `1dp` 内描边。

### 2.2 嵌入式凹槽（`.liquid-well`）
* **视觉隐喻**：模拟 CNC 精密铣削的半透明玻璃凹槽，用于承托「一键申请」主操作胶囊。
* **参数**：内边距 `4px` (`p-gutter-xs`)，双层内阴影 `inset 0 2px 6px rgba(79,55,138,0.16)` + 底部反光 `inset 0 -1px 2px rgba(255,255,255,0.85)`，深色模式加深内腔阴影至 `0.65`。

### 2.3 液体流动高光（`liquid-flow`）
* `.liquid-glass-pill::after` 与 `.liquid-glass-cta::after` 挂载宽度 `45%` 的斜切线性渐变光带（`-18deg`）。
* 动画周期：`4.2s ease-in-out infinite`，从 `-120%` 平滑扫掠至 `220%`，在 `45%` 进程时透明度升至 `0.55`，营造液态玻璃折射流动感。

### 2.4 Material 3 Ripple 水波纹
* 所有可交互元素挂载 `.ripple-host`，点击瞬间以触点 `(clientX, clientY)` 为圆心生成 `.ripple-wave`。
* 扩散曲线：`350ms cubic-bezier(0.2, 0, 0, 1)`，从 `scale(0)` 放大至 `scale(2.8)` 并淡出（`opacity: 0.16 → 0`）。
* 按压回弹：`:active` 状态触发 `translateY(1px) scale(0.96~0.985)`，`150ms` 瞬态响应。

---

## 3. 沉浸式背景交互、3D 动效与触觉遥测

### 3.1 指针 / 陀螺仪视差引擎（Ambient Parallax）
* **Web 原型实现**：监听 `pointermove` 与 `touchmove`，计算归一化偏移量并注入 CSS 变量 `--px`、`--py`（欢迎页最大幅度 `±14px`，其余页面 `±10px~±12px`）。
* **分层视差系数**：
  * 背景光球 A（`.orb-a`）：正向位移 `0.5~0.6 × (--px, --py)`，叠加 `11~12s` 呼吸缩放（`scale(1) ↔ scale(1.07~1.08)`）。
  * 背景光球 B（`.orb-b`）：反向位移 `-0.45~-0.5 × (--px, --py)`，叠加 `14~15s` 漂移，形成景深错位。
  * 3D 主插画（`.hero-3d-float` / `.hero-float` / `.rocket-float`）：前景视差 `0.3~0.35 × (--px, --py)`，配合 `4.5~5.5s` 垂直悬浮（`-6px ~ -10px`）与轻微倾角摆动（`±1.2deg ~ 1.5deg`）。
* **Android 端侧映射**：使用 `SensorManager`（`TYPE_ROTATION_VECTOR` / `TYPE_GRAVITY`）采集设备倾斜角度，经低通滤波后驱动 `Modifier.graphicsLayer { translationX; translationY }`。

### 3.2 触觉反馈遥测系统（Haptic Telemetry）
顶部 Header 右侧内置实时触觉遥测胶囊（`vibration` 图标 + `#haptic-label`），每次交互同步触发视觉遥测更新与设备马达震动（`navigator.vibrate` / Android `View.performHapticFeedback`）：

| 交互场景 | 遥测标签 | Web 震动时长 | Android `HapticFeedbackConstants` 映射 |
| :--- | :--- | :--- | :--- |
| 轻触遥测胶囊 / 指针微调 | `TextHandleMove` | `10ms` | `TEXT_HANDLE_MOVE` (API 27+) |
| 能力胶囊、下拉菜单、返回上一页 | `SegmentTick` | `10ms` | `SEGMENT_TICK` / `CLOCK_TICK` |
| 主按钮跳转、一键申请、开启开关、主题切换 | `ToggleOn` | `18ms` | `TOGGLE_ON` (API 34+) / `CONFIRM` |
| 关闭权限或附加配置开关 | `ToggleOff` | `10ms` | `TOGGLE_OFF` (API 34+) / `CONTEXT_CLICK` |

---

## 4. 自定义核心组件：内嵌外围四段式黄色进度弧超椭圆按钮

参考 `uploads/seperate-image-4-d39799.png` 的视觉语言，四个引导页的底部页面切换控件全部采用 **`.squircle-progress-btn`**，将「页面切换操作」与「4 页进度及当前所在位置指示」融为一体：

### 4.1 尺寸与超椭圆几何规范
* **左侧返回按钮（第 2–4 页）**：`56px × 56px`（`w-14 h-14`），圆角 `18px`，内部居中 `chevron_left` 图标。
* **右侧前进按钮（第 2–4 页）**：`176px × 56px`（`w-44 h-14`），圆角 `20px`，内部左侧为文字（「下一步」「开始配置」「进入应用」），右侧为 `32px × 32px` 主色圆形图标透镜（`arrow_forward` / `rocket_launch`）。
* **单居中按钮（第 1 页欢迎页）**：`224px × 56px`（`w-56 h-14`），圆角 `20px`，内部为「开始配置」与主色圆形 `arrow_forward` 透镜。

### 4.2 外围四段式内嵌进度弧线规范
* **内嵌偏移**：SVG 轨道内缩于按钮边缘内侧 `5.5px ~ 6px` 处，线宽 `3.2px`，端点样式 `stroke-linecap="round"`，四段之间保留 `7px` 对称断点间隙。
* **顺时针象限映射**：
  1. **右上弧（Segment 1）**：对应第 1 页（`01 / 04`）
  2. **右下弧（Segment 2）**：对应第 2 页（`02 / 04`）
  3. **左下弧（Segment 3）**：对应第 3 页（`03 / 04`）
  4. **左上弧（Segment 4）**：对应第 4 页（`04 / 04`）
* **三态视觉规范**：
  * **当前所在页（Active）**：高亮暖黄 `#EAB308`（`.squircle-track-active`）。
  * **已完成页面（Done）**：半透暖黄 `rgba(234, 179, 8, 0.34)`（`.squircle-track-done`）。
  * **未到达页面（Idle）**：浅色模式 `rgba(120, 120, 128, 0.18)`；深色模式 `rgba(255, 255, 255, 0.16)`（`.squircle-track-idle`）。

> **Android Compose 实现要点**：在自定义 `Box` 上使用 `Modifier.drawWithContent`，基于 `RoundRect` 路径计算 `PathMeasure` 均分 4 段（每段保留 4% 端点留白），按当前 `currentPage` 索引分别绘制 `Idle`、`Done` 与 `Active` 笔触。

---

## 5. 逐页详细设计规范与交互逻辑

### 5.1 引导页 1 — 欢迎 (`OnboardingWelcome`)
* **顶部栏**：左侧 `01 / 04` 液体玻璃步骤胶囊；右侧 `Haptic Ready` 遥测胶囊 + 深浅色主题切换圆钮（`40×40`）。
* **核心视觉**：
  * 3D 云端开发插画（`seperate-image-3-1238b3.png`，`w-72`），底部叠加柔光晕衬底，随视差悬浮呼吸。
  * 主标题「欢迎」+ 副标题「学习、构建、启动，一切尽在您的 Android 设备上。」
* **能力预览交互**：
  * 三枚横向自适应能力胶囊：`Kotlin & Gradle`、`NDK & CMake`、`Zsh 终端`。
  * 点击任意胶囊触发 `SegmentTick` 触觉反馈，并实时更新下方 `#cap-caption` 说明文案。
* **底部导航**：**仅保留 1 枚居中超椭圆进度按钮**（「开始配置」+ 箭头透镜），外围第 1 段黄色弧线高亮。

### 5.2 引导页 2 — 权限申请 (`OnboardingPermissions`)
* **顶部栏与标题**：`02 / 04` 步骤胶囊；盾牌图标盒 + 「权限申请」标题及说明文案。
* **授权进度条**：展示 `shield_lock` 图标 + 「授权进度」+ 实时计数胶囊（初始 `1 / 4 已授予`）。
* **四项系统权限卡片**（垂直单列 `gap-gutter-sm`）：
  1. **通知权限**（默认已授予）：展示 Gradle 构建与终端后台任务进度。
  2. **存储**：读写项目源码、依赖缓存与构建产物。
  3. **所有文件访问权限**：支持外部工作区导入与 Git 仓库管理。
  4. **安装软件包**：编译完成后直接部署并调试目标 APK。
  * **卡片交互**：点击任意卡片切换 `data-granted` 状态，同步切换左侧图标盒底色（`primary-container` ↔ `surface-container-high`）与右侧状态徽章（「已授予」↔「去授权」）。
* **底部「一键申请」与页面切换**：
  * **独立「一键申请」液体玻璃长胶囊**：置于页面切换按钮上方，嵌套在全宽 `.liquid-well` 凹槽内；左侧显示闪电图标 +「一键申请」，右侧实时显示剩余计数徽章（「待授权 3 项」）。点击后以 **`90ms` 间隔瀑布流**依次激活所有未授权卡片，全部完成后自动切换为 `done_all` 图标 +「已全部授权」+「已全部就绪」，底部前进按钮同步更新为「继续配置」。
  * **底部双超椭圆进度按钮**：左侧「上一页」（`56×56`）与右侧「下一步」（`176×56`），外围第 1 段呈已完成淡黄、第 2 段呈当前高亮暖黄。

### 5.3 引导页 3 — SDK 与工具链配置 (`OnboardingToolchain`)
* **顶部栏与紧凑英雄卡**：`03 / 04` 步骤胶囊；横向紧凑 3D Gradle 插画卡片（`seperate-image-2-1-7ddeef.png`，`80×80`）+「SDK 与工具链」标题。
* **工具链多版本下拉选择器**（替代平铺网格，解决多版本扩展问题）：
  * 顶部汇总行：「SDK 与构建工具链」+ 右侧实时体积统计（`已选 5 项 · 1.24 GB`）。
  * 4 行可展开手风琴下拉项：
    1. **Android SDK Platform**：默认 `API 35`（可选 `API 35` / `API 34` / `API 33`）。
    2. **Build-Tools**：默认 `35.0.0`（可选 `35.0.0` / `34.0.0` / `33.0.3`）。
    3. **Android NDK**：默认展开预览面板，选中 `r27c (27.2.12479018 · LTS)`（可选 `r27c` / `r26d` / `r25c`）。
    4. **JDK & CMake**：同一行右侧双联下拉胶囊（`JDK 17` + `3.30.5`），使用 `whitespace-nowrap` 与 `shrink-0` 防止窄屏换行。
  * **交互行为**：点击任意下拉胶囊触发 `SegmentTick` 并手风琴互斥展开（自动收起其他面板）；选中选项后触发 `ToggleOn` 更新胶囊版本号并收起面板。
* **附加配置多选区**：5 枚功能胶囊（`安装 Git`、`安装 SSH`、`GitHub 镜像` 默认开启；`修复 NDK / CMake`、`离线安装` 默认关闭），点击切换 `secondary-container` 选中态。
* **底部双超椭圆进度按钮**：左侧「上一页」（`56×56`）与右侧「开始配置」（`176×56`），外围第 1–2 段淡黄、第 3 段当前高亮暖黄。

### 5.4 引导页 4 — 终端初始化 (`OnboardingTerminalInit`)
* **顶部栏与 3D 火箭英雄区**：`04 / 04` 步骤胶囊；悬浮 3D 火箭加速插画（`seperate-image-2-95c8fa.png`，`w-40`）+「终端初始化」+「正在部署 Zsh PTY、JDK 17 与 Android SDK 工具链」。
* **总体进度卡片**：「环境配置就绪」+ `100%` + `h-2.5` 主色进度条（支持 `scaleX` 动画变换）。
* **垂直安装流水线列表**：4 行清晰状态校验（`OpenJDK 17.0.13 LTS` 已校验、`SDK Platform 35 & Build-Tools 35.0.0` 已解压、`Android NDK r27c & CMake 3.30.5` 已链接、`Zsh 5.9 PTY & Git 2.47.1` 就绪）。
* **实时 PTY 终端日志窗**：
  * 恒定深色终端面板（`#0F0D13`），顶部提示符 `zerostudio@android:~$ init-env` + 右侧「重放日志」交互按钮。
  * 点击「重放日志」触发分阶段进度演示：`0ms` (`15%`, 「正在重新初始化...」) → `280ms` (`65%`, 「正在校验 NDK 与 JDK 17...」) → `650ms` (`100%`, 「环境配置就绪」)。
* **底部双超椭圆进度按钮**：左侧「上一页」（`56×56`）与右侧「进入应用」（`176×56`，内部为 `rocket_launch` 主色圆形透镜），外围第 1–3 段淡黄、第 4 段当前高亮暖黄。

---

## 6. 无障碍与开发验收清单 (Accessibility & QA Checklist)

1. **触摸热区**：所有图标按钮、超椭圆进度按钮与胶囊按钮最小可点击尺寸均满足 `≥ 48dp × 48dp`（或外部 `liquid-well` 扩展热区）。
2. **语义标签**：所有纯图标按钮均配置 `aria-label` / Compose `contentDescription`（如「上一页，当前第 2 页」「切换深浅色主题」）。
3. **对比度校验**：Light / Dark 双模式下文本与背景对比度均已通过自动化浏览器渲染校验（`0` 溢出、`0` 重叠、`0` 对比度错误、`0` 异常换行）。
4. **暗色主题同步**：右上角主题切换按钮实时切换 `dark` 类与 `dark_mode` / `light_mode` 图标，所有玻璃层、凹槽阴影与进度弧轨道色均具备对应暗色变体。
