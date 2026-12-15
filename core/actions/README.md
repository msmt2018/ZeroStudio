# ZeroStudio Unified Action System

本目录文档定义 ZeroStudio 下一代统一 Action、菜单呈现、页面导航和运行时执行基础设施的目标架构。目标是让同一套 Action 能被传统 Android View、Activity、Fragment、Jetpack Compose Screen、工具栏、菜单、命令面板、快捷键、上下文菜单、侧边栏、对话框和扩展模块一致调用。

## 文档索引

| 文档 | 内容 |
|---|---|
| [独立 Kotlin/JVM Core](./core/README.md) | Core 模块边界、运行时、Provider、Action Tree 与验证契约 |
| [统一架构设计](./UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md) | 分层架构、核心契约、菜单/导航/Compose Host、主题样式、UX 动效、运行时、稳定性与性能 |
| [交互设计系统](./INTERACTION_DESIGN_SYSTEM.md) | Material 3 控件状态、触觉语义、动画、无障碍、手势和验收规范 |
| [交互升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md) | 现有 Compose 控件/模板/Host 的升级责任、场景覆盖与实施顺序 |
| [Phase 5/7/8/9/10 开发计划](./PHASE_5_7_10_DEVELOPMENT_PLAN.md) | 阶段基础实施方案 |
| [Phase 5/7/8/9/10 详细执行计划](./PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md) | 分批实施、阶段出口、依赖顺序、业务域迁移流程和硬化矩阵 |
| [Phase 5/7/8/9/10 源码地图](./PHASE_5_7_10_SOURCE_MAP.md) | 既有源码与候选新增源码的初始分层地图 |
| [Phase 5/7/8/9/10 详细源码文件地图](./PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md) | 文件级职责、模块归属、迁移入口、条件新增与 Legacy 退休候选 |
| [源码文件地图](./UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md) | 当前源码入口、调用方地图、目标包结构、文件职责、迁移映射 |
| [实施路线图与验收标准](./UNIFIED_ACTION_SYSTEM_ROADMAP.md) | 阶段、依赖顺序、测试矩阵、性能基准和完成门槛 |
| [Material 3 组件目录与模板库](./MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md) | Material 3 控件族、Action 组件、菜单/工具视图模板和版本治理 |
| [Material 3 控件组合与 Action 边界](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md) | 常用控件组合、显式注册、Renderer/Host 边界与不实施的自动发现方案 |
| [现状源码评审](./CORE_ACTIONS_REVIEW.md) | 旧实现静态评审与风险记录 |
| [早期合并计划](./PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md) | 历史综合材料；冲突时以当前拆分计划、地图和 Git Tree 为准 |

## 目标与边界

- Action Core 负责动作身份、定义、上下文、状态解析、注册、调度、执行结果和任务生命周期。
- Action Presentation 负责菜单、工具栏、按钮、命令面板、快捷键提示、布局、尺寸、字体、图标、颜色、主题、动效和无障碍呈现。
- Navigation 负责 Destination、Screen Entry、Back Stack、参数、恢复与 Host 分发；支持 Activity、Fragment、View、Compose Screen、Dialog、Bottom Sheet、外部目标和自定义 Host。
- Compose Material3 Renderer 是首选 UI 实现；不保留 Legacy View/Menu Adapter 或兼容 façade。旧调用方按业务域直接迁移到新 contracts，迁移完成后删除旧实现。
- 主题、排版、动效和尺寸配置不得进入 Action 执行核心，也不得改变 Action 的业务语义。

## 文档状态

这些文档是目标设计与实施约束，不代表所有目标 API 已经实现。当前代码范围、缺口与验证状态以 [实施路线图](./UNIFIED_ACTION_SYSTEM_ROADMAP.md) 和 [Core README](./core/README.md) 为准。源码地图明确区分当前存在与计划新增；性能指标是待基准验证的门槛，不是未经测试的现有性能声明。

## Compose Material 3 Renderer

新 Compose Renderer 位于 `:core:actions:compose`，由 Android `:core:actions` 模块通过 API 依赖暴露。Renderer 只消费 Core 的 ActionDefinition、ActionState、ActionTreeSnapshot 和 typed result，不在 Composable 中解析业务 Handler，也不拥有长期任务生命周期。

该模块仍在 Phase 7 实施中。Android 编译、instrumentation、键盘/鼠标/触控、RTL/fontScale、TalkBack、IME、reduced-motion、窗口边界和生命周期验证完成前，不视为验收完成。

## Material 3 控件组合范围

Actions 仅提供常用 Material 3 控件组合和明确用途的界面模板。组件、Provider 与模板通过普通 Kotlin API 显式声明/注册；Catalog 是静态维护目录，不做运行时反射扫描、注解批量发现或 KSP 自动注册。通用 Android Widget Designer、全量控件 Catalog 和第三方控件批量适配不属于当前范围。详见 [控件组合与边界决策](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md)。

## 交互升级与阶段执行

- [Interaction Design System](./INTERACTION_DESIGN_SYSTEM.md)
- [Interaction Upgrade Source Map](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)
- [Detailed Execution Plan](./PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md)
- [Detailed Source File Map](./PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md)
- [Unified Action System Roadmap](./UNIFIED_ACTION_SYSTEM_ROADMAP.md)

所有专题文件均按持续开发分支 PR #632 管理。测试源码地图与测试源码修改必须等待全部开发计划和源码地图完成；workflow 修复只处理真实构建根因，不得绕过失败任务。

## 当前阶段状态与文档权威顺序（2026-12-16）

- 交互规范以 `INTERACTION_DESIGN_SYSTEM.md` 为准；逐文件升级责任以 `INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md` 为准。
- Phase 5/7/8/9/10 的基础生产实施计划以 `PHASE_5_7_10_DEVELOPMENT_PLAN.md` 为准；分批执行与出口以新增的 `PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md` 为准。
- 阶段文件地图以 `PHASE_5_7_10_SOURCE_MAP.md` 与新增的 `PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md` 为准；总体现有源码索引以 `UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md` 为准；阶段状态与验收条件以 `UNIFIED_ACTION_SYSTEM_ROADMAP.md` 为准。
- `PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md` 保留为早期合并专题材料；冲突时以拆分计划/地图与当前 Git Tree 为准。
- Phase 5 Host、Phase 7 Renderer、Phase 8 Provider Migration 均未整体验收；Phase 9 尚未开始；Phase 10 尚未完成。文档写完不代表源码实现、测试或阶段验收完成。


## 场景覆盖补充（生产计划/源码地图）
- [Phase 5/7/8/9/10 全场景覆盖与完成计划](./PHASE_5_7_8_9_10_SCENARIO_COVERAGE_AND_COMPLETION_PLAN.md)
- [Phase 5/7/8/9/10 场景驱动源码责任补充地图](./PHASE_5_7_8_9_10_SCENARIO_DRIVEN_SOURCE_RESPONSIBILITY_MAP.md)

以上文件补充多项目/多窗口、生命周期恢复、异步竞争、输入与无障碍、失败/权限/partial、容量与安全等场景责任。它们不改变阶段状态；测试源码地图/源码开发仍须等生产开发计划和地图 Gate 完成。

## 当前 HEAD 逐文件责任地图
- [Current HEAD Source Inventory and Responsibility Map](./PHASE_5_7_8_9_10_CURRENT_HEAD_SOURCE_INVENTORY_AND_RESPONSIBILITY_MAP.md)

此清单依据 branch HEAD Tree核对 Core/Compose/Legacy当前实际源码；条件新增仍需API-gap和真实caller证明。测试源码地图/开发继续后置。