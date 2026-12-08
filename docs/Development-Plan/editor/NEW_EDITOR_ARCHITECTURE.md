# ZeroStudio 新编辑器架构与开发要求

> **文档状态：新架构基线 / 待实施与验证**  
> 本文记录新编辑器的目标架构和明确约束。它不是现有功能完成情况报告。所有实现必须以本文件和 BaseActivity 专项规范为准。

## 1. 总体原则与范围

ZeroStudio 的新编辑器是一次**从零设计的新实现**，不是旧编辑器源码迁移、改包名或简单封装。

必须遵守以下边界：

1. 仓库根目录 `editor/` 下的旧模块、旧实现和旧架构文档全部视为 **DEPRECATED（已废弃/仅供历史追溯）**。
2. 不得将根目录 `editor/` 下任何模块的源码复制、迁移、改名、改包或包装后用于新编辑器。
3. 不得把旧 `:editor:api` 当作新 `editor-api` 的实现基础。新 API 必须重新设计、重新编写。
4. `editor-ui` 的目标名称为 `editor-core`。它是编辑器核心集成层及最终编辑器控件/组件的组织入口，不代表所有代码必须堆入一个 Gradle 模块。
5. 新建 `editor-api`，定义新编辑器对外公开的稳定接口、契约、扩展点和必要的数据类型。
6. 新架构中移除 `editor-view`。不再以独立 Android View 编辑器控件作为新系统 UI 的实现方式；对应交互和呈现由原生 Compose 控件承担。
7. `editor-core/` 下所有模块的 UI、UX、控件、布局、手势、交互状态、过渡和动画，均使用 Jetpack Compose 实现。禁止新建传统 Android View/XML UI 实现作为替代路径。
8. 旧文档中有关复用旧编辑器模块、迁移旧源码或保留 View 编辑器的建议，均不再适用。

## 2. 新模块组织原则

新编辑器采用多模块架构。模块按稳定职责拆分，不以“减少模块数”为目标，也不把所有实现集中到 `editor-core` 单一模块。

### 2.1 核心模块角色

| 模块/区域 | 目标职责 |
| --- | --- |
| `editor-api` | 从零定义公开 API、文档访问契约、编辑器会话/配置契约、命令与扩展接口；不依赖具体 UI 实现 |
| `editor-core` | 编辑器集成与编排入口，组合各能力模块，提供最终可嵌入的 Compose 编辑器控件及宿主接入接口 |
| `document-model` | 单一逻辑文档身份、版本、64 位全局偏移、编辑事务、快照、脏状态、撤销/重做语义 |
| `document-storage` | 文本权威存储结构及 Piece Tree/Piece Table 等底层存储实现 |
| `document-paging` | 全局页索引、窗口化缓冲区、预取、固定与淘汰；页面只是缓存窗口，不是独立文档 |
| `document-io` | 流式读取/写入、编码/BOM、换行元数据和存储提供器适配 |
| `document-recovery` | 崩溃恢复检查点、增量编辑日志与恢复流程 |
| `editor-model` | 编辑会话、光标、选择、配置及与呈现无关的编辑状态 |
| `editor-event` | 文档、光标、选择、视口、语言等领域事件 |
| `editor-command` | 类型化命令、注册、能力检查、执行和事务协调 |
| `editor-input` | 键盘、IME、组合输入、光标移动、选择与输入命令管线 |
| `editor-viewport` | 可视范围、滚动、折叠与文档坐标/视口坐标协调 |
| `editor-layout` | 文本测量、断行、软换行、视觉行映射及增量布局 |
| `editor-rendering` | Compose 编辑器所需的可视文本、Token、装饰绘制模型与调度；不得引入 View 绘制控件 |
| `editor-decoration` | 诊断、搜索、Diff、标注等版本化范围装饰 |
| `editor-search` | 跨页增量搜索、结果范围与索引维护 |
| `editor-diff` | 文档版本比较、变更范围与坐标映射 |
| `editor-language` | 语言身份、能力、语法选择及编辑器语言契约 |
| `editor-treesitter` / 语言适配模块 | Tree-sitter 运行时、解析器生命周期、语法加载、增量语法树及 TSH/ATS 适配 |
| `editor-analysis` | 后台诊断、符号、引用和版本化分析编排 |
| `editor-lsp-model`、`editor-lsp-client`、`editor-lsp` | LSP 协议模型、JSON-RPC 传输和编辑器集成，分离协议/传输/编辑器适配 |

上表是职责边界，不要求每个名称必须立即成为独立模块。最终模块清单应结合仓库现有新架构 Gradle 模块核对；不得为了套用清单而重复创建模块或破坏既有职责边界。

### 2.3 编辑器 Composite Build 开发入口

新编辑器虽然在主工程中按 `editor-core/` 组织 Gradle 模块，但**编辑器相关模块与依赖的开发工作仍统一使用仓库中的 `composite-builds/build-deps/editor`**。

执行要求：

- `composite-builds/build-deps/editor` 是编辑器相关依赖/构建逻辑的既定开发入口；新增、调整或维护编辑器相关的 included build、依赖构建脚本和配套开发配置时，继续在该目录对应的工程中进行。
- 主工程 `editor-core/` 负责新编辑器自身的模块组织、集成和应用接入；不要因为新建或重命名 `editor-core` 就把原本由该 composite build 管理的编辑器依赖开发工作迁入主工程模块。
- 主工程模块通过既定 composite-build / dependency substitution 关系消费对应构建产物或项目依赖；具体 project path、included build 名称和替换规则必须以仓库当前 Gradle 配置为准，不得臆造坐标或路径。
- 不要在主工程和 `composite-builds/build-deps/editor` 中重复维护同一份依赖源码/构建定义；需要新增编辑器相关依赖时，先检查该 composite build 是否已有对应模块或统一版本管理。
- 该开发入口约束与“禁止复用根目录旧 `editor/` 源码”并不冲突：`composite-builds/build-deps/editor` 是新架构指定的编辑器依赖开发位置，不代表可以从根目录 `editor/` 旧模块复制源码。

因此，开发时应区分三个边界：主工程 `editor-core/`（新编辑器功能模块与集成）、`editor-api`（全新公共契约）、`composite-builds/build-deps/editor`（编辑器相关依赖的 composite-build 开发入口）。

### 2.2 依赖方向

- `editor-api` 定义稳定契约，不依赖 Compose UI、Activity 或具体平台控件。
- 文档模型和存储层不依赖 Activity、Compose UI 或语言服务。
- 输入、视口、布局、渲染通过文档契约访问文档，不直接修改底层存储。
- Compose UI 依赖上层编辑器状态/控制接口，不反向污染文档存储和协议模块。
- 领域事件不依赖 Activity/Compose 类型。
- 避免循环依赖；实现依赖只能沿抽象契约指向低层能力。

## 3. Compose UI 与 Material 3 规范

新编辑器所有用户界面必须采用 Jetpack Compose，遵循 Material Design 3 的组件规范和交互语义。

这不是“添加 Material3 依赖”即可完成的要求。实现必须覆盖：

- 组件选择、布局结构和视觉层级；
- 颜色角色、明暗主题、动态颜色与对比度；
- Typography、字号层级、字重和行高；
- Shape、容器、边界、阴影/色调层级；
- 默认、按下、聚焦、选中、禁用、加载、错误等状态；
- 点击、长按、拖动、滑动、返回、键盘和 IME 等操作；
- 手势冲突处理、触摸目标尺寸、可访问性语义；
- 动画时长、缓动、状态转换和运动连续性；
- 屏幕阅读器、键盘导航、焦点顺序和高对比度适配；
- Edge-to-edge、系统栏、显示挖孔、手势导航和输入法 Insets。

编辑器自身的文本输入、选择、光标、滚动、折叠、拖动、弹层、工具栏、面板和设置界面均应以 Compose 状态驱动方式实现。禁止把传统 View/XML 控件嵌入作为新编辑器的默认实现。

## 4. 双重布局体系：规范化自适应 + 流式响应

新编辑器必须同时实现两种互补布局能力，不能只按比例缩放控件。

### 4.1 规范化自适应布局（Adaptive Layout）

根据**应用窗口**而非设备型号或物理屏幕尺寸决定布局。窗口尺寸、方向、分屏、自由窗口、折叠设备姿态和可用空间发生变化时，应改变布局结构和导航形态。

需要支持的典型变化包括：

- Compact：单主面板、紧凑工具栏、抽屉/底部面板；
- Medium：主编辑区与辅助区域按可用宽度组合；
- Expanded：多栏/多窗格布局，例如文件树、编辑区、检查器并列；
- 折叠/双屏：感知折叠特征和铰链区域，避免关键交互跨越不可用区域；
- 横竖屏、分屏和窗口缩放：运行时重新计算布局，不依赖重启或固定设备类型。

应优先采用官方 Compose Material 3 Adaptive 的窗口自适应信息、导航套件和 canonical pane scaffold；自定义布局应建立在同一套窗口策略之上。

### 4.2 流式响应布局（Responsive / Flow Layout）

在当前自适应结构内部，组件根据父容器实际约束自动换行、重排、压缩、扩展或滚动。适用于工具栏、操作组、标签、面板内容、属性区和辅助控件。

响应式布局必须考虑最小可用尺寸、内容优先级、溢出策略、可交互控件尺寸和文本本地化长度，不得简单地把所有元素等比缩小。

### 4.3 可复用布局公共 API

自适应和响应式能力不能只写在某个编辑器页面里。应在 `core/common` 中提供可复用的公共契约/Compose API，使应用其他功能模块也能采用同一套布局决策。

建议按以下层次组织（实际路径可根据现有 common 模块结构调整）：

- API/模型层：窗口尺寸类别、断点、窗口布局信息、布局策略、布局配置、窗格/导航策略；
- Compose 层：窗口自适应状态收集、AdaptiveLayout、Responsive/Flow 容器、导航适配组件；
- 平台适配层：窗口指标、折叠特征和设备姿态信息采集。

BaseActivity 负责接入和协调这些能力，不应把全部布局算法写进 BaseActivity。

## 5. 100 MiB 完整文件编辑目标

新编辑器必须从设计上支持直接打开、编辑和保存完整的 100 MiB 文本文件（行数可能达到数百万，且可能存在超长行）。

### 5.1 文档语义

- 始终只有一个连续的逻辑文档身份；分页不能把文件拆成多个独立文档。
- 搜索、编辑、选择、撤销/重做、解析和保存必须保持跨页语义。
- 内部使用 64 位全局字节偏移；显式转换 UTF-8 字节、Unicode code point、UTF-16、逻辑行/列和视觉行坐标。
- 页边界不得被假定为字符、UTF-8 序列、CRLF、逻辑行或语法 Token 的边界。

### 5.2 分页与缓冲

- 使用无损分页/裁切窗口缓冲机制，将完整文档映射为可加载、可淘汰的页面窗口。
- 页面是全局文档上的缓存窗口，不是独立文档或内容分片副本。
- 页面索引维护全局字节/行范围；窗口缓存必须有明确容量预算、固定计数、预取和淘汰策略。
- 脏数据必须保存在权威文档存储中，页面缓存淘汰不得丢失编辑。
- 超长行允许跨多个页面/布局片段，但仍是同一逻辑行。

### 5.3 性能与完整性约束

- 不得为了兼容旧接口而将完整文件解码为单个 String、CharArray 或 ByteArray。
- I/O、搜索、解析和昂贵布局计算必须增量执行并在 UI 线程之外运行。
- 保留 BOM、编码、换行分布（LF/CRLF/CR）和文件末尾换行状态；不得静默规范化源文件。
- 异步解析、搜索、诊断和布局结果必须携带文档版本，丢弃或安全重基于过期结果。
- 分别测量 Java Heap、Native Heap 和进程 RSS；缓存和快照保留必须有预算。
- 测试覆盖跨页编辑、跨页搜索、长行、Unicode、非法字节、撤销/重做、并发快照、流式保存、取消和存储提供器故障。

## 6. 与 core/common BaseActivity 的关系

新 BaseActivity 的详细需求单独维护于 [Compose BaseActivity 开发规范](../core/COMPOSE_BASE_ACTIVITY_SPEC.md)。

原则如下：

- BaseActivity 是应用级 Compose 宿主和公共能力协调入口。
- 通用能力以独立控制器/服务/CompositionLocal/可组合根节点等形式模块化，Activity 不承载所有业务实现。
- 各 Activity 不得重复实现主题、动态颜色、AMOLED、窗口自适应、语言、事件订阅、系统栏和 Insets 等公共逻辑。
- 页面仍可根据业务组合不同 UI，不应让 BaseActivity 变成强耦合的万能基类。

## 7. 实施顺序与验收

1. 标记根目录 `editor/` 旧文档和旧模块为 DEPRECATED，清除其作为新实现来源的歧义。
2. 盘点并确认 `editor-core/` 新模块清单和 Gradle include；不从旧 `editor/` 目录取源码。
3. 从零定义 `editor-api` 的公共接口与兼容策略。
4. 将 `editor-ui` 目标调整为 `editor-core`，同步目录、Gradle project path、依赖引用和文档。
5. 从新架构中移除 `editor-view`，以 Compose UI 组件承担相应能力。
6. 建立 core/common 公共自适应布局 API 和 Compose BaseActivity 公共能力层。
7. 按模块逐步实现文档模型、存储、分页、输入、布局、渲染、语言、搜索和 LSP。
8. 建立 Compose UI、窗口自适应、交互/可访问性和 100 MiB 性能测试。

完成标准：Gradle 模块关系无残留错误；新 API 不依赖旧 API 源码；新编辑器 UI 不依赖旧 View/XML 编辑器实现；所有窗口尺寸下布局行为可验证；100 MiB 测试达到声明的内存/响应目标且数据字节完整性通过。

## 8. 官方开发资料

以下资料用于实现时核对 API 和设计规则；依赖版本必须根据项目实际 Compose BOM/AndroidX 版本选择，不得直接照搬网页中的示例版本。

- [Build adaptive apps — Android Developers](https://developer.android.com/develop/adaptive-apps/guides/get-started-with-adaptive-apps)
- [Adaptive do's and don'ts — Android Developers](https://developer.android.com/develop/adaptive-apps/guides/adaptive-dos-and-donts)
- [Compose Material 3 Adaptive — API / Release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive)
- [Material 3 in Compose — Android Developers](https://developer.android.com/develop/ui/compose/designsystems/material3)
- [Window insets — Jetpack Compose](https://developer.android.com/develop/ui/compose/system/insets)
- [Set up edge-to-edge — Jetpack Compose](https://developer.android.com/develop/ui/compose/system/setup-e2e)
- [Set up window insets — Jetpack Compose](https://developer.android.com/develop/ui/compose/system/insets-ui)
- [Theming in Compose with Material 3 — Codelab](https://developer.android.com/codelabs/jetpack-compose-theming)
- [Piece Tree reference — VS Code](https://github.com/microsoft/vscode)
- [Tree-sitter documentation](https://tree-sitter.github.io/tree-sitter/)
- [Language Server Protocol](https://microsoft.github.io/language-server-protocol/)

---

**维护规则：** 架构变更必须同步更新本文和 BaseActivity 专项规范。任何与本文冲突的根目录 `editor/` 旧资料均以废弃资料处理，不得作为实现依据。
