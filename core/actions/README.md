# ZeroStudio Unified Action System

本目录文档定义 ZeroStudio 下一代统一 Action、菜单呈现、页面导航和运行时执行基础设施的目标架构。目标是让同一套 Action 能被传统 Android View、Activity、Fragment、Jetpack Compose Screen、工具栏、菜单、命令面板、快捷键、上下文菜单、侧边栏、对话框和扩展模块一致调用。

## 文档索引

| 文档 | 内容 |
|---|---|
| [独立 Kotlin/JVM Core](./core/README.md) | Core 模块边界、运行时、Provider、Action Tree 与验证契约 |
| [统一架构设计](./UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md) | 分层架构、核心契约、菜单/导航/Compose Host、主题样式、UX 动效、运行时、稳定性与性能 |\n| [交互设计系统](./INTERACTION_DESIGN_SYSTEM.md) | Material 3 控件状态、触觉语义、动画、无障碍、手势和验收规范 |
| [交互升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md) | 现有 Compose 控件/模板/Host 的升级责任、场景覆盖与实施顺序 |
| [Phase 5/7/8/9/10 开发计划](./PHASE_5_7_10_DEVELOPMENT_PLAN.md) | Navigation Host、Renderer、Feature Provider、Legacy Retirement、Hardening 的详细开发计划 |
| [Phase 5/7/8/9/10 源码地图](./PHASE_5_7_10_SOURCE_MAP.md) | 当前源码、计划新增源码、迁移入口和计划退休源码的分层地图 |
| [源码文件地图](./UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md) | 当前源码入口、调用方地图、目标包结构、文件职责、迁移映射 |
| [实施路线图与验收标准](./UNIFIED_ACTION_SYSTEM_ROADMAP.md) | 阶段、依赖顺序、测试矩阵、性能基准和完成门槛 |
| [Material 3 组件目录与模板库](./MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md) | 官方 Material 3 控件族、Action 组件、菜单/工具视图模板、样例画廊和版本治理 |
| [Material 3 常用控件组合与 Action 表现边界](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md) | 常用 Material 3 控件组合、显式注册方式、Renderer/Host 边界与当前不实施的自动发现方案 |
| [现状源码评审](./CORE_ACTIONS_REVIEW.md) | 当前 main 分支旧实现的静态评审与风险记录 |
| [交互设计系统](./INTERACTION_DESIGN_SYSTEM.md) | Core Actions 生产级 UI/UX、触觉、动效、无障碍和输入规范 |
| [交互设计升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md) | 同一交互升级地图；逐文件范围、状态矩阵和实施顺序 |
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


## Material 3 控件组合范围

Actions 仅提供常用 Material 3 控件组合和明确用途的界面模板。组件、Provider 与模板通过普通 Kotlin API 显式声明/注册；Catalog 是静态维护的目录，不做运行时反射扫描、注解批量发现或 KSP 自动注册。通用 Android Widget Designer、全量控件 Catalog 和第三方控件批量适配不属于当前 Actions 范围。详见 [控件组合与边界决策](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md)。


## 交互升级与 Phase 5/7/8/9/10 专题文档

- [Interaction Design System](./INTERACTION_DESIGN_SYSTEM.md)
- [Interaction Upgrade Source Map](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)
- [Phase 5/7/8/9/10 Development Plan](./PHASE_5_7_10_DEVELOPMENT_PLAN.md)
- [Phase 5/7/8/9/10 Source Map](./PHASE_5_7_10_SOURCE_MAP.md)
- [Unified Action System Roadmap](./UNIFIED_ACTION_SYSTEM_ROADMAP.md)

所有专题文件均按持续开发分支 PR #632 管理。测试源码地图与测试源码修改必须等待全部开发计划和源码地图完成；workflow 修复只处理真实构建根因，不得绕过失败任务。


## 当前阶段状态与文档权威顺序（2026-12-15）

- 交互规范以 `INTERACTION_DESIGN_SYSTEM.md` 为准；逐文件升级责任以 `INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md` 为准。
- Phase 5/7/8/9/10 的生产实施计划以 `PHASE_5_7_10_DEVELOPMENT_PLAN.md` 为准；逐文件现状/目标地图以 `PHASE_5_7_10_SOURCE_MAP.md` 为准。
- 总体现有源码索引以 `UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md` 为准；阶段状态与验收条件以 `UNIFIED_ACTION_SYSTEM_ROADMAP.md` 为准。
- `PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md` 保留为早期合并专题材料；如与上述拆分后的计划/地图冲突，以拆分文件及当前 Git Tree 为准，后续应统一其状态而非复制出第三套路线图。
- Phase 5 Host、Phase 7 Renderer、Phase 8 Provider Migration 均未整体验收；Phase 9 尚未开始；Phase 10 尚未完成。测试源码地图与新增测试源码仍冻结，直至 Maps/Plans Gate 完成。
