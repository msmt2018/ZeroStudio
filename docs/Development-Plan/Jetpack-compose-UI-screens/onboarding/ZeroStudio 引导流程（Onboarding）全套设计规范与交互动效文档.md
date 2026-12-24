# ZeroStudio 引导流程（Onboarding）全套设计规范与交互动效文档

> **适用范围**：ZeroStudio Android 客户端首次启动引导流程（5 页 Compact 竖屏流程：`390×884` 基准视口）
> **覆盖页面**：
> 1. **引导页 1 — 欢迎** (`screens/onboarding-welcome/OnboardingWelcome.html`)
> 2. **引导页 2 — 权限申请** (`screens/onboarding-permissions/OnboardingPermissions.html`)
> 3. **引导页 3 — 容器后端与 Rootfs 选择** (`screens/onboarding-rootfs/OnboardingRootfs.html`)
> 4. **引导页 4 — SDK 与工具链配置（含 SDKMAN!）** (`screens/onboarding-toolchain/OnboardingToolchain.html`)
> 5. **引导页 5 — 安装与初始化（含拇指区开始安装与终端小窗口）** (`screens/onboarding-terminal/OnboardingTerminalInit.html`)
> * 完成后通过 `Intent(context, MainActivity::class.java)` 进入主界面。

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

## 4. 自定义核心组件：内嵌外围五段式黄色进度弧超椭圆按钮

参考 `uploads/seperate-image-4-d39799.png` 的视觉语言，五个引导页的底部页面切换控件全部采用 **`.squircle-progress-btn`**，将「页面切换操作」与「**5 页进度（`01/05` ~ `05/05`）**及当前所在位置指示」融为一体：

### 4.1 尺寸与超椭圆几何规范
* **左侧返回按钮（第 2–5 页）**：`56dp × 56dp`（`w-14 h-14`），圆角 `18dp`，内部居中 `chevron_left`（`22dp`）图标。
* **右侧前进按钮（第 2–4 页）**：`176dp × 56dp`（`w-44 h-14`），圆角 `20dp`，内部左侧为文字（「下一步 / 继续配置」「配置工具链」「开始安装」），右侧为 `32dp × 32dp` 主色圆形图标透镜（`arrow_forward`）。
* **单居中按钮（第 1 页欢迎页）**：`224dp × 56dp`（`w-56 h-14`），圆角 `20dp`，内部为「开始配置」与主色圆形 `arrow_forward` 透镜。
* **外围边框与阴影禁止项**：外描边固定 `1.5dp` 暖黄半透（Light `#6BEAB308` / Dark `#5CFACC15`），**严禁使用 `Modifier.shadow()`**（会导致半透明按钮底层出现灰暗脏边）。

### 4.2 外围五段式内嵌进度弧线规范（`totalSteps = 5`）
> **纠偏说明**：总引导页为 **5 页**，因此外围进度弧必须按 **`totalSteps = 5`** 均分整圈周长（每段占 `20%` 周长，而不是 4 段硬编码），确保第 1~5 页均有独立对应弧段且转角处连续平滑不错位。

* **内嵌偏移与笔触**：轨道内缩于按钮边缘内侧 `5.5dp` 处（转角半径 `cornerRadius - 5.5dp`），线宽 `3.2dp`，端点样式 `StrokeCap.Round`，每段两端各留出 `1.6%` 周长（合计 `3.2%`）作为对称断点间隙。
* **顺时针起止与 5 段映射**：
  * 使用 `PathMeasure` 构建闭合圆角矩形路径，起点位于**顶部正中 `(midX, top)`**，沿顺时针方向依次等分 5 段：
    1. **Segment 0 (`0% ~ 20%`)**：对应第 1 页（`01 / 05`）
    2. **Segment 1 (`20% ~ 40%`)**：对应第 2 页（`02 / 05`）
    3. **Segment 2 (`40% ~ 60%`)**：对应第 3 页（`03 / 05`）
    4. **Segment 3 (`60% ~ 80%`)**：对应第 4 页（`04 / 05`）
    5. **Segment 4 (`80% ~ 100%`)**：对应第 5 页（`05 / 05`）
* **三态视觉规范（带 `animateColorAsState` 平滑过渡）**：
  * **当前所在页 (`index == currentStep`)**：高亮暖黄 `#EAB308`。
  * **已完成页面 (`index < currentStep`)**：半透暖黄 `rgba(234, 179, 8, 0.34)`（`0x57EAB308`）。
  * **未到达页面 (`index > currentStep`)**：浅色模式 `rgba(120, 120, 128, 0.18)`；深色模式 `rgba(255, 255, 255, 0.16)`。

---

## 5. 逐页详细设计规范与交互逻辑

### 5.1 引导页 1 — 欢迎 (`OnboardingWelcome`)
* **顶部栏**：左侧 `01 / 05` 液体玻璃步骤胶囊；右侧 `Haptic Ready` 遥测胶囊 + 深浅色主题切换圆钮（`40×40`）。
* **核心视觉**：
  * 3D 云端开发插画（`seperate-image-3-1238b3.png`，`w-72`），底部叠加柔光晕衬底，随视差悬浮呼吸。
  * 主标题「欢迎」+ 副标题「学习、构建、启动，一切尽在您的 Android 设备上。」
* **能力预览交互**：
  * 三枚横向自适应能力胶囊：`Kotlin & Gradle`、`NDK & CMake`、`Zsh 终端`。
  * 点击任意胶囊触发 `SegmentTick` 触觉反馈，并实时更新下方 `#cap-caption` 说明文案。
* **底部导航**：**仅保留 1 枚居中超椭圆进度按钮**（「开始配置」+ 箭头透镜），外围第 1 段黄色弧线高亮。

### 5.2 引导页 2 — 权限申请 (`OnboardingPermissions`)
* **顶部栏与标题**：`02 / 05` 步骤胶囊；盾牌图标盒 + 「权限申请」标题及说明文案。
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

### 5.3 引导页 3 — 容器后端与 Rootfs 选择 (`OnboardingRootfs`)
* **定位与职责**：将原分散在终端页的容器后端与 Rootfs 发行版合并为专页，采用舒朗的双区卡片排版（`gap-gutter-lg`），避免信息拥挤并提升拇指点击舒适度。
* **顶部栏与英雄区**：`03 / 05` 步骤胶囊；`dns` 主色容器图标盒（`44×44`）+「容器与 Rootfs 选择」标题 +「选定容器运行后端与 Linux 发行版（Ubuntu / Debian）。」副标题。
* **区域 1 — 选择容器运行后端（2 列舒朗网格）**：
  * 右上角实时显示当前选中的后端摘要（默认 `PRoot · 免 Root`）。
  * 4 枚 `liquid-glass-card` 卡片（选中态叠加 `2px` 主色描边与 `check_circle` 图标）：
    1. **PRoot**（默认选中）：`免 Root 通用挂载，兼容性最佳`。
    2. **ProRoot**：`增强信号转发与文件锁支持`。
    3. **Chroot**：`原生内核性能，需 Root 权限`。
    4. **Android Shell**：右上角附带 `不推荐` 错误语义标签（`error-container`），说明 `无完整 Linux 包管理器支持`。
* **区域 2 — 选择 Rootfs 系统（仅保留 Ubuntu 与 Debian）**：
  * 为保证包管理器与 SDKMAN! 环境稳定性，**仅提供 `Ubuntu`（推荐）与 `Debian`（稳定）两大发行版**，不提供 Alpine / Arch / Android Shell 等不稳定系统。
  * 顶部双列切换胶囊：`Ubuntu (推荐)` / `Debian (稳定)`，切换后实时刷新下方版本列表与右上角 `#distro-summary`：
    * **Ubuntu**：`24.04 LTS (Noble)`（`arm64 · 142 MB · 推荐`，默认）、`22.04 LTS (Jammy)`（`arm64 · 136 MB`）、`20.04 LTS (Focal)`（`arm64 · 128 MB`）。
    * **Debian**：`12 (Bookworm)`（`arm64 · 118 MB · 稳定`）、`11 (Bullseye)`（`arm64 · 112 MB`）、`Testing (Trixie)`（`arm64 · 124 MB`）。
* **底部双超椭圆进度按钮**：左侧「上一页」（`56×56`）与右侧「配置工具链」（`176×56`，`arrow_forward`）跳转至第 4 页。

### 5.4 引导页 4 — SDK 与工具链配置（含 SDKMAN!） (`OnboardingToolchain`)
* **顶部栏与英雄卡**：`04 / 05` 步骤胶囊；横向 3D Gradle 插画卡片（`seperate-image-2-1-7ddeef.png`，`80×80`）+「SDK 与工具链」标题。
* **顶部快捷修复开关**：`修复 NDK / CMake`（`自动校验并修复原生编译链`）+ 右侧胶囊切换按钮（`未开启` ↔ `已开启`）。
* **工具链多版本手风琴下拉选择器**：
  * 顶部汇总行：「SDK 与构建工具链」+ 右侧实时计数「已选 4 项 · 1.08 GB」。
  * 4 行可展开手风琴下拉项：**Android SDK Platform**（`API 35` / `34` / `33`）、**Build-Tools**（`35.0.0` / `34.0.0` / `33.0.3`）、**Android NDK**（`r27c` / `r26d` / `r25c`，默认展开）、**CMake**（`3.30.5` / `3.22.1`）。
* **SDKMAN! JDK 安装卡片**：
  * **固定离线目录 + 命令拼接**：取消不稳定的 `sdk l java` 在线拉取，内置全部 16 家厂商共 120 个官方 JDK 版本，选中后实时更新 `sdk i <identifier>`（默认 `sdk i 21.0.13.1+2-zulu`）。
  * **可点击圆形感叹号气泡弹窗 (`RichTooltip / PopupWindow`)**：标题旁配置圆形 `!` 按钮（`24×24dp`），点击展开/收起 Rich Tooltip，解释为何需要 SDKMAN! 与前置依赖软件包 `apt install -y unzip zip curl wget tar git`（支持一键切换 `+ sudo`）。
  * **列表结构与推荐排序**：
    * 列表第 1 个 Item 为自定义搜索框 + `search` 图标实时过滤（支持按版本号或厂商代码搜索）。
    * **Zulu 系列置顶推荐**：`Zulu (推荐)` 分组固定排在列表最前方，左侧带有绿色圆点标记（`bg-swatch-meadow`）提示优先选用；其余 15 家厂商（`amzn`、`graalce`、`graal`、`bisheng`、`open`、`jbr`、`librca`、`nik`、`mandrel`、`ms`、`oracle`、`sapmchn`、`sem`、`tem`、`kona`）依次分组排列。
    * **单行视觉格式**：严格遵循 `[Java version] | [manufacturer]`（例如 `21.0.13.1+2 | zulu`），中间以 `1px` 竖线分隔。
* **底部双超椭圆进度按钮**：左侧「上一页」（`56×56`）与右侧「开始安装」（`176×56`，`arrow_forward`）跳转至第 5 页。

### 5.5 引导页 5 — 安装与初始化 (`OnboardingTerminalInit`)
* **定位与职责**：整个引导流程的最后一页（`05 / 05`），采用高信息密度但分界清晰的卡片架构，承接前两页选定的 **容器 + Rootfs** 与 **工具链 / SDKMAN! JDK** 配置，执行状态机驱动的自动化部署。
* **顶部栏与英雄区**：`05 / 05` 步骤胶囊；`64×64` 圆角液体玻璃插画盒（`seperate-image-2-95c8fa.png`）+「安装与初始化」标题 +「确认清单后一键部署本地开发环境。」。
* **1. 安装清单控件（Installation Manifest Widget）**：
  * 独立 `liquid-glass-card`（`rounded-2xl`），顶部栏左侧 `inventory_2` 图标 +「安装清单」，右侧「`4 项已选`」胶囊（**移除文件大小总计计算与预估耗时显示**）。
  * 内部采用 `divide-y` 分割线渲染 4 行精简摘要（不截断）：
    1. `容器与系统` → `PRoot · Ubuntu 24.04`
    2. `SDK & Build` → `API 35 · 35.0.0`
    3. `原生编译链` → `NDK r27c · CMake 3.30`
    4. `SDKMAN! JDK` → 绿色状态圆点 + `21.0.13.1+2-zulu`
* **2. 部署状态机、遥测条与 4 节点步骤条**：
  * **状态机徽章（FSM）**：右上角实时展示当前状态机节点（`FSM: IDLE` → `ROOTFS` → `APT_PKG` → `SDK_JDK` → `READY`，支持中断态 `PAUSED` 与异常态 `ERROR`）及百分比进度。
  * **三列实时遥测条（Telemetry Strip）**：
    * `网络`（如 `Wi-Fi 6`）
    * `ABI`（如 `arm64-v8a`）
    * `速率`（空闲 `0.0 MB/s` / 下载中 `18.4 MB/s` ~ `24.6 MB/s` / 完成 `已完成` / 异常 `超时`）
  * **4 节点极简步骤条**：`Rootfs`、`前置包`、`JDK`、`工具链`，随状态机推进点亮主色 `check_circle`。
* **3. 嵌入式终端小窗口（Compact PTY Mini-Window）**：
  * 恒定深色终端面板（`#0F0D13`），**日志视口高度提升 20%（`min-h-24` / `≥96dp`）**，不放置演示用的「重放」「模拟失败」按钮。
  * **顶部工具栏**：左侧 `terminal` 图标 + `zerostudio@android:~$ bootstrap-all`；右侧并排两枚胶囊按钮：
    * **`命令` 切换按钮**（`keyboard` 图标）：点击展开/收起底部自定义命令输入栏（`$ ` 前缀 + 输入框 + `执行` 按钮），支持输入 `uname -m`、`sdk ...` 等命令并回车执行、实时追加输出至终端视口。
    * **`复制` 日志按钮**（`content_copy` 图标）：一键复制当前终端全部日志至系统剪贴板，图标与文案瞬态切换为 `check` +「已复制」（`1.5s` 后自动恢复）。
* **4. 底部操作坞：双状态变形液体玻璃按钮与 Material 3 `TooltipBox` 反馈**：
  * **状态切换与形状变形**：
    * **待命态 (`IDLE`)**：全宽圆角长方形液体玻璃按钮（`rounded-2xl`，外包 `border-radius: 20px` `.liquid-well`），显示「开始安装」+ 右侧主色 `play_arrow` 圆形徽章；左侧保留 `56×56`「上一页」超椭圆按钮。
    * **安装中 (`INSTALLING`)**：点击「开始安装」后，**立即隐藏左侧「上一页」按钮**，主按钮平滑变形为 **`56×56dp` 居中圆形液体玻璃按钮**，内部嵌入圆形进度弧（`r=22.5`, `strokeWidth=3.2dp`），颜色为高亮黄 `#EAB308`，中心图标切换为 `hourglass_top`；再次点击可手动中断。
    * **中断态 (`INTERRUPTED / PAUSED`)**：圆形进度弧切换为琥珀色 `#F59E0B`，中心图标为 `pause`，点击可重新发起安装。
    * **失败态 (`FAILED / ERROR`)**：圆形进度弧切换为警示红 `#EF4444`，中心图标为 `error`，点击可重试安装。
    * **成功态 (`SUCCESS → READY`)**：进度达到 `100%` 时圆形进度弧切换为翠绿色 `#22C55E`，中心图标为 `check`；展示 `1.2s` 成功气泡反馈后，**恢复左侧「上一页」按钮**，主按钮平滑变形回圆角长方形并切换为**「进入主界面」**（`rocket_launch` 徽章），点击通过 `Intent(context, MainActivity::class.java)` 进入主界面。
  * **Material 3 `TooltipBox` 气泡提示弹窗（按钮正上方）**：
    * 遵循 Material 3 `TooltipBox` / `PlainTooltip` 规范，锚定于圆形按钮正上方 `12dp`（`bottom-full mb-3`），带底部居中指向尖角（Caret）与语义状态圆点：
      * 安装中：`正在部署 Rootfs · 25%（点击可中断）`（深灰底 + 琥珀圆点）
      * 成功：`安装成功！全部环境已就绪`（深绿底 + 翠绿圆点）
      * 中断：`安装已中断 · 点击圆形按钮重试`（深琥珀底 + 琥珀圆点）
      * 失败：`安装失败：镜像校验超时 · 点击重试`（深红底 + 红色圆点）

---

## 6. 无障碍与开发验收清单 (Accessibility & QA Checklist)

1. **触摸热区**：所有图标按钮、超椭圆进度按钮、终端工具栏胶囊与变形圆形按钮最小可点击尺寸均满足 `≥ 48dp × 48dp`（或外部 `liquid-well` 扩展热区）。
2. **语义标签**：所有纯图标按钮均配置 `aria-label` / Compose `contentDescription`（如「上一页，当前第 5 页」「切换深浅色主题」「查看 SDKMAN 与前置依赖说明」）；`TooltipBox` 气泡配置 `role="status"` / `LiveRegionMode.Polite`。
3. **对比度校验**：Light / Dark 双模式下文本与背景对比度均已通过自动化浏览器渲染校验（`0` 溢出、`0` 重叠、`0` 对比度错误、`0` 异常换行）。
4. **暗色主题同步**：右上角主题切换按钮实时切换 `dark` 类与 `dark_mode` / `light_mode` 图标，所有玻璃层、凹槽阴影、终端视口与进度弧轨道色均具备对应暗色变体。

---

## 7. 常见开发偏差与真机纠偏清单（对照实机截图修复）

在将本规范交付 Android 端（或使用外部代码助手生成 Kotlin）时，**必须**逐条核对以下 6 项常见偏差，避免重现真机截图中的视觉与交互缺陷：

1. **禁止给半透明玻璃卡片加 `Modifier.shadow()`**：
   * *错误表现*：卡片外围出现一圈发灰发脏的暗影光晕，透光感丧失。
   * *正确做法*：使用 `Haze`（`hazeSource` + `hazeEffect`）提供真实背景模糊，配合顶部亮白 `1dp` `Brush.verticalGradient` 描边与极浅的紫调 `drawBehind` 柔光，**绝对不要调用 `Modifier.shadow()`**。
2. **禁止固定底栏被中间内容顶出屏幕**：
   * *错误表现*：第 3 页内容过高时，底部 `SquircleProgressButton` 导航栏被挤出视口仅露出一截黄线。
   * *正确做法*：外层 `Column(Modifier.fillMaxSize())` 中，中间可滚动区域**必须**声明 `Modifier.weight(1f).verticalScroll(rememberScrollState())`，底部操作坞置于其下方并保留 `padding(bottom = 8.dp)`。
3. **第 3 页严禁套用旧版“Terminal Runtime”大卡片或弹出遮挡式 `DropdownMenu`**：
   * *错误表现*：出现「等待 RootFS 初始化」「检查」「运行身份（普通用户/Root 模式）」「开始安装 RootFS」或弹出菜单遮挡 Ubuntu/Debian 卡片。
   * *正确做法*：严格按 5.3 节实现**两大独立舒朗区块**——「1. 选择容器运行后端（2×2 网格）」与「2. 选择 Rootfs 系统（Ubuntu / Debian 双切换胶囊 + 内嵌展开的版本列表）」，**不设“开始安装 RootFS”按钮**，点击底部「配置工具链」进入第 4 页。
4. **超椭圆进度弧必须按 5 页（`totalSteps = 5`）等分，严禁硬编码 4 段**：
   * *错误表现*：进度弧在 4 个角上断裂错位，第 5 页无独立弧段。
   * *正确做法*：使用 `PathMeasure` 对内缩 `5.5dp` 的圆角矩形周长进行 **5 等分**（每段占 `20%` 周长、留白 `3.2%`），从顶部正中顺时针依次映射 `01/05` ~ `05/05`。
5. **背景必须是 `#FDF7FF`（浅）/ `#141218`（深）+ 径向柔光球，禁止纯白纯黑**：
   * *错误表现*：页面底色呈惨白 `#FFFFFF`，玻璃高光与背景无法形成层次反差。
   * *正确做法*：根容器使用 `Canvas` + `Brush.radialGradient` 绘制 2~3 枚大半径柔光球（详见 `ONBOARDING_COLORS_BLUR_CONFIG.md`）。
6. **主题切换按钮图标必须清晰**：
   * *错误表现*：黑色月亮图标被叠在白色八边形与灰色圆圈内。
   * *正确做法*：使用 `40×40dp` `CircleShape` 轻量玻璃胶囊（`.liquid-glass-pill`），内部直接放置单色 `Icons.Rounded.DarkMode` / `Icons.Rounded.LightMode`（`20dp`），无多余白色内底。
