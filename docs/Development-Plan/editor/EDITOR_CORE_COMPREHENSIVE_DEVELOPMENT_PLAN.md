> **MAIN BRANCH BASELINE UPDATE — 2026-12-12**  
> 当前 main 的 Editor Core Gradle 布局已从 27 个 project 收敛为 11 个目标模块。本文中原先按 26 个/27 个独立模块编排的职责章节保留为来源模块的历史设计与迁移说明；当前实施状态、实际源码数量、当前 project path 和 exact-head CI 证据，以 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 为权威。模块聚合不是功能完成；未存在的实现不得标为已完成。

# ZeroStudio Editor Core 全面开发计划与架构规范

> 状态：基于 main 分支源码审计形成的目标计划，不是功能完成报告。
> 审计基准：main 当前 Git Tree。每项能力必须区分 SPEC、SOURCE、WIRED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF。
> 目标：Android 原生 Compose 编辑器，覆盖专业文本编辑器、代码编辑器和 IDE 编辑能力；以 Android Studio 与 IntelliJ IDEA 官方公开功能为能力参照，不复制私有实现或宣称未经验证的功能等价。

## 1. 产品目标与边界

ZeroStudio Editor Core 不只是 TextField，也不只是语法高亮控件。它由七个层次组成：

1. 数据正确性：任意文本、编码、换行、Unicode、非法字节和编辑历史均可追踪，支持 100 MiB 完整文件编辑。
2. 文档引擎：单一逻辑文档、64 位全局 UTF-8 byte offset、版本化快照、Piece Tree 权威存储、事务、撤销/重做、无损分页、流式 I/O 和崩溃恢复。
3. 编辑交互：多光标、多选区、IME、键盘、触控、鼠标/触控板、矩形选择、命令、剪贴板和可访问性。
4. 呈现：增量布局、长行分段、软换行、Gutter、折叠、Minimap、Breadcrumb、语法/语义/诊断/搜索/Diff 多层装饰。
5. 语言与索引：Tree-sitter/TSH/ATS 语法事实、文件/声明/引用/依赖索引、诊断、补全、导航、代码动作和重构。
6. 协议：使用 Eclipse LSP4J 作为唯一标准 LSP/JSON-RPC 实现；本地分析与远端语言服务统一路由。
7. IDE 集成：项目文件、模块、构建、测试、Git、终端、调试器、Profiler、Decompiler、数据库/API 工具等通过宿主模块接入；Editor Core 只提供稳定编辑、导航、标记、任务和工具窗口集成契约。

Android Studio / IntelliJ IDEA 公开展示的代码补全、快速修复、检查、重构、导航、结构搜索、Live Templates、文件/符号搜索、项目分析、调试、测试、Profiler、Git、Terminal 等能力应形成能力矩阵。构建、调试、终端、版本控制、数据库、模拟器和部署不全部属于 Editor Core：由宿主工具模块负责，Editor Core 负责编辑上下文、命令入口、问题定位、Diff/Decoration 与工具面板桥接。

## 2. 已审计基线与必须纠正的冲突

### 2.1 当前源码基线

main 分支审计基准：`170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`（2026-12-12）。当前 26 个指定模块的物理源码状态以 Git Tree 为准：

- 有 Kotlin/Java 生产源码的模块包括：document-model（5）、document-paging（1）、document-storage（5）、editor-analysis（1）、editor-api、editor-compose（3）、editor-event（3）、editor-lsp、editor-lsp-client、editor-lsp-model。
- document-model 与 editor-event 已有真实生产源码和测试源码，不再是 scaffold；两者的生产接线和 exact-head 验证仍未完成。
- 仍为 scaffold/无 Kotlin/Java 生产源码的主要模块：document-io、document-recovery、editor-command、editor-decoration、editor-diff、editor-input、editor-language、editor-language-ats、editor-layout、editor-model、editor-rendering、editor-search、editor-treesitter、editor-viewport。
- editor-ui 与 editor-view 仍是物理目录/历史壳，不属于当前 settings include 的新编辑器运行链路；editor-view 目标为 RETIRED。
- editor-analysis 仍只有 DocumentSymbolResolverImpl 这一类符号 provider router，不等于完整项目索引或语义分析引擎。
- editor-compose 仍通过 AndroidView 承载 Sora CodeEditor；这是当前过渡 host，不满足最终原生 Compose 输入/布局/绘制目标，也未形成 Piece Tree 双向事务闭环。
- editor-lsp / client / model 已有 LSP4J 基础实现；WorkspaceEdit 执行、完整 feature facade、workspace sync、重启策略和端到端验证仍有缺口。

### 2.2 架构冲突处理决定

1. Piece Tree 是唯一权威存储，不新增第二个 Rope/Buffer。
2. 分页归属唯一：PieceTreeDocumentFragmentServer 当前位于 document-storage，与 document-paging 的 PieceTreePageCache 职责重叠。后续把 fragment/page cache、lease、预取、淘汰和预算统一归入 document-paging；document-storage 只保留快照和必要的底层索引接口。迁移前不允许两套 cache 同时成为权威路径。
3. 文档 owner 归属：PieceTreeEditorDocument 当前位于 document-storage，但其职责是公共 EditorDocument owner、事务、历史、监听和保存点编排。计划迁入 document-model；storage 仅暴露 Piece Tree 原语、版本快照和编辑操作。
4. 流式 I/O 分离：PieceTreeDocumentBuffer 当前包含流式加载/写出职责；保留低层 builder/reader/writer adapter，但把文件 provider、编码策略、BOM/EOL、外部变化和 I/O 生命周期编排归 document-io。
5. 原生 Compose 主编辑器：当前 SoraCodeEditor 的 AndroidView 承载是过渡适配，不是目标实现。editor-compose 最终不得通过 AndroidView 包装 Sora CodeEditor；必须直接组合 Compose 输入、布局和绘制层。
6. editor-ui / editor-view 清理：当前 settings 未 include 两者。遵循 NEW_EDITOR_ARCHITECTURE：将 editor-ui 目标职责规范为 :editor-core:editor-core 集成模块（目录重命名和 Gradle include 单独迁移）；editor-view 不进入新架构，保留迁移记录后删除物理空壳。地图中保留 editor-view 退役条目，不为它设计 Android View 源码。
7. LSP4J 是唯一标准协议实现；禁止自行实现 JSON-RPC framing、序列化、DTO 或 method registry。
8. 根目录旧 editor/ 只作历史资料，不复制、迁移或包装其实现作为新 Editor Core。

### 2.3 坐标与文本正确性规范

- 权威全局文本偏移：UTF-8 byte offset，Long。
- Piece Tree 内部坐标：当前实现为 UTF-16 code unit Int；只能经显式、版本绑定的映射器转换。
- 输入法/Compose selection：UTF-16 code unit；不得直接写入全局 byte offset。
- LSP Position：按 initialize 协商的 UTF-8/UTF-16/UTF-32 编码；使用 LSP4J 类型及版本绑定 mapper。
- 逻辑行、视觉行、屏幕像素坐标是不同坐标空间。
- 禁止在 UTF-8 多字节字符、UTF-16 surrogate pair、CRLF 中间生成非法边界。
- Unicode 处理必须区分 code point、grapheme cluster、word/subword、identifier、visual column 和 display width。
- BiDi、组合附加符、emoji ZWJ、variation selector、regional indicators、East Asian width、tab stop、字体回退和 ligature 都必须进入布局/选择测试。
- 非法字节不能在无提示的 replacement decode 后丢失。I/O 层必须提供严格拒绝、显式替换、原始字节保留/opaque-span 等可审计策略；保存时明确报告是否发生有损转换。
- LF、CRLF、CR 必须按原始分布保留；文件末尾换行状态、BOM 和 source/output charset 分离记录。

## 3. 核心运行时架构

### 3.1 文档数据通路

StorageProvider → StreamingDecoder → PieceTreeDocumentBuffer → DocumentSnapshot

DocumentSnapshot → DocumentCoordinateIndex → DocumentPageIndex/PageLease → Layout/Parser/Search

Input/Command → EditTransactionCoordinator → PieceTree → New DocumentVersion → EventFlow

DocumentSnapshot → StreamingEncoder → Atomic/Provider Output

所有消费者读取不可变、版本固定的快照或短期 lease；任何异步结果必须携带 documentId、documentVersion，以及适用时的 grammarRevision、indexRevision、providerId 和 sessionGeneration。

### 3.2 分层职责

- Storage 不知道 Compose、IME、LSP、搜索 UI。
- Paging 不拥有文本真相，只缓存从快照读取的有界窗口。
- Document Model 负责公共版本、事务、dirty/savepoint 和 owner 生命周期。
- Input 只把平台事件转换为编辑意图；Command 负责执行语义操作。
- Event 传递事实，不作为文档状态的第二权威来源；当前状态由 StateFlow/快照读取。
- Layout 负责逻辑文本到视觉行/像素几何；Rendering 只消费布局输出。
- Decoration 不修改文本；它按版本锚定范围，经过 edit transform 或失效。
- Tree-sitter/ATS 负责语法事实，不冒充类型系统/完整语言服务器。
- Analysis 组合语法、项目索引和 LSP 语义结果，明确每个结果来源和置信度。
- LSP 客户端仅通过 LSP4J；WorkspaceEdit 必须回到文档/工作区事务协调器执行。
- Compose host 负责生命周期和展示，不拥有另一份完整文本副本。

## 4. 版本、索引和缓存模型

### 4.1 索引分层

| 索引 | 主要内容 | Owner | 更新策略 |
|---|---|---|---|
| 文件索引 | 路径、扩展名、大小、mtime、URI、项目根归属 | editor-analysis / core project indexing adapter | 文件系统变更增量更新 |
| 文档行/坐标索引 | byte、UTF-16、UTF-32、行/EOL、稀疏 checkpoint | document-storage / document-model adapter | 编辑事务后增量更新或按版本重建 |
| 语法索引 | Tree-sitter tree、节点范围、错误节点、query captures | editor-treesitter / editor-language-ats | Tree edit + 增量 parse |
| 声明索引 | 类型、函数、字段、属性、命名空间、局部声明 | editor-analysis | 文档级增量替换 |
| 引用索引 | 读/写引用、调用点、import/use、符号目标 | editor-analysis | 声明/语义变化后局部重建 |
| 依赖索引 | import、继承、调用、模块依赖、包依赖 | editor-analysis | 有证据的关系边增量维护 |
| 文本搜索索引 | trigram/gram、大小写归一化映射、文件路径索引 | editor-search | 文档修改后增量更新；超大/二进制文件降级 |
| 诊断索引 | rule/source/severity/range/version/fix IDs | editor-analysis | 版本化批次替换 |
| 语义索引 | LSP/编译器类型、定义、引用、层级、文档符号 | editor-analysis + editor-lsp | 能力协商、版本和 workspace generation 绑定 |
| 布局缓存 | 行高、断行、glyph/run、可视行、字体度量 | editor-layout | viewport 和文本局部失效 |

索引持久化必须记录 schemaVersion、workspace identity、content fingerprint、language/grammar/provider version、build model revision 和 index generation。索引损坏或版本不兼容时可重建，不得覆盖源文件。增量更新失败时标记索引不完整并回退到可解释的局部扫描，不伪装成完整结果。

### 4.2 项目分析与语义可信度

- Tree-sitter AST 提供语法节点和结构边界，不等于编译器符号解析。
- ATS/TSH 捕获用于语法/样式规则，不提供完整 Outline、引用索引、类型推断或重构。
- 仅通过文本匹配、类名、Import 行推断的关系必须标记 heuristic。
- LSP/编译器返回的符号/引用必须记录 provider、server capability、document version 和 workspace scope。
- 索引结果至少区分 EXACT、SEMANTIC、SYNTAX_DERIVED、HEURISTIC、INCOMPLETE。
- Rename/Extract/Move 等危险操作必须有可验证符号绑定、冲突检查、Preview、expectedVersions 和原子事务/补偿；无法证明安全时拒绝自动应用。

### 4.3 大文档预算

- 默认目标：完整打开、编辑、撤销/重做、搜索、保存 100 MiB 文件。
- 禁止全文件 String、CharArray、ByteArray 物化。
- 页、解析树、布局、搜索、诊断和 snapshot 缓存必须有独立预算、统计、淘汰策略。
- 超长单行采用分段扫描、分段布局和有界窗口；不能假定页边界等于行/Token/字符边界。
- 100 MiB 文件若 LSP 需要完整 didOpen，必须按阈值明确降级，不得隐式创建完整 String。
- 对完整性、数据损失、取消和版本冲突的处理优先于单纯速度。

## 5. 对标公开功能的能力矩阵

| 能力域 | 目标能力 | 主要模块 |
|---|---|---|
| 基础文本编辑 | 插入/删除/替换、行操作、剪贴板、撤销重做、自动缩进、格式化、空白显示、换行/EOL、编码切换 | document-*、editor-input、editor-command、editor-compose |
| 专业代码编辑 | 多光标、多选区、矩形选择、括号匹配、配对输入、Surround、注释、代码折叠、结构选择、Live Templates、快捷键 | editor-input、editor-command、editor-language、editor-api、editor-compose |
| 编辑器导航 | 文件/类/符号/声明/引用/实现/父类/调用层级、Recent Files/Locations、Breadcrumb、Outline | editor-analysis、editor-search、editor-language、editor-lsp、editor-decoration |
| 代码智能 | Basic/Smart/Statement Completion、Hover、Signature Help、Inlay Hints、Code Lens、Semantic Tokens、Quick Documentation、Quick Fix、Intentions | editor-language、editor-analysis、editor-lsp*、editor-decoration |
| 检查与质量 | 实时语法诊断、静态检查、unused/unresolved、复杂度、TODO/FIXME、规则配置、问题面板 | editor-treesitter、editor-language-ats、editor-analysis、editor-decoration |
| 安全重构 | Rename、Change Signature、Extract/Inline、Move、Pull Up/Push Down、Implement/Override、Generate、Organize Imports、Safe Delete、Preview | editor-analysis、editor-command、editor-diff、editor-lsp |
| 搜索 | 文件/文本/正则/结构搜索、跨页搜索、工作区搜索、模糊文件/符号查找、Replace Preview | editor-search、editor-analysis、editor-command |
| 结构与索引 | File/Declaration/Reference/Import/Call/Inheritance/Module/Package index、Change Impact、Cycle Detection、API surface | editor-analysis、editor-language、editor-treesitter、editor-lsp |
| 呈现与体验 | Gutter、行号/相对行号、当前行/括号/作用域、Breadcrumb、Error Stripe、Minimap、Sticky Scroll、软换行、BiDi、ligature、whitespace | editor-layout、editor-viewport、editor-rendering、editor-decoration、editor-compose |
| 比较与协作 | Two-way/three-way diff、merge conflict、change markers、批量 WorkspaceEdit | editor-diff、editor-decoration、editor-command、editor-lsp |
| 工具链入口 | Build/Test/Run/Debug/Profile/Terminal/Git/Decompiler/Database/HTTP/API/AI | 宿主 tooling/debugger/git/terminal/decompile 等模块；Editor Core 提供命令、定位、标记和工具面板接口 |
| Android 专项 | Compose Preview/Live Edit、Manifest/资源/Gradle/NDK 导航、设备/模拟器诊断入口 | 宿主 Android tooling 与 editor-analysis 集成；不是 document-storage 职责 |

“对标”是公开能力覆盖目标，不承诺复制 Android Studio/IntelliJ 的私有索引、语言前端、商业插件或平台服务。每项能力都必须记录实际语言支持矩阵与 provider 来源。

## 6. 26 个模块的职责、交付与依赖方向

### 6.1 Document modules

#### document-storage
- 唯一权威 Piece Tree adapter；持久化树根快照、原子编辑批次、历史 Slice 引用、compaction 和 storage metrics。
- 负责 Piece Tree UTF-16 内部坐标与内部版本；公开 byte offset 转换只能通过显式 index adapter。
- 不负责 file URI、SAF、文件编码策略、页面预取或 UI。
- 当前 PieceTreeDocumentBuffer.kt、PieceTreeDocumentSnapshot.kt、PieceTreeUtf8CoordinateIndex.kt 保留并逐步拆分；PieceTreeDocumentFragmentServer.kt 迁至 paging；PieceTreeEditorDocument.kt 迁至 document-model。
- 验收：并发 snapshot、写锁/读锁、历史 Slice 生命周期、compaction 安全、版本单调性、100 MiB 流式编辑压力。

#### document-model
- 实现 EditorDocument owner、DocumentId/Version、事务协调、dirty/savepoint、外部版本冲突和跨模块 snapshot lifetime。
- 负责 byte-offset ↔ Piece Tree UTF-16 bridge 的协调和 transaction preflight；不实现第二套 buffer。
- 验收：事务原子性、版本冲突、cursor/delta mapping、savepoint、listener 顺序、owner close 与 snapshot lease 生命周期。

#### document-paging
- 唯一页面窗口体系：全局 byte/page index、页窗口读取、lease/pin、LRU/segmented LRU、预算、预取、淘汰、失效、超长行 continuation。
- 页面不是文档；缓存键必须包含 DocumentId、DocumentVersion、页范围/策略版本。
- 迁入 fragment cache，替换只按 UTF-16 Int 计算的孤立页缓存。
- 验收：跨页 UTF-8 scalar/CRLF、dirty edit、pin/eviction、invalidate race、prefetch cancellation、预算稳定。

#### document-io
- StorageProvider、文件/SAF/ContentResolver provider、streaming loader/saver、decoder/encoder、BOM/EOL/final newline、编码探测与转换、原子保存、外部文件变化和冲突报告。
- 明确输入/输出流所有权；分块处理；处理短读、部分写、取消、磁盘满、权限撤销、URI 失效。
- 非法字节采取显式策略，默认不得静默替换后声称无损。
- 验收：编码/EOL/BOM byte-for-byte round trip、100 MiB 流式保存、取消和 provider failure。

#### document-recovery
- append-only edit journal、周期 checkpoint、checksum、序列号、base revision、恢复验证、损坏尾部隔离、retention/compaction、成功保存后的清理。
- 与 Undo/Redo 分离；恢复日志不能作为普通历史栈替代品。
- 验收：进程被杀、写一半崩溃、重复恢复、日志截断/损坏、跨版本和大文档恢复。

### 6.2 Editor interaction modules

#### editor-api
- 唯一稳定公共契约层：模型、document/session/command/input/language/features/layout/LSP/encoding/extension contracts。
- 不放 Piece Tree、Compose View、ATS Native runtime、LSP transport、搜索索引实现。
- 延续现有 EDITOR_DEVELOPMENT_MAP.md 的 P0-P6 审计顺序；所有公共 API 标明坐标单位、版本、线程、取消、错误、所有权和兼容策略。
- 验收：API compile fixture、兼容性检查、契约/属性测试、KDoc 完整性。

#### editor-model
- 具体 EditorSession/EditorState 实现、光标/选择/多 pane 状态、编辑器配置、状态快照、会话恢复和 presenter-independent state。
- 与 editor-api 分离：API 定义契约，model 提供运行态实现；禁止第二套 Document model。
- 验收：StateFlow 发布一致性、并发 cursor/document version 协调、状态恢复和多视图共享文档。

#### editor-event
- 类型化领域事件流：DocumentChanged、SelectionChanged、ViewportChanged、DiagnosticsUpdated、IndexingProgress、LanguageCapabilitiesChanged、SessionLifecycle 等。
- 状态使用 StateFlow；一次性事实事件使用 SharedFlow/Channel；明确 replay、buffer、overflow、顺序、subscriber cancellation、异常隔离和关闭。
- 不复制 EventBus 的隐式全局状态；不允许 UI 层持有唯一事件真相。
- 验收：多订阅者、慢订阅者、背压、取消、顺序、关闭竞态。

#### editor-command
- CommandId/descriptor/arguments/context/result、注册与冲突策略、优先级、enabled/visible、handler chain、事务包装、取消、repeat/macro 和 undo 关联。
- 覆盖行操作、注释、缩进、格式化、选择、导航、折叠、搜索替换、重构、生成、快捷键命令。
- 所有修改必须走 DocumentTransactionCoordinator；不能直接改 Piece Tree。
- 验收：handler 短路/失败/取消、重复注册、事务失败回滚、命令可重放策略。

#### editor-input
- Compose/Android 输入适配：IME composing/commit/delete、硬件键盘、鼠标、触控、触控笔、selection handle、矩形选择、drag/drop、剪贴板、Magnifier、无障碍输入。
- Keymap resolver、chord、平台快捷键、冲突/上下文、key repeat。
- Smart pair/overtype、auto-close、surround、auto-indent、electric character、multi-caret typing。
- 输入事件只产生命令/编辑意图；所有 edit 走 command/document model。
- 验收：Gboard/第三方 IME、UTF-16 surrogate、composition cancel、hardware keyboard、pointer gesture race、多光标和矩形选择。

#### editor-compose
- 最终原生 Jetpack Compose 编辑器 surface；负责文本输入宿主、selection/caret/gesture/semantics 和组合各 rendering/layout/viewport 模块。
- 不再通过 AndroidView 包装 Sora CodeEditor；不持有全文件 String；通过 bounded page window 与 document transaction API 交互。
- 提供嵌入式编辑器、只读文本、代码编辑、Diff editor、可配置 Gutter/Minimap/软换行等。
- 验收：IME、触控、硬件键盘、无障碍、窗口自适应、超长行、100 MiB 文件可见窗口交互。

#### editor-ui
- 目标职责迁移为 editor-core 集成/编排模块；当前目录未 include。维护 EditorRuntime/EditorComponentGraph、依赖注入、session 生命周期、模块组装、工具面板/宿主集成 facade。
- 按 NEW_EDITOR_ARCHITECTURE 迁移为 :editor-core:editor-core 后，再将本文路径统一更新；不长期保留 editor-ui/editor-core 两套重复模块。

#### editor-view
- 退役模块。新架构禁止 Android View 编辑器主表面；不规划新的生产 View 源码。
- 删除前清点外部依赖、settings include、README 和历史迁移记录；所有能力迁入 editor-compose / editor-core。
- 不将 Sora AndroidView wrapper 当成 editor-view 的正式实现。

### 6.3 Layout, viewport and presentation

#### editor-viewport
- VisibleRange/ViewportState、scroll anchor、vertical/horizontal scroll、fold state、sticky scroll、overscan、prefetch hints、minimap mapping 和 viewport restoration。
- 只消费逻辑文档范围和布局几何，不测量 glyph、不绘制。
- 验收：百万行跳转、滚动锚定、折叠/展开、跨页滚动、缩放和窗口 resize。

#### editor-layout
- TextMeasurer adapter、font metrics、glyph/run layout、BiDi、grapheme boundaries、tab stops、line wrapping、visual row mapping、long-line segment index、hit test 和 incremental invalidation。
- Layout cache key 包含 documentVersion、font/config revision、wrap width、fold revision、viewport scale。
- 验收：混合 Unicode、BiDi、emoji ZWJ、ligatures、tab、软换行、极长行和字体回退。

#### editor-rendering
- Compose drawing primitives：text runs、syntax/semantic colors、selection/caret、current line、gutter、fold markers、whitespace、indent guides、error stripe、minimap sampling、inline widgets。
- 只消费 bounded LayoutSnapshot 和 DecorationBatch；不自行解析文档或扫描全文。
- 验收：局部重绘、帧时间/分配监测、动态主题、对比度、无障碍绘制语义。

#### editor-decoration
- Versioned Decoration model/layers：syntax, semantic, diagnostic, search, diff, breakpoint, execution, bookmark, user annotation。
- Range transform/stickiness、source priority、merge/conflict、viewport query、stale invalidation。
- 验收：编辑映射、跨页、重叠层优先级、批量更新和可见范围过滤。

### 6.4 Language, parsing, search and analysis

#### editor-language
- Language registry/descriptor、extension/MIME/file-name mapping、language capabilities、provider routing、feature aggregation、formatting/indent/pair rules、injection regions。
- 不实现 parser、ATS runtime 或 LSP transport。
- 验收：语言冲突、provider priority、能力变化、文件重载和动态注册。

#### editor-treesitter
- Native Tree-sitter runtime、grammar registry/ABI compatibility、parser lifecycle/pool、incremental tree edit/parse、query compile/execute、syntax error recovery、cancellation、native resource release。
- 不实现 ATS DSL，不承担语义类型推断。
- 验收：JNI/native crash、grammar mismatch、incremental edit correctness、large file parse budget、parser pool close race。

#### editor-language-ats
- Windbell TSH/ATS 适配器：profile discovery/load、ATS selector、embedded Tree-sitter Query、独立 optional Oniguruma Regex、capture normalization、style/theme mapping、versioned cache/invalidation。
- TSH 不是 Outline、Reference、Completion 或 LSP server；不把 Regex/ATS/Tree-sitter Query 混为一套语法。
- 验收：真实 TSH engine integration、UTF-16→UTF-8 range map、取消、profile reload、capture completeness 和 Native lifecycle。

#### editor-analysis
- Project analysis coordinator、declaration/symbol index、reference/read-write index、import/call/inheritance graph、workspace symbol search、diagnostic/inspection engine、quick-fix/refactoring planner、change impact、API surface and architecture rules。
- 与 core project/indexing 模块协作；先审计现有 core:indexing-api/core，不重复实现通用文件索引。
- 语义来源标记 EXACT/SEMANTIC/SYNTAX_DERIVED/HEURISTIC/INCOMPLETE；无语义证据不得提供“安全重构”。
- 验收：多模块 fixture、增量索引、索引重建、并发查询、跨文件 rename preview 和 stale result discard。

#### editor-search
- Document/workspace search、literal/regex/whole word/case/Unicode normalization、incremental cross-page scan、trigram index、fuzzy file/symbol search、replace preview、result navigation。
- 正则必须设置时间/步数/结果预算，避免灾难性回溯；搜索结果携带版本和精确 byte range。
- 验收：跨页/超长行/Unicode、100 MiB 搜索、取消、增量索引更新和替换版本冲突。

#### editor-diff
- Line diff (Myers + patience/histogram strategy)、intraline diff、two-way/three-way merge、hunk mapping、conflict model、apply preview 和 document coordinate transform。
- 大文档使用分块/分层 diff 与预算；不得强制把两个文件都 materialize 成 String。
- 验收：相同内容、移动块、空白/EOL、Unicode、binary detection、三方冲突和跨页映射。

### 6.5 LSP modules

#### editor-lsp-model
- LSP4J official DTO mapping、capability model、URI/workspace mapping、document sync plans、WorkspaceEdit validation model、server definition/config schema。
- 不负责启动进程/Socket，不实现 JSON-RPC。
- 验收：UTF-16/UTF-8/UTF-32、dynamic capabilities、sync modes、workspace URI and edit validation。

#### editor-lsp-client
- LSP4J LSPLauncher/Launcher、stdio/process/socket/Termux transports、LanguageClient forwarding、process exit/timeout/stderr、transport ownership and shutdown。
- Process execution 必须经过 workspace trust、executable policy、environment filtering、working-directory policy；stdout 仅供 JSON-RPC。
- 验收：loopback server、stderr flood、unexpected exit、cancel、process leak、transport close race。

#### editor-lsp
- Server session manager、initialize/capability negotiation、dynamic registration、document sync coordinator、request registry、feature facade、workspace routing、restart/backoff、progress and diagnostics integration。
- 所有请求能力门控，结果绑定 documentVersion/sessionGeneration；WorkspaceEdit 回交 document transaction coordinator。
- 验收：真实 LSP4J loopback、多服务器、多工作区、增量同步、full-sync threshold、restart and stale request rejection。

## 7. 目标源文件地图与命名规则

完整文件级规划见配套文件 EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md。

地图中的每个路径会标记：
- [EXISTING] main 分支已存在真实源码；
- [MOVE] 已有源码迁移到正确 owner；
- [REFACTOR] 已有源码拆分/替换；
- [NEW] 尚未创建的生产源码；
- [TEST] 对应测试；
- [RETIRED] 不再进入新架构。

新增文件必须先检索现有源码与 API，避免重复实现。计划文件不是创建空 class 的任务单；每个新文件必须承载可测试的生产职责。

## 8. 建议依赖 DAG

允许的方向（具体 Gradle project accessor 以 settings.gradle.kts 和 build scripts 为准）：

- document-storage → piecetable + editor-api contracts
- document-model → editor-api + document-storage
- document-paging → editor-api + document-storage
- document-io → editor-api + document-model + document-storage
- document-recovery → editor-api + document-model + document-io
- editor-model → editor-api + document-model
- editor-event → editor-api + coroutines
- editor-command → editor-api + editor-model + document-model + editor-event
- editor-input → editor-api + editor-model + editor-command + editor-event
- editor-viewport → editor-api + editor-model + document-paging
- editor-layout → editor-api + document-paging + editor-viewport
- editor-decoration → editor-api + editor-event + editor-viewport
- editor-rendering → editor-api + editor-layout + editor-viewport + editor-decoration + Compose UI graphics
- editor-language → editor-api + editor-event
- editor-treesitter → editor-api + document-paging + native Tree-sitter runtime
- editor-language-ats → editor-api + editor-language + editor-treesitter + Windbell TSH runtime
- editor-search → editor-api + document-model + document-paging
- editor-diff → editor-api + document-model + document-paging
- editor-analysis → editor-api + document-model + editor-language + editor-treesitter + editor-search
- editor-lsp-model → editor-api + LSP4J
- editor-lsp-client → editor-api + editor-lsp-model + LSP4J JSON-RPC
- editor-lsp → editor-api + editor-model + editor-lsp-model + editor-lsp-client + editor-analysis
- editor-compose → editor-api + editor-model + editor-input + editor-viewport + editor-layout + editor-rendering + editor-decoration
- editor-core integration (renamed from editor-ui) → compose host + orchestration services

依赖边必须保持无环。若某能力需要反向回调，使用 editor-api port/interface 或 event，不建立 implementation module 循环依赖。editor-view 不在 DAG 中。

## 9. 里程碑与依赖顺序

| 阶段 | 目标 | 主要模块 | 出口条件 |
|---|---|---|---|
| A0 Audit & cleanup | settings/目录/README/依赖图统一；解决 editor-ui/view 冲突 | 全模块 | Gradle project inventory 和 source map 一致 |
| A1 Document correctness | storage/model/coordinate/transactions/history | document-storage/model/api | Unicode/Long/version/atomicity tests |
| A2 Paging & I/O | page index/cache/lease、streaming IO、encoding/EOL | document-paging/io | 100 MiB byte integrity、bounded memory |
| A3 Recovery | journal/checkpoint/crash restore | document-recovery | kill/restart/recover fault injection |
| A4 Editing state/input/command/events | session、Flow、IME、multi-caret、command | editor-model/event/input/command | IME/device/keyboard/property tests |
| A5 Layout/viewport/rendering | long line、BiDi、wrap、gutter、minimap、Compose render | editor-layout/viewport/rendering/decoration/compose | device interaction + frame/perf baselines |
| A6 Local language foundation | grammar registry/parser/query/ATS | editor-language/treesitter/language-ats | grammar matrix + incremental parse |
| A7 Search & diff | cross-page search/index/regex/diff/merge | editor-search/diff | 100 MiB + property tests |
| A8 Project index & analysis | declarations/references/dependencies/inspections | editor-analysis | multi-module fixtures + incremental reindex |
| A9 LSP complete | lifecycle/features/WorkspaceEdit/dynamic registration | LSP modules | LSP4J loopback and real server integration |
| A10 IDE actions | refactorings/templates/structural search/quick fixes | analysis/command/language | preview + transactional apply |
| A11 Integration & quality | host integration, accessibility, device/performance matrix | editor-core + app tools | all acceptance gates pass |

实现可以并行，但依赖顺序不能颠倒：文档正确性先于索引；语法事实先于语义/重构；版本化数据先于 UI 呈现。

## 10. 全面验收门禁

### 数据与文本
- UTF-8/16/32、BOM、LF/CRLF/CR、final newline、非法字节、混合编码策略。
- Unicode scalar/grapheme/ZWJ/combining/BiDi/emoji/宽字符/Tab。
- byte-for-byte 保存一致性；显式记录有损操作。
- 多光标重叠、相邻编辑、撤销/重做、redo branch、savepoint 和 crash recovery。

### 大文档
- 1 MiB、10 MiB、100 MiB；百万行；超长单行；无换行文件；密集 CRLF。
- 冷打开、首屏、随机跳转、连续滚动、编辑、撤销、搜索、保存、恢复。
- 不创建全文件 String/CharArray/ByteArray；分别测量 Java Heap、Native Heap、PSS/RSS、page/cache/index sizes。
- 跨页 edit/search/parse/layout/diff；缓存 eviction/pin/cancel。

### 代码智能
- Grammar matrix、syntax error recovery、incremental parse equivalence。
- Definition/References/Implementation/Hierarchy、completion/resolve、hover/signature、diagnostics/quick fix、semantic tokens、folding、inlay/code lens。
- Index cold build/warm query/incremental invalidation/recovery。
- Rename/Extract/Move/Change Signature 的 Preview、冲突拒绝和 undo。
- 所有 heuristic 结果有来源标签，不得标记为 semantic certainty。

### Compose 与交互
- Gboard/第三方 IME、硬件键盘、触控、鼠标、触控笔、选择手柄、drag/drop、剪贴板。
- Accessibility semantics、TalkBack、键盘焦点顺序、对比度、动态主题。
- Compact/Medium/Expanded、横竖屏、分屏、窗口 resize、折叠设备。
- 不允许 AndroidView/Sora CodeEditor 作为主编辑表面。

### 协议和工具
- LSP4J loopback、stdio、Socket、Termux、初始化、能力协商、动态注册、取消、崩溃、重启。
- WorkspaceEdit 多文档冲突/失败补偿。
- Build/Test/Debug/Git/Terminal/Profiler 等外部工具的集成由宿主模块验证，不在 Editor Core 内伪造工具实现。

## 11. 状态和维护规则

每个文件和能力都必须采用以下状态：

- SPEC：仅有设计。
- SOURCE：存在生产源码。
- WIRED：进入真实运行链路。
- BUILD：目标分支 Gradle 构建成功。
- UNIT_TEST：对应测试成功。
- INSTRUMENTED：集成/仪器测试成功。
- DEVICE：指定设备和 OS 验证成功。
- PERF：给出设备、数据集、提交 SHA、指标和基准报告。
- RETIRED：不再使用。

不能因为 README 有描述、Gradle module 存在、API 接口存在或测试源码存在，就标记功能完成。每轮开发前重新读取 main 与相关 PR，确认文件 owner 和未合并变更；完成后同步本计划、源码地图和模块 README。

## 12. 官方公开能力参照

- Android Studio：官方 IDE 介绍、UI、代码补全、导航、Lint/inspection、测试和 Android tooling。
- IntelliJ IDEA：Editor basics、Write and edit source code、Project analysis、Code completion、Refactoring、Structural Search and Replace、Debugger、Profiler、Terminal、Version Control 等公开文档。
- 这些来源用于定义可观察能力矩阵；实现策略以 ZeroStudio 自己的架构、许可证和运行环境为准。

相关资料：
- https://developer.android.com/studio/intro/index.html
- https://developer.android.com/studio/intro/user-interface
- https://www.jetbrains.com/help/idea/discover-intellij-idea.html
- https://www.jetbrains.com/help/idea/project-analysis.html
- https://www.jetbrains.com/help/idea/working-with-source-code.html
- https://www.jetbrains.com/help/idea/structural-search-and-replace.html
- https://www.jetbrains.com/idea/features/

---

结论：先完成 A0-A3 的数据正确性和大文件底座，再建设输入/布局/呈现和语言索引。不能以快速铺满空 Kotlin 文件代替真实实现；每个模块都必须按职责实现、测试和集成。


## 13. Paged Document Engine（架构扩展）

原 26 个模块计划中，`:document-paging` 是唯一 page index/cache/fragment lease 所有者。为分离“页面缓存机制”和“分页会话运行时编排”，新增 `:editor-core:paged-document-engine`。这是显式架构扩展，不改变原模块职责，不允许第二份缓存或文本存储。

### 职责

- 单文档分页会话生命周期、状态机、generation fencing。
- 对 immutable DocumentSnapshot 发起 bounded window demand。
- 可见范围/overscan/preload 需求协调、请求去重、优先级和取消。
- 编辑版本变化后的页面失效与 stale completion 拒绝。
- 向 viewport/layout/search/parser 提供版本固定的有界窗口。

### 关键边界

- Piece Tree 仍是唯一逻辑文本权威存储。
- document-paging 是唯一 page index/cache/lease/eviction/budget owner。
- PDE 只协调，不缓存第二份页面文本，不直接修改 Piece Tree。
- document-model 负责 EditorDocument、版本、事务和历史。
- document-io 负责源文件、流式解码/编码、BOM/EOL、无损字节和原子保存。
- 64 位全局坐标使用 UTF-8 byte offset Long；Piece Tree UTF-16 Int 仅在显式 mapper 内部使用。
- 当前 Piece Tree 的低驻留 source-backed backing 尚未完成，因此不能仅凭 PDE 模块存在就宣称 100 MiB bounded-memory 已达成。

### 交付计划与地图

详细设计、Data Structures、Algorithms、虚拟分页机制、状态机、分页文本/长行处理、缓存预算、故障模型、100 MiB 验收、源码地图和测试地图统一维护在：

- `docs/Development-Plan/editor/paged-document-engine/PAGED_DOCUMENT_ENGINE_ARCHITECTURE.md`
- `PAGED_DOCUMENT_ENGINE_DEVELOPMENT_PLAN.md`
- `PAGED_DOCUMENT_ENGINE_SOURCE_FILE_MAP.md`
- `PAGED_DOCUMENT_ENGINE_TEST_SOURCE_FILE_MAP.md`

当前仅完成 PDE-0 的 Android library module、状态模型、generation-fenced 状态机和单元测试源码。后续按 PDE-1 至 PDE-8 交付，不提前标记 WIRED / BUILD / UNIT_TEST / DEVICE / PERF。

## 14. main 分支源码进度复核（2026-12-12）

> 本节以 main HEAD `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7` 为审计基准。若前文历史阶段记录与本节冲突，以本节和 Git Tree 为准。源码存在、测试源码存在、运行链路接通、构建通过和设备验收是不同状态。

### 14.1 已合并到 main 的近期增量

| 合并 | main 合并提交 | 实际进展 | 当前边界 |
|---|---|---|---|
| PR #616 | `7d3166ccb31a43b6a8080861678a381417add28f` | 文档坐标桥接与 revision state 基础 | 仍未替代 document-storage 中的公共 EditorDocument owner |
| PR #617 | `a180f7eaf92d28998d9f8210f31ba4115e3cfb3b` | editor-event typed Flow adapter | 尚无 document-model/editor-model 的生产发布者接线 |
| PR #618 | `6ed099b9dabfff4b0325b7b59615c30079a82094` | document-model P1 revision/dirty tracker、transaction 与 snapshot lease 源码 | 事务协调器尚未成为公共 EditorDocument 唯一 mutation gateway |
| PR #620 | `11438aaac1497f63c52409a4dac027c45144ad9e` | Flow Event P1 mainline 修复合并 | 必须以 exact-head CI 证明构建和测试 |
| PR #619 | `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7` | Material 3 Task Progress Panel | Actions Core 验证仍失败，不能标记 BUILD/UNIT_TEST 通过 |

### 14.2 当前模块进度

| 模块/能力 | main 源码事实 | 状态 | 仍需完成 |
|---|---|---|---|
| `:editor-core:editor-api` | 稳定 API、document/history、cursor/multi-cursor、input、language、LSP、encoding、text-boundary 等契约及测试源码 | CONTRACT / TEST SOURCE | 真实 owner、provider、命令与输入链路集成；exact-head 测试 |
| `:editor-core:document-storage` | Piece Tree buffer、snapshot、UTF-8 coordinate index、PieceTreeEditorDocument、fragment server | SOURCE / PARTIAL | 保持唯一文本存储；把 owner 迁入 document-model，把 fragment cache/lease 迁入 document-paging |
| `:editor-core:document-model` | 5 个生产源码：DocumentCoordinateBridge、DocumentDirtyTracker、DocumentRevisionState、DocumentSnapshotLeaseRegistry、DocumentTransactionCoordinator；5 个测试源码 | SOURCE / TEST SOURCE | 接管公共 EditorDocument owner；统一 snapshot lease 入口；完成提交后事件发布；接入实际调用方 |
| `:editor-core:document-paging` | PieceTreePageCache 及测试 | SOURCE / PARTIAL | 合并 fragment server 的唯一缓存/lease owner；跨页、pin/eviction、预算和并发验证 |
| `:editor-core:paged-document-engine` | PagedDocumentEngineState、PagedDocumentStateMachine 及测试 | SOURCE / TEST SOURCE | 完成 request/window orchestration、去重、prefetch、取消和 viewport 接线 |
| `:editor-core:editor-event` | EditorDomainEvent、EditorEventBus、EditorEventHub 及 EditorEventHubTest；依赖 `:flow-event:flow-event-core` | SOURCE / TEST SOURCE | 从已提交文档事务发布；接入 session lifecycle；workspace/project scope 按 owner 逐步增加 |
| `:editor-core:editor-analysis` | DocumentSymbolResolverImpl 与测试 | SOURCE / PARTIAL | Tree-sitter/ATS provider、项目索引、诊断和语义事实仍未完成 |
| `:editor-core:editor-compose` / `:sora-editor` | SoraCodeEditor AndroidView host、state、line index；Sora adapter 源码 | SOURCE / PARTIAL | 当前不是纯 Compose 原生渲染；目标 Compose 输入/布局/绘制和 Piece Tree 双向事务链路未完成 |
| `:editor-core:editor-lsp*` | LSP4J model、client transport 和 session 基础源码 | SOURCE / PARTIAL | WorkspaceEdit 执行、feature facade、workspace sync、重启和端到端验证 |
| 其余 editor interaction/presentation 模块 | 多个目录仍只有 Gradle scaffold/README/Manifest | SPEC / SCAFFOLD | 按依赖顺序实现，不创建空类充数 |

### 14.3 运行链路与验证边界

当前 main 的两个相关 Actions 运行均失败，不能将本次合并视为构建通过：

- **Actions Core Validation #383**，Run `48932481565`，HEAD `170c0cd5`：Core JVM verification 成功；Material3 Compose renderer/instrumentation test source 编译失败，日志报 `Unresolved reference 'assertDoesNotExist'`。
- **Build Android APK #3313**，Run `48932481597`，同一 HEAD：Native PuppyGit libraries 构建步骤成功；Gradle 验证在 `:editor-core:sora-editor:compileDebugKotlin` 失败。主要错误为 `collection`、`IntSet`、`MutableIntList` 未解析，以及 Sora 源码中资源符号 `R` 未解析；后续测试与 APK 上传步骤被跳过。
- 本次没有取得 document-model/editor-event 的 exact-head 专项测试成功记录。相关 BUILD、UNIT_TEST 均保持 UNVERIFIED。
- 没有 100 MiB 完整打开/编辑/撤销/搜索/保存的设备报告；DEVICE/PERF 仍为 MISSING。

### 14.4 修正后的实施优先级

1. **P0 — owner 收敛：** 将 PieceTreeEditorDocument 的公共 owner、事务、history、listener、savepoint 迁入 document-model；所有 mutation 只能经过 DocumentTransactionCoordinator；将 snapshot() 统一接入 DocumentSnapshotLeaseRegistry。
2. **P0 — event 接线：** 在事务锁释放且 Piece Tree commit 成功后，通过 editor-event/Flow Event 发布 DocumentChanged；失败事务不得发布；补并发、顺序和关闭竞态集成测试。
3. **P1 — 唯一分页 owner：** 将 PieceTreeDocumentFragmentServer 的 cache/lease/pin/eviction/prefetch 迁至 document-paging；禁止 document-storage 与 document-paging 并行持有权威缓存。
4. **P1 — IO 与恢复：** 实现 document-io 的 provider/encoding/BOM/EOL/streaming save 和 document-recovery journal/checkpoint；解决混合换行和非法字节的无损表示。
5. **P2 — session/command/input：** 实现 editor-model、editor-command、editor-input，并接入 EditorSession、EditorState 与 editor-event；明确 StateFlow 当前状态和事实事件的边界。
6. **P2 — Compose 主编辑器：** 完成 editor-viewport/layout/rendering/decoration 与原生 Compose 编辑表面；移除对 Sora AndroidView 作为最终 UI 的依赖，保留 Sora 仅作为语言/分析适配边界。
7. **P3 — 语言与检索：** 接入 Tree-sitter/TSH/ATS、增量分析、跨页 search/diff、LSP4J WorkspaceEdit。
8. **P4 — 验收：** exact-head Gradle、JVM 单测、Compose instrumentation、100 MiB/百万行/超长行、字节无损、内存/RSS、取消/恢复和真机性能。

### 14.5 状态标记纪律

- `SOURCE`：生产源码文件真实存在。
- `TEST SOURCE`：测试源码真实存在，不代表已执行。
- `WIRED`：调用方/生产 owner 已接入真实链路并有集成证据。
- `BUILD` / `UNIT_TEST`：必须有 exact-head 成功运行。
- `DEVICE` / `PERF`：必须有设备、OS、数据集、SHA 和可复现指标。
- 合并 PR、存在 README、模块已 include 或测试文件已提交，均不能单独升级为功能完成。
