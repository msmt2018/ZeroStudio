# Compose Editor API 与 Sora 适配实施规范

> 状态：API 第一阶段已建立初始契约；Sora 适配和 Compose 控件尚未实现。本文是实施边界和能力映射，不代表功能已经接通。

## 1. 产品目标

在 `editor-core/` 下建设 ZeroStudio 专用代码编辑器和纯文本编辑器。底层复用 `composite-builds/build-deps/editor` 中维护的 Sora Editor 能力，但最终编辑器表面、布局、输入、选择、绘制、工具栏和交互全部由 Jetpack Compose + Material 3 实现。

需要同时满足：

- IDE 代码编辑：多语言、语法高亮、智能缩进、补全、诊断、符号导航、折叠、格式化和代码操作。
- 通用文本编辑：大文件、搜索替换、编码/EOL 保真、列编辑、批量行操作和可靠保存。
- 大文档：完整 100 MiB 文件、数百万行、超长行、64 位全局偏移、无损分页窗口和流式 I/O。
- Android 触控、软键盘、硬件键盘、平板/折叠屏和桌面化输入方式。
- 可扩展语言服务、LSP、ATS/TSH、Tree-sitter、插件、命令和主题能力。

## 2. 不可违反的实现边界

1. 不继承 `io.github.rosemoe.sora.widget.CodeEditor`。
2. 不通过 `AndroidView` 嵌入 Sora 的 View 控件作为编辑器主体。
3. 不将 Sora 的 View、Activity、Context、View 生命周期或 View 绘制对象暴露到 `editor-api`。
4. 不复制根目录旧 `editor/` 中的旧实现或旧 API。
5. 不把 Sora 的 `Content` 直接指定为 100 MiB 文档的权威存储，除非完成 64 位偏移、内存、分页和无损语义审计。
6. 文档存储、编辑事务、语言解析、索引和 LSP 不依赖 Compose。
7. Compose 控件只消费稳定的 `EditorSession`、文档快照、命令和版本化装饰数据。
8. 所有异步语言结果必须携带文档版本；过期结果不得覆盖当前 UI。
9. 能力必须通过 provider/capability 明确声明。未接通的功能不得显示为已支持。
10. 所有多文件编辑、重构和批量替换必须经过版本检查、预览和事务应用。

## 3. 目标模块与依赖方向

```text
editor-core/
├── editor-api/          # 新公共 API；纯契约，不依赖 Compose/Sora
├── sora-editor/         # Sora 语言/分析能力适配边界，不包含 View 控件
├── editor-ui/           # 最终 Compose 编辑器 surface（后续按架构要求归并/更名）
├── editor-model/        # EditorSession、配置和状态实现
├── document-model/      # 文档身份、版本、64 位坐标、事务和快照
├── document-storage/    # Piece Tree / Piece Table 权威存储
├── document-paging/     # 全局索引、窗口缓存、预取和淘汰
├── document-io/         # 流式加载/保存、编码与换行元数据
├── editor-input/        # IME、键盘、选择和输入管线
├── editor-viewport/     # 视口、滚动、折叠和可见范围
├── editor-layout/       # 字体测量、断行、视觉行映射
├── editor-rendering/    # Compose 绘制模型、Token 与 Decoration
├── editor-language/     # 语言身份和能力路由
├── editor-treesitter/   # Tree-sitter 与增量语法树
├── editor-language-ats/ # ATS/TSH 适配
├── editor-analysis/     # 诊断、符号和分析编排
├── editor-search/       # 跨页搜索
├── editor-diff/         # Diff 与坐标映射
└── editor-lsp-*         # LSP 协议、传输和集成
```

模块清单以 `settings.gradle.kts` 和实际目录为准，不为追求目录齐全而重复创建模块。

依赖方向：

- `editor-api` 不依赖任何具体实现。
- `sora-editor` 依赖 `editor-api` 和 composite-build 中的 Sora。
- `editor-model` 实现 `editor-api` 的 session/state 契约。
- 文档模块实现文档契约；不得依赖 Sora View。
- `editor-ui` 依赖 API 和状态实现，Compose UI 不反向进入文档/语言层。
- 应用 IDE 工作台通过 `editor-api` 使用编辑器，不直接操作 Sora 对象。

## 4. 当前 API 初始覆盖

当前 `editor-core/editor-api` 已建立以下首批公共契约：

| 文件/区域 | 已定义内容 |
| --- | --- |
| `model/EditorTypes.kt` | DocumentId、DocumentVersion、64 位字节偏移、TextRange、UTF-16 行列、Selection、Viewport、编码/EOL 元数据 |
| `document/EditorDocument.kt` | Snapshot、有限窗口读取、EditTransaction、EditResult、Undo/Redo、SaveResult、文档变更监听 |
| `command/EditorCommand.kt` | 编辑、选择、剪贴板、行操作、注释、缩进、格式化、搜索、跳转和折叠命令 |
| `session/EditorSession.kt` | EditorConfiguration、EditorState、状态订阅、命令执行和语言会话挂接 |
| `language/EditorLanguage.kt` | LanguageDescriptor/Capabilities、SyntaxToken、Completion、Diagnostics、Symbols、Folding、Formatting、CodeAction |
| `features/EditorFeatureContracts.kt` | Search/Replace、Diff、Decoration、Folding、Navigation、WorkspaceEdit/Refactoring、Snippet、Keymap、InlayHint、CodeLens |
| `engine/EditorEngine.kt` | EngineFeature、EngineCapabilities、EditorEngine 创建入口 |
| `extension/EditorExtension.kt` | 语言扩展、命令处理器和扩展元数据 |

所有坐标语义必须继续明确：存储坐标为 64 位全局字节偏移；Sora/Android/LSP 的行列或 UTF-16 坐标只能通过显式转换层交换。禁止把 byte offset、UTF-16 offset、CodeEditor index、逻辑行列和视觉行混用。

## 5. Sora 源码能力审计

仓库当前 Sora 源码入口为 `composite-builds/build-deps/editor`，主工程通过既有 composite-build substitution 消费 `com.zerostudio.idea.build:editor`。不要在 `editor-core/sora-editor` 重复维护 Sora 源码。

### 5.1 Sora Language 层

当前 Sora `Language` 契约可见的能力包括：

- `AnalyzeManager`：语言分析生命周期和样式/分析结果调度。
- `requireAutoComplete`：工作线程补全请求和取消。
- `getIndentAdvance` / `useTab`：语言智能缩进。
- `getFormatter`：格式化器入口。
- `getSymbolPairs`：语言配对符号。
- `getNewlineHandlers`：Enter 行为处理器。
- `getQuickQuoteHandler`：选区输入时的引号处理扩展。
- `destroy`：语言实例资源释放。

适配时必须逐项审计线程要求、取消语义、ContentReference 数据读取、样式范围和生命周期。不能仅因接口存在就声明 ZeroStudio 已经支持该能力。

### 5.2 Sora CodeEditor / View 层

当前 Sora `CodeEditor` 明确继承 Android `View`，并承担大量 UI 职责。源码包含/关联的功能族包括：

- Android InputConnection、IME composing、ExtractedText、CursorAnchorInfo 和硬件 KeyEvent。
- 光标、选区、选择句柄、光标动画、触摸/鼠标/悬停/拖放和缩放手势。
- 行号、行信息面板、当前行/代码块高亮、滚动条、边缘效果和滚动事件。
- 行布局、软换行、Wordwrap/LineBreak layout、文本测量与绘制。
- 空白/Tab/换行可视化、缩进参考、字体、行距、字形连字和颜色方案。
- 语法 Span/Styles、额外样式、诊断标记、诊断 Tooltip、Inlay Hint、代码块样式。
- 自动补全窗口、文本操作窗口、上下文菜单、Magnifier、SnippetController。
- 搜索/选择交互、文本操作、组件注册、事件订阅和 release 生命周期。
- 迷你地图及其他可选组件（实际可用性需按当前源码具体实现核对）。

这些功能不能通过把 View 放进 Compose 来满足本项目要求。它们应拆成 API 状态/命令/数据契约，并由 Compose UI 逐项重新实现。

### 5.3 Xed-Editor 参考实现的可借鉴内容

指定版本的 `core/main/.../Editor.kt` 继承 `CodeEditor`，并提供以下功能清单：

- Material 3 ColorScheme / TextSelectionColors 到编辑器颜色方案映射。
- 字体与用户设置应用：Tab 宽度、行号、Sticky Scroll、快速删除、光标动画、字号、软换行、行距、空白显示、硬件键盘行为。
- 自动补全动画、自动闭合符号、Minimap 和搜索结果可见性。
- EditorConfig：indent style/size、tab width、EOL、final newline、trailing whitespace。
- TextMate 与 LSP 包装语言识别、语言配置和关键词补全。
- 文本操作窗口动作注册/注销、选中文本访问、URL 识别和 URL 优先的单词范围。

这些是 ZeroStudio 新 API 和 Compose 控件的需求输入，不是要求继承其 View 类或复制其实现。

## 6. Sora 能力到 ZeroStudio API 的映射原则

| Sora 原能力 | ZeroStudio API | Compose 实现/适配策略 |
| --- | --- | --- |
| Language / AnalyzeManager | LanguageSession、LanguageCapabilities、versioned diagnostics/tokens | 后台分析服务，结果携带文档版本 |
| CompletionPublisher | CompletionItem、completion capability | Compose popup/list，处理焦点、键盘和 IME |
| Formatter | TextEditProposal + EditTransaction | 格式化结果先做版本校验，再原子应用 |
| IndentAdvance / NewlineHandler | typed input/indent command provider | Enter 规则由输入管线调用，避免 UI 直接依赖 Sora |
| SymbolPairMatch / QuickQuoteHandler | pair/quote input capability | Compose 输入管线处理选区包裹、跳过闭合符号和组合态 |
| Styles / Span | SyntaxToken + EditorDecoration | Token/Decoration 转成 Compose 绘制段，不暴露 Sora Span |
| DiagnosticsContainer | Diagnostic + Decoration | Problems 数据模型和版本化标记 |
| InlayHintProvider | InlayHint | Compose 布局测量与绘制 |
| CodeEditor cursor/selection | EditorCursorState + EditorCommand | Compose selection/input state，统一 byte/UTF-16 坐标转换 |
| CodeEditor layout/renderer | EditorViewportState + editor-layout/rendering | Compose Canvas/DrawScope 与增量可视行布局 |
| AutoCompletion/TextAction windows | completion/action contracts | Compose Material 3 popup/contextual toolbar |
| Search UI | SearchProvider/SearchMatch | Compose 搜索栏、结果计数和跨页结果导航 |
| EditorColorScheme | EditorConfiguration + presentation theme | 直接映射 Material 3 color roles，主题变更不触发无关重解析 |
| SnippetController | SnippetDefinition/SnippetProvider | Compose placeholder session 和 Tab 导航 |
| CodeEditor event manager | typed editor events/subscriptions | 生命周期安全的 Kotlin event stream |

## 7. 功能能力全景

API 和实现必须覆盖路线图中的下列能力族。下列清单表示目标，不表示当前全部实现。

### 7.1 文本编辑和输入

- 插入/删除/替换、事务、撤销/重做分组和跨页编辑。
- 单光标、多光标、多选区、矩形/列选择、逐行选择、相同词多选。
- 字符/词/Token/行/视觉行/括号块/文档边界导航。
- 词、表达式、语句、括号块、函数体、类型和整行选择扩展。
- 自动闭合括号/引号、Surround、跳过闭合符号、输入法组合态。
- Enter 智能换行、智能缩进、粘贴缩进、缩进/反缩进、electric character。
- 复制/剪切/粘贴、快速删除、行复制/移动/删除/合并/拆分/排序/去重。
- 行注释、块注释、连续范围注释、空白与 EOL 可视化。
- IME、候选词、软键盘/硬件键盘切换、批量粘贴、焦点恢复。
- 宏/命令录制作为后续扩展，不进入首个可用版本门槛。

### 7.2 视口、布局和绘制

- 行号/相对行号、当前行/当前块、缩进参考线、Gutter、行信息。
- 软换行/不换行、横向滚动、超长行分段布局、逻辑行/视觉行映射。
- 代码折叠、嵌套折叠、折叠恢复和失效更新。
- Minimap（大文件采样和降级策略）。
- Breadcrumb、当前作用域和符号路径。
- 诊断、搜索、Diff、断点、覆盖率和语义 Token 多层 Decoration。
- 字体、字距、连字、行高、Tab 宽度、字体回退和等宽字体。
- 明暗/动态颜色、高对比度、屏幕阅读器、键盘可访问性。
- 可拖动分栏、面板尺寸记忆、底部工具面板、多窗格和窗口自适应。

### 7.3 语言智能和代码理解

- 语法高亮、增量解析、ERROR/MISSING 节点诊断。
- Completion、Signature Help、Hover、Inlay Hints、Code Lens。
- Document Symbols/Outline、Breadcrumb、Folding、语法感知选择。
- Definition、Declaration、References、Implementations、Type Hierarchy、Call Hierarchy、Workspace Symbols。
- Semantic Tokens 与 TSH Capture 分层处理。
- Quick Documentation、Context Actions 和 Quick Fix。
- 语言服务不可用时保留基础编辑、搜索和本地语法能力。

### 7.4 分析、重构和质量

- 未使用 Import/变量/成员、未解析符号、不可达代码和类型诊断。
- 复杂度、重复代码、TODO/FIXME、诊断分级、抑制和基线。
- Class/Package/Module/Call/Inheritance 依赖图、循环依赖和影响分析。
- Secret、危险 API、Manifest/Permission、WebView/Intent/IPC 静态规则。
- Rename、Extract、Inline、Move、Change Signature、Organize Imports、Safe Delete。
- Quick Fix、Preview Changes、Atomic Workspace Edit、冲突检查和失败回滚。
- 语义不确定时必须显示置信度和风险，不得将文本匹配结果冒充编译器事实。

### 7.5 搜索、比较和版本控制

- 全文、正则、大小写、整词、路径过滤、结果分组和历史查询。
- 跨页增量搜索、批量替换预览、版本冲突检查和事务应用。
- 行/词/字符/语法 Diff、三方合并、冲突块编辑。
- Git 状态、分支、提交、暂存、Blame、Hunk 和变更导航。
- 大文件搜索/Diff 必须流式或分块执行。

### 7.6 文档可靠性与 100 MiB

- 单一逻辑文档身份、64 位全局 byte offset 和显式坐标转换。
- Piece Tree/Piece Table 权威存储；分页是有界窗口缓存，不是独立文档。
- 流式读取/保存、SAF/文件描述符提供器、取消和原子替换。
- UTF-8/UTF-16 等编码检测、BOM、非法字节、LF/CRLF/CR 混合换行和 final newline 保真。
- 崩溃恢复、编辑日志、检查点、自动保存和未保存文档恢复。
- 外部变更检测、冲突比较、安全重载和合并。
- 不得为兼容 Sora 或 UI 而创建隐藏的完整文件 String/CharArray/ByteArray 副本。

## 8. 实施顺序

| 阶段 | 工作 | 验收 |
| --- | --- | --- |
| A — API | 完成 API 类型、命令、状态、能力、版本语义和文档 | API 无 Sora/Compose/View 泄漏；单元测试覆盖坐标和事务契约 |
| B — Source Audit | 审计 Sora Language、ContentReference、分析、补全、Formatter、Styles、组件和生命周期 | 每项功能标记可复用/需适配/View-only/不适用 |
| C — Document Bridge | 将 Piece Tree、64 位偏移、分页快照桥接到 Sora 可消费的有限窗口 | 不全量复制；边界/Unicode/跨页测试通过 |
| D — Language Adapter | 接入语言分析、补全、缩进、格式化、符号对和诊断 | 版本校验、取消、生命周期和线程测试通过 |
| E — Compose Surface | Compose 编辑器布局、绘制、输入、光标、选择、Gutter、滚动 | 无 CodeEditor View/AndroidView；IME/硬件键盘/触控测试通过 |
| F — Editing UX | 搜索、菜单、折叠、Minimap、Snippets、主题、EditorConfig | 功能开关与能力声明一致 |
| G — Intelligence | Tree-sitter/ATS、Outline、导航、诊断、LSP 和 Quick Fix | Fixture、版本化结果、端到端导航验证 |
| H — Large File | 100 MiB、数百万行、超长行、跨页搜索/编辑/撤销/保存 | 字节级一致、内存预算、滚动/输入帧率达标 |
| I — IDE Integration | Diff、Git、Build/Test/Debug、Workspace 和插件扩展 | 与 IDE 工作台解耦，所有跨文件编辑具备预览/回滚 |

## 9. 质量与验收门槛

- API：公共类型有 KDoc、坐标单位明确、版本语义明确、扩展兼容策略明确。
- 正确性：UTF-8 多字节、代理对、组合字符、CRLF、非法输入、跨页编辑和多光标。
- 输入：Gboard/常见 IME、硬件键盘、组合输入、选择句柄、长按、拖动、焦点切换。
- 性能：100 MiB 低/高语法密度、百万行、超长行、冷启动/增量解析、滚动和输入延迟。
- 内存：分别测量 Java Heap、Native Heap、PSS、mmap、页面缓存、布局缓存和解析快照。
- 稳定性：取消、异常、文件提供器失败、外部修改、并发快照、过期异步结果。
- 构建：主工程与 composite-build 依赖解析、Debug/Release、单元测试和 Android instrumentation。
- 状态标注：SPEC、SOURCE、WIRED、BUILD、TEST、DEVICE、PERF 分别记录；源码存在不等于可用。

## 10. 当前状态

- `editor-api`：首批模型、文档、命令、语言、会话、扩展、功能和引擎契约已建立。
- `sora-editor`：Gradle 适配模块入口已建立；尚无能力接通实现。
- `editor-ui`：仍需实现原生 Compose 编辑器 surface；不允许回退到 View 包装。
- 100 MiB：仍以现有新文档架构的 Piece Tree + paging + streaming 方案为权威路线，Sora 适配尚未验证。
- Build/Test/Device/Perf：尚未验证本分支的完整 Gradle 构建和 Android 设备行为。


## 11. LSP4J 强制架构补充

LSP 不是可替换的协议后端。ZeroStudio 的 LSP 公共 API、正式客户端、文档同步、能力协商、请求/通知、JSON-RPC 和生命周期必须统一使用 Eclipse LSP4J 1.0.0。

- `editor-api` 通过公开依赖 `libs.common.org.eclipse.lsp4j` 暴露 LSP4J 官方类型；LSP Session/Connection 不复制官方协议 DTO。
- `editor-lsp-model` 使用 LSP4J `Position`、`Range`、`TextEdit`、`DidOpenTextDocumentParams`、`DidChangeTextDocumentParams` 等类型构建版本化桥接。
- `editor-lsp-client` 使用 `LSPLauncher.createClientLauncher` 和 LSP4J `Launcher`，不得自写 Content-Length 帧或 JSON-RPC 编解码。
- `editor-lsp` 负责 initialize/initialized/shutdown/exit 状态编排，并读取 LSP4J `ServerCapabilities` 决定可用功能。
- LSP4J 的标准坐标在当前实现中明确协商为 UTF-16 行/列，ZeroStudio 文档位置仍是 64 位 UTF-8 byte offset；非 UTF-16 服务端初始化会失败，转换必须绑定不可变 DocumentSnapshot 和版本。
- 文档同步从 LSP4J ServerCapabilities 解析 NONE/FULL/INCREMENTAL、openClose、save；FULL 使用受限 post-edit 快照，INCREMENTAL 使用倒序范围编辑。
- 标准 `didOpen` 需要完整文本。当前实现为 `maxDocumentSyncBytes` 设置阈值，超过阈值时明确返回 Deferred，不构造完整文本副本。大文件继续使用本地 Tree-sitter/TSH；不能将 100 MiB 文档强制交给标准 LSP full sync。
- stdio 传输中 stdout 只能用于 LSP4J 协议，stderr 单独读取，避免语言服务器日志破坏协议流。

已落地的基础源文件：
- `editor-api/lsp/LspContracts.kt`
- `editor-api/lsp/LspPositionMapper.kt`
- `editor-api/lsp/LspTextEditMapper.kt`
- `editor-api/lsp/LspDocumentUriMapper.kt`
- `editor-api/document/DocumentLifecycle.kt` and `editor-api/command/AdvancedEditorCommands.kt`
- `editor-api/input/EditorInputContracts.kt` and `editor-api/layout/EditorLayoutContracts.kt`
- `editor-lsp-client/Lsp4jClientConnector.kt`
- `editor-lsp-client/ProcessLspTransport.kt`
- `editor-lsp-client/ForwardingLanguageClient.kt`
- `editor-lsp-model/LspDocumentSyncAdapter.kt` 与 `LspDocumentSyncSettingsResolver.kt`
- `editor-lsp/Lsp4jSession.kt` 与 `Lsp4jSessionFactory.kt`
- `editor-lsp/LspDocumentSyncCoordinator.kt`、`LspSessionRegistry.kt`、`LspRequestRegistry.kt`
- `editor-api/src/test/.../LspPositionMapperTest.kt`：UTF-8 byte offset / UTF-16 position 往返测试源码
- `.github/workflows/editor-core-validation.yml`：针对 editor-api 与 LSP4J 模块的构建/单测工作流（是否实际运行以 Actions check 为准）

这些文件是第一批 LSP4J 基础实现。Language feature 全量路由、动态注册、WorkspaceEdit 多文件事务、URI/SAF 映射、服务器安全策略、重启管理和完整测试仍按全面计划继续推进。详见 [Editor API comprehensive plan](./EDITOR_API_COMPREHENSIVE_PLAN.md)。


## 2026-12-11 implementation update — production contracts

### History cursor

The selected implementation is one indexed history sequence plus an integer cursor. The cursor is internal; stable state identity is represented by a never-reused history position. Undo and redo move the cursor and apply inverse/forward Piece Tree slice edits. Editing after undo truncates the redo suffix and releases its retained slices.

The low-level `PieceTreeDocumentBuffer` now implements this model and exposes:
- current document version and history position,
- undo/redo counts,
- a save-point identity and dirty-state calculation,
- owner-bound checkpoints captured before asynchronous writes,
- constant-time reachability validation when a save completes.

The default public history step ceiling is effectively unbounded (`Int.MAX_VALUE`); payload and retained-storage budgets remain separate resource controls. The public `DocumentHistory` controller, transaction grouping, coalescing, policy enforcement/pruning and `EditorDocument` integration are still required.

### Symbol resolution

The public API now defines version-pinned symbol requests, provider priority, immutable symbol results and completeness states. `:editor-core:editor-analysis` contains the first production provider router, which validates document identity/version, ranges and output budgets, and delays native provider disposal while requests are active.

The old `TreeSitterSymbolResolver` is not copied into the new modules. Its parser behavior must be reimplemented against the new snapshot contract and Tree-sitter/ATS providers, then old call sites migrated. The target module is `:editor-core:editor-analysis`; the public contracts remain in `:editor-core:editor-api`.

### Verification

New API and storage tests cover history cursor movement, clean/dirty transitions, redo-branch replacement, stale save checkpoints, cross-document checkpoint rejection, provider priority, stale symbol versions and deep result immutability. The editor validation workflow now compiles and tests `:editor-core:editor-analysis`. No current-head CI success is claimed until the workflow run completes.
