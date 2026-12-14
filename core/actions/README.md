# ZeroStudio Unified Action System

本目录文档定义 ZeroStudio 下一代统一 Action、菜单呈现、页面导航和运行时执行基础设施的目标架构。目标是让同一套 Action 能被传统 Android View、Activity、Fragment、Jetpack Compose Screen、工具栏、菜单、命令面板、快捷键、上下文菜单、侧边栏、对话框和扩展模块一致调用。

## 文档索引

| 文档 | 内容 |
|---|---|
| [独立 Kotlin/JVM Core](./core/README.md) | Core 模块边界、运行时、Provider、Action Tree 与验证契约 |
| [统一架构设计](./UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md) | 分层架构、核心契约、菜单/导航/Compose Host、主题样式、UX 动效、运行时、稳定性与性能 |
| [源码文件地图](./UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md) | 当前源码入口、调用方地图、目标包结构、文件职责、迁移映射 |
| [实施路线图与验收标准](./UNIFIED_ACTION_SYSTEM_ROADMAP.md) | 阶段、依赖顺序、测试矩阵、性能基准和完成门槛 |
| [Material 3 组件目录与模板库](./MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md) | 官方 Material 3 控件族、Action 组件、菜单/工具视图模板、样例画廊和版本治理 |
| [现状源码评审](./CORE_ACTIONS_REVIEW.md) | 当前 main 分支旧实现的静态评审与风险记录 |
| [交互设计系统](./INTERACTION_DESIGN_SYSTEM.md) | Core Actions 生产级 UI/UX、触觉、动效、无障碍和输入规范 |
| [交互设计升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md) | 现有 Compose 控件逐文件升级范围、计划新增交互基础设施及顺序 |
| [Phase 5/7/8/9/10 开发计划与源码地图](./PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md) | Navigation Host、Compose Renderer、Feature Provider、Legacy Retirement 与 Hardening 的完整计划和文件地图 |

## 目标与边界

- Action Core 负责动作身份、定义、上下文、状态解析、注册、调度、执行结果和任务生命周期。
- Action Presentation 负责菜单、工具栏、按钮、命令面板、快捷键提示、布局、尺寸、字体、图标、颜色、主题、动效和无障碍呈现。
- Navigation 负责 Destination、Screen Entry、Back Stack、参数、恢复与 Host 分发；支持 Activity、Fragment、View、Compose Screen、Dialog、Bottom Sheet、外部目标和自定义 Host。
- Compose Material3 Renderer 是首选 UI 实现；不保留 Legacy View/Menu Adapter 或兼容 façade。旧调用方按业务域直接迁移到新 contracts，迁移完成后删除旧实现。
- 主题、排版、动效和尺寸配置不得进入 Action 执行核心，也不得改变 Action 的业务语义。

## 文档状态

这些文档是目标设计与实施约束，不代表所有目标 API 已经实现。当前代码范围、缺口与验证状态以 [实施路线图](./UNIFIED_ACTION_SYSTEM_ROADMAP.md) 和 [Core README](./core/README.md) 为准。源码地图会明确区分“当前存在”和“计划新增”；性能指标是待基准验证的工程门槛，不是未经测试的现有性能声明。


## Compose Material 3 Renderer

新 Compose Renderer 位于 `:core:actions:compose`，由 Android `:core:actions` 模块通过 API 依赖暴露。Renderer 只消费 Core 的 ActionDefinition、ActionState、ActionTreeSnapshot 和 typed result，不在 Composable 中解析业务 Handler，也不拥有长期任务生命周期。

当前已提交的组件包括：

- ActionTheme、ActionButton、ActionIconButton、ActionListItem
- ActionToolbar、ActionDropdownMenu、ActionContextMenu、ActionSelectionToolbar
- ActionNavigationBar、ActionNavigationRail、ActionCommandPalette、ActionDialog、ActionConfirmationDialog、ActionBottomSheet
- ActionIconContent 图标 resolver contract、ActionInvoker Dispatcher bridge

图标资源由宿主实现 `ActionIconContent`；动作调用通过 `ActionInvoker` 或宿主提供的 Dispatcher callback。任务 owner 必须由 Project/Editor/Host 生命周期创建和关闭，不能由短暂菜单或 Dialog composition 拥有。

该模块仍在 Phase 7 实施中。Android 编译、instrumentation、键盘/鼠标/触控、RTL/fontScale、TalkBack、IME、reduced-motion、窗口边界和生命周期验证完成前，不视为验收完成。


## Compose interaction policy

The Compose renderer now exposes a host-scoped semantic haptic adapter through `ActionTheme` and resolves reduced motion against Android's animator setting plus an explicit host override. Components must emit haptics only for accepted semantic transitions; ordinary clicks, repeated selection, progress updates and pointer frames are not blanket feedback events. The shared policy is an incremental implementation and does not imply full Phase 7 acceptance.


### Recent interaction adoption

Navigation Rail and Drawer use transition-only selection haptics; Command Palette maps the IME Search action to the first enabled result; confirmation dialogs emit semantic confirmation feedback only at the confirm callback. The dropdown semantic-description compiler defect found in Actions Core Validation #1205 has been corrected, but the new HEAD still requires CI verification. These are incremental Phase 7 changes, not an acceptance claim.


## Phase 8 Editor Runtime adapter status

The active `:editor-core:editor-runtime` now registers the Core Editor Selection and Text Clipboard providers through live-session gateways. Context capture is bound to the authoritative document revision and primary cursor endpoints. Clipboard operations use bounded snapshot reads and revision-fenced document transactions. This is a partial provider migration only: the Compose Editor Host snapshot/ActionInvoker binding and the remaining feature domains are still pending. See [the Phase 5/7/8/9/10 plan and source map](./PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md).


### 2026-12-15 active implementation boundary

The Editor Runtime now has Selection and Clipboard provider adapters, as recorded in the roadmap. The active Compose Editor Host is still the next integration dependency: it must consume live ActionTree/ActionState snapshots and dispatch through a host-owned ActionInvoker. The renderer is incrementally adopting shared semantic haptic/motion policy; Phase 7 remains unaccepted. Source presence and documentation alignment do not constitute build or device validation.
