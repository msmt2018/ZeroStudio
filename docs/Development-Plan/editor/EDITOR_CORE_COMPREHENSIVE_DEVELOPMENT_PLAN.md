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

### 2.1 当前源码基线（当前 11 模块权威布局）
历史 main 分支基线见 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md)，该审计日期之后的模块变化必须以当前分支 `settings.gradle.kts` 为准。本修复分支（2026-12-20）当前为 12 modules：editor-api、document-engine、document-paging、document-io、editor-runtime、editor-presentation、editor-tools、editor-language、editor-lsp、editor-lsp-android、editor-core、sora-editor。旧 26/27/11 modules 仅作对应历史时点的模块口径，不应混作当前计数。模块收敛不表示功能已实现、接线、构建或设备验收完成。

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

## 6. 当前 11 模块职责（历史 26/27 模块章节已被当前地图取代）
当前模块职责和目标 DAG 以新增 §15.8 为权威。旧 26/27 module map 仅为迁移前来源说明；禁止据其创建当前 project 或复刻旧路径。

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

## 8. 当前 11 模块依赖 DAG（权威版本见 §15.8）
原 26 模块 DAG 为迁移前历史；当前方向按 §15.8，并且每次修改都必须与 Gradle build scripts 核对。

### 9.1 editor-presentation：软换行长行分段接缝（2026-12-12）

- 新增 `WrappedFragmentSeamResolver`：只接纳完整的 Compose visual rows；当 segment context 在一行中途结束时，延迟最后一个可能被截断的 visual row，并从该 row 的起点继续测量。
- `TextLayoutEngine` 在 word-wrap 路径中不再使用固定 overlap context 作为下一段的 shaping 起点；每段从上一个已提交 visual-row 边界开始，避免上下文重叠导致的 wrap phase 漂移、重复行和遗漏范围。
- 每个 segment 仍受 `GlyphRunShaper.MAX_TEXT_UNITS` 和现有 viewport/read/caret-stop 预算约束；Piece Tree、DocumentSnapshot 和 UTF-8/UTF-16 坐标 owner 不变。
- 若一个最大有界 context 内没有任何完整 visual row，resolver 明确失败而不输出损坏的行范围；超宽字体/极端宽度下的单行跨窗口情形仍需专门策略与设备验证。
- 单元测试覆盖 seam ownership；Compose instrumentation 增加 24 KiB 长行跨 segment 的连续 byte range 与视觉行单调性验证。源码存在不等于 instrumentation 已执行通过。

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


## 13. Paged Document Engine — document-paging 内的逻辑子系统（非独立模块）

原 `paged-document-engine` 状态机和协调职责归入当前 `:editor-core:document-paging`。不创建独立 Gradle project，不拥有第二份文本或 page cache。

职责：单文档分页 session 生命周期、generation fencing、版本检查、窗口请求状态机、Page demand/request dedup/priority/cancellation、viewport/velocity bounded prefetch、long-line continuation/cross-page carry state。Page index/cache/lease/pin/eviction 的唯一 owner 仍是 document-paging。

当前路径：
- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/document/paging/PieceTreePageCache.kt`
- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentEngineState.kt`
- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentStateMachine.kt`

目标逻辑源码 [NEW]：`PagedDocumentEngine.kt`、`PagedDocumentEngineConfig.kt`、`PagedDocumentWindowController.kt`、`PagedDocumentRequestToken.kt`、`PageRequestDeduplicator.kt`、`PagePrefetchScheduler.kt`、`LongLineWindowPlanner.kt`、`CrossPageCarryState.kt`。配套测试覆盖状态转换、stale generation、取消竞态、去重、lease/cache budget、跨页 UTF-8/CRLF、超长行和 forward progress。

硬边界：Piece Tree/document owner 在 document-engine；page cache/lease 唯一 owner 在 document-paging；IO 编排在 document-io。PDE 仅为逻辑名称，不是 Gradle module。

## 14. main 分支源码进度复核（2026-12-12；历史审计摘录）

> **历史快照说明：** 本节的旧模块名称、旧 SHA、PR/CI run 与模块状态是当时审计记录，可能已经被后续 main 变化取代。当前 11 模块的物理清单、exact HEAD 和 CI 证据仅以 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 及当前 Git Tree 为准。§15 是当前目标架构的权威补充。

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


## 15. 当前 11 模块架构收敛与桌面级 IDEA / Android Studio 对标补充（权威）

### 15.1 对标边界
目标对标 IntelliJ IDEA / Android Studio **公开可见的编辑器能力、编辑行为与工程质量**，不复刻 JetBrains 私有实现，也不要求 Editor Core 承担整个 IDE 平台。Project view、Build/Run/Test、Terminal、Debugger、Profiler、Git、Decompiler、Database、Device/Emulator 由 ZeroStudio 宿主模块负责；Editor Core 提供编辑上下文、导航、命令、问题定位、Diff/Decoration 和工具窗口桥接。
能力状态分层：SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF；状态不可互相推断。

### 15.2 当前模块职责和目标 DAG
| 当前 Gradle module | 唯一职责 |
|---|---|
| editor-api | 稳定平台无关 Document/Session/Command/Input/Layout/Language/LSP/Folding/Decoration contracts |
| document-engine | Piece Tree、Document Owner、Revision、Transaction、Snapshot、Coordinate Bridge；唯一文档真相和 mutation gateway |
| document-paging | Page index/cache/lease/pin/eviction/prefetch、PDE 状态机、request dedup/generation fencing；唯一 page cache/lease owner |
| document-io | streaming load/save、encoding/BOM/EOL、SAF/provider、atomic save、external change、journal/checkpoint/recovery |
| editor-runtime | Session/state、command dispatch、Flow events、IME、keyboard/keymap、pointer、caret/selection、clipboard |
| editor-presentation | Compose-native layout/viewport/renderer、glyph shaping、gutter、folding tree/state/visible-line mapping、decoration、minimap、sticky lines |
| editor-tools | cross-page search/regex/replace preview、diff/three-way merge、mapping、transactional apply |
| editor-language | Grammar、Tree-sitter/ATS-TSH、incremental parsing、syntax captures、syntax-derived symbols/diagnostics/local folding |
| editor-lsp | LSP4J lifecycle/transport/capability/features/document sync/WorkspaceEdit/diagnostics/LSP folding |
| editor-core | runtime composition root、document/session factory、feature/provider coordinator、workspace binding、host bridge、native Compose host |
| sora-editor | 上游隔离和过渡兼容；不得成为最终 Compose 编辑器核心 |

目标依赖方向（每次需对照 Gradle dependencies；无环）：
- editor-api 是基础契约，无 implementation dependencies。
- document-engine → editor-api。
- document-paging → editor-api + document-engine。
- document-io → editor-api + document-engine + document-paging。
- editor-runtime → editor-api + document-engine + document-paging。
- editor-language → editor-api + document-engine + document-paging。
- editor-lsp → editor-api + document-engine + editor-language；反向调用经 API ports/events。
- editor-tools → editor-api + document-engine + document-paging + editor-runtime。
- editor-presentation → editor-api + document-engine + document-paging + editor-runtime + editor-language；LSP output via contracts/snapshots, avoid direct protocol dependency.
- editor-core → active feature modules; no lower module depends on editor-core.
- sora-editor only transitional host; native Compose target removes Sora AndroidView.

### 15.3 编辑器行为对标矩阵
- Caret/navigation: logical/visual line, word/subword, smart Home/End, Page navigation, scope navigation, recent locations.
- Selection: stream/column selection, multi-caret, structural selection, selection history, virtual space, overlapping range canonicalization.
- Editing: line operations, transpose, surround, smart pair, electric characters, auto-indent, comment/uncomment, format-on-type, paste policy, undo grouping.
- Input: IME composition/commit ordering, hardware keyboard/chords/repeat, mouse/trackpad/pen/touch, drag selection, accessibility actions.
- Context: read-only/preview, focus routing, keymap profiles, per-language behavior, split editor/shared document, per-view caret/fold/scroll state.

### 15.4 Renderer/presentation parity

#### 15.4.1 Renderer frame, text, gutter and scheduling foundation
The first production renderer slice is implemented on main:
- `EditorDrawFrame` is a versioned immutable visible-frame boundary with defensive snapshots and bounded visible-line/run/marker/selection payloads, including 64K text runs, 16K gutter markers and a 2 Mi UTF-16 visible-text budget.
- `EditorTextRenderer` delegates glyph layout to Compose `TextMeasurer`; `EditorSurfaceRenderer` composes background, selection, gutter and text layers.
- `EditorGutterRenderer` draws line numbers and breakpoint/execution/diagnostic/warning/bookmark markers.
- `EditorDrawScheduler` coalesces concurrent dirty-region invalidations, bounds queued regions, escalates overflow to full-frame invalidation and supports cancellation/generation fencing.
- Dispatch-failure race hardening: when a frame-request callback fails while a newer invalidation is coalesced, the scheduler retries the newest generation outside its lock. If no newer request exists or retry also fails, it clears only the scheduled flag, propagates the failure and retains dirty state so a later invalidation can request another frame. A deterministic concurrency regression test covers this handoff.
- `editor-presentation` declares Compose UI BOM/UI and JUnit. No new Gradle module was introduced.

#### 15.4.2 Selection, caret and decoration renderers
The next production slice is implemented on main:
- `EditorDrawModel.kt` now carries immutable caret and decoration geometry. Decoration snapshots must match the frame's exact `DocumentVersion`; caret, selection, decoration count and aggregate fragment budgets are validated at frame construction.
- `EditorSelectionRenderer.kt` paints selection backgrounds and BAR/BLOCK/UNDERLINE carets. Caret blink scheduling and visibility policy remain owned by `editor-runtime`; rendering is deterministic and clock-free.
- `EditorDecorationRenderer.kt` paints background, solid underline, bounded wavy underline, bounded dotted underline and outline styles. Layout supplies visual fragments for wrapped ranges; renderer does not translate UTF-8 offsets to pixels.
- `EditorSurfaceRenderer` now composes the order: document background → selection/decor backgrounds → gutter → glyphs → decoration foreground → carets.
- Tests added for defensive overlay snapshots, stale decoration-version rejection, caret viewport bounds and aggregate visible-text budget overflow.
- Status remains SOURCE / TEST SOURCE. BUILD / UNIT_TEST / INSTRUMENTED / DEVICE / PERF require exact-head CI or device evidence and are not inferred from committed test files.

#### 15.4.3 Whitespace, error stripe and inline widget renderers
The third renderer slice is implemented on main:
- `EditorDrawModel.kt` carries bounded whitespace marks, indentation-guide rectangles, pre-aggregated error-stripe markers and version-bound inline-widget geometry. Frame construction rejects out-of-viewport geometry, stale widget versions, and excessive counts/text payload.
- `EditorWhitespaceRenderer.kt` paints space/tab/line-break indicators and indentation guides from layout-resolved geometry. It does not inspect source text or calculate tab stops.
- `EditorErrorStripeRenderer.kt` paints normalized overview markers supplied by the viewport/model layer. It does not scan document contents or derive global positions.
- `EditorInlineWidgetRenderer.kt` paints layout-reserved labels for Inlay Hint, Code Lens, parameter hint and inline-completion widgets. Layout owns space reservation; runtime/host owns activation, hit testing and accessibility semantics.
- `EditorSurfaceRenderer` now orders the layers as selection/decor backgrounds → indent guides → gutter → glyphs → whitespace marks → decoration foreground → inline widgets → carets → error stripe.
- Tests cover defensive geometry snapshots, gutter exclusion, stale inline-widget version rejection and normalized error-stripe marker ordering.
- Status remains SOURCE / TEST SOURCE; exact-head build and unit-test evidence is pending.

#### 15.4.4 Bounded minimap model, viewport mapping and rendering
The fourth renderer slice is implemented on main:
- `EditorMinimapModel.kt` owns only immutable sampled line buckets and horizontal color segments, bound to a `DocumentVersion`; it does not retain source text or enumerate the document. Budgets are 8,192 samples, 32 segments per sample and 32,768 aggregate segments.
- `EditorMinimapViewportMapper.kt` maps logical-line viewport state to the minimap thumb and pointer Y coordinates back to logical lines. It uses Double intermediates to avoid integer overflow/precision loss for multi-million-line files, clamps at document boundaries and enforces a minimum thumb size.
- `EditorMinimapRenderer.kt` draws only the pre-sampled buckets and viewport overlay. Its work is bounded by model budgets; it never performs full-document layout or scanning.
- The minimap is a separate optional Compose surface. It is not forced into the main text compositor, so hosts can control visibility, sizing and placement.
- Tests cover defensive sample snapshots/order, overlapping sample rejection, 20-million-line mapping, pointer clamping and end-of-document thumb sizing.
- Status remains SOURCE / TEST SOURCE; exact-head build, unit-test, instrumented and device evidence is pending.

#### 15.4.5 Bounded visible glyph layout cache

The fifth renderer slice adds bounded reuse of Compose paragraph measurements:
- `EditorTextLayoutCache.kt` caches `TextLayoutResult` by TextMeasurer identity, visible run text, complete `TextStyle` and integer width constraint. This prevents cross-font-resolver, theme/color, font-metric and width reuse.
- The access-ordered LRU is bounded by both 2,048 entries and 512 Ki UTF-16 units. Oversized individual runs are measured but not retained; eviction releases least-recently-used visible-run layouts.
- `EditorTextRenderer` now uses the cache instead of measuring every run on every draw. Hosts can explicitly clear it after renderer/font configuration changes and inspect hit/miss/eviction counters.
- The cache is renderer-local and never owns document snapshots, full-file strings, glyph source buffers or layout indexes. Document/layout invalidation and viewport generation remain upstream responsibilities.
- JVM tests cover capacity validation, bounded defaults and safe clearing. Android instrumentation source now exercises real Compose `TextMeasurer` paragraph creation, exact-key cache reuse, style/width key isolation, entry/text-unit eviction and oversized-run non-retention. The test source is not execution evidence; exact-head Android test execution and a benchmark are still required before claiming runtime cache-hit or frame-time improvements.
- Status: SOURCE / TEST SOURCE / INSTRUMENTATION SOURCE; exact-head build, instrumentation execution, benchmark and device evidence remain pending.

#### 15.4.5.1 Bounded Compose font metrics cache
- `rendering/FontMetricsCache.kt` provides a renderer-local LRU of Compose-measured one-line metrics, bounded to 256 entries by default. Cache identity includes TextMeasurer instance, complete TextStyle, density, font scale and layout direction.
- Metrics expose line-box height, first/last baselines and baseline-relative extents. They are derived from a representative glyph sample through Compose paragraph measurement; they are not raw font-table ascent/descent values or glyph ink bounds.
- Measurement runs outside the cache monitor, then uses a second lookup before insertion to avoid serializing Compose work. Explicit clear and hit/miss/eviction statistics are available.
- JVM tests cover capacity, clear lifecycle and metric geometry validation. Android instrumentation source now measures line-box metrics through the Compose paragraph backend and verifies cache hits, density/layout-direction key isolation and LRU eviction. Execution evidence remains pending.
- Status: SOURCE / TEST SOURCE / INSTRUMENTATION SOURCE; exact-head build and Android instrumentation execution pending.

#### 15.4.6 Bounded document-to-frame assembly and native Compose surfaces

The sixth renderer slice closes the missing bridge between the versioned layout output and the Compose paint surface:

- `rendering/EditorDrawFrameAssembler.kt` accepts one immutable `DocumentSnapshot` and one `EditorLayoutSnapshot`; snapshot/layout/overlay versions must match exactly. The caller retains snapshot ownership and the assembler never closes it.
- The assembler performs at most one `readBounded` call for each visible visual-line range, not one read per style/BiDi run. Each line window is capped at 64 KiB and aggregate frame source reads at 4 MiB. Completely offscreen overscan rows are skipped before reading.
- A compact scalar-boundary index maps canonical UTF-8 byte offsets to UTF-16 substring indices. A run boundary inside a UTF-8 scalar, an unpaired surrogate, mismatched provider range, incomplete read, stale revision or budget overflow fails the frame rather than painting truncated or revision-mixed text. `EditorLayoutSnapshot` now carries its originating `DocumentId`; `TextLayoutEngine` binds both normal and empty snapshots to the source document and fences an engine instance to one document. The assembler rejects layout or overlay data from another document even when the numeric `DocumentVersion` happens to match, and the resulting `EditorDrawFrame` retains the document identity.
- `EditorDrawFrameStyle` owns viewport/gutter/default paint metrics; `EditorTextStyleResolver` maps layout style IDs to immutable syntax/semantic paint styles. `EditorDrawFrameOverlay` defensively snapshots already-resolved geometry and requires the exact layout revision. Byte-to-pixel mapping remains in layout/viewport/decorations, not the renderer.
- `rendering/EditorRenderSurface.kt` exposes a native Compose Canvas surface for the main editor and a separate optional minimap surface. It remembers Compose TextMeasurer and renderer instances, clears bounded renderer caches on disposal, and performs no snapshot reads, parsing, coordinate conversion or state mutation during drawing. Accessibility semantics and hit testing remain host/input responsibilities.
- JVM tests cover one-read-per-line behavior, supplementary Unicode scalar slicing, style resolution, stale snapshot rejection, same-version cross-document layout/overlay rejection, incomplete provider reads, scalar-interior range rejection and per-line read budget. Android instrumentation source captures the real Compose Canvas and verifies document/gutter layer colors.
- Status: SOURCE / TEST SOURCE / INSTRUMENTATION SOURCE. Exact-head build/unit-test, Android instrumentation execution, device frame-time/allocation profiling and 100 MiB scroll/typing measurements remain separate acceptance gates.

#### 15.4.8 Tab stops, soft wrapping and bounded long-line windows

- `layout/TabStopCalculator.kt` resolves the next strictly-forward display-column tab stop from a caller-supplied logical display column, line origin and measured space advance. It intentionally does not infer Unicode grapheme/East Asian/emoji widths; those remain owned by the grapheme and shaping/layout layers. Pixel stop positions are anchored to the line origin rather than accumulated from previous floating-point advances.
- `layout/LineWrapEngine.kt` maps the exact Compose `TextLayoutResult` for one bounded logical-line segment into contiguous visual-line ranges with absolute Long UTF-16 offsets, left/right extents and baseline geometry. Compose remains the authority for actual line breaking and paragraph shaping. Explicit EOL separators are rejected so document traversal retains EOL ownership.
- `layout/LongLineLayoutSegmenter.kt` partitions one already-read source window into contiguous, non-overlapping grapheme-safe core ranges with bounded context overlap. It uses the existing `GraphemeLayoutIndex`, limits each source window to 1 Mi UTF-16 units and each context segment to the `GlyphRunShaper` 16 Ki budget, and does not retain source strings or read the Piece Tree itself. For no-wrap lines containing tabs, `TextLayoutEngine` derives a smaller source segment budget from `GlyphRunShaper.MAX_TEXT_UNITS / tabWidth`, preserving grapheme-safe core/context ownership while ensuring the expanded paragraph stays within the 16 Ki shaping limit.
- `layout/NoWrapFragmentPositioner.kt` joins no-wrap segment geometry using Compose-measured core boundaries rather than adding context-window widths. This keeps all fragments of one logical line on the same visual row, supports signed RTL progression, and normalizes the final horizontal extent. `TextHitTester` searches all fragments sharing that row's vertical interval so pointer hit testing selects the fragment containing the nearest measured caret stop.
- Piece Tree integration rule: use `DocumentSnapshot.readBounded` from the existing immutable Piece Tree snapshot adapter. The reference builder in `docs/Development-Plan/editor/core/piecetable/src/main/java/x/github/module/piecetable/pieceTreeTextBufferBuilder.kt` demonstrates bounded chunk ingestion and carry of trailing CR/high-surrogate units across chunk boundaries. Do not duplicate the Piece Tree, bypass the document snapshot lease, or flatten the document.
- Tests: JVM tests cover tab-stop arithmetic and bounded segment coverage/context/grapheme edges; Compose Android instrumentation source covers real soft-wrap mapping and line-range geometry. Source presence is not execution evidence; exact-head CI remains pending.
- Visual-row indexing: `layout/VisualLineIndex.kt` now builds an immutable, version-bound directory from one `EditorLayoutSnapshot`. It maps visible logical lines to visual-row spans and fragment indices, permits the first visible fragment to begin mid-line, preserves gaps caused by folded lines, and rejects out-of-order rows or broken fragment sequences. It is deliberately a viewport index, not a whole-document line index.
- Tests: `VisualLineIndexTest.kt` covers wrapped rows, partial first fragments, folded-line gaps, empty snapshots, defensive copying, invalid order/fragment sequences and the 8,192-row budget.
- Layout snapshot cache: `layout/LayoutSnapshotCache.kt` stores only immutable, text-free viewport geometry. Its cache identity is document version + exact byte range + complete `EditorLayoutConstraints`; nested row/run lists are defensively copied. LRU retention is bounded by entry count and aggregate visual rows, and callers can invalidate by byte range or retain only one version. Cache statistics are exposed for profiling. Invalidation requests are capped at 4,096 ranges; larger batches clear the bounded cache rather than performing unbounded range comparisons.
- Layout invalidation: `layout/LayoutInvalidationPlanner.kt` consumes post-commit canonical UTF-8 changed ranges. It invalidates from the earliest edit through the viewport end when edits can affect visible geometry, treats an insertion exactly at the viewport end conservatively, and permits reuse only when every edit is strictly after the visible range. Unknown change ranges, constraint changes and inconsistent version/range reports force a full viewport layout. Change batches are capped at 4,096 ranges and oversized batches fall back to full viewport invalidation; version regression is rejected.
- Tests: `LayoutSnapshotCacheTest.kt` and `LayoutInvalidationPlannerTest.kt` cover key isolation, defensive copying, bounded LRU behavior, byte-range invalidation, version retention and conservative edit-boundary handling.
- EXISTING / PARTIAL INTEGRATION: `layout/TextLayoutEngine.kt` now implements `EditorLayoutEngine` over the immutable `DocumentSnapshot` contract. It traverses requested logical lines, reads bounded canonical UTF-8 ranges, converts each line's UTF-16 shaping offsets back through `snapshot.offsetAt`, uses the existing long-line segmenter, Compose glyph shaper, BiDi resolver and soft-wrap mapper, then produces version-bound `EditorLayoutSnapshot` rows and stores them in `LayoutSnapshotCache`. It never constructs a document-wide string or owns/closes the snapshot. Hard limits: 1 MiB per logical-line read, 4 MiB aggregate viewport source, 8,192 visual rows and 65,536 caret stops per viewport.
- INSTRUMENTATION SOURCE: `src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/TextLayoutEngineComposeTest.kt` covers multiple logical lines, UTF-8 byte-range boundaries for ASCII fixtures, real Compose wrapping and long-line segmentation. This is test source only; no test execution is implied.
- EXISTING: `layout/TextHitTester.kt` now consumes immutable caret stops generated from the same Compose `TextLayoutResult` used for glyph shaping. Caret stops are indexed at the existing bounded grapheme boundaries, map through `DocumentSnapshot.offsetAt` to canonical UTF-8 byte offsets, and preserve distinct BEFORE/AFTER visual positions where adjacent BiDi runs resolve to different x coordinates. `TextLayoutEngine.hitTest` and `horizontalPosition` delegate to this component; `LayoutSnapshotCache` defensively copies caret stops.
- TEST SOURCE: `TextHitTesterTest.kt` covers nearest caret selection, affinity, vertical row lookup, out-of-viewport/non-finite coordinates and dual BiDi positions. Compose instrumentation adds an engine-level assertion against measured caret geometry; source presence is not execution evidence.
- No-wrap long-line fragments now share one vertical visual-row box. `NoWrapFragmentPositioner` aligns adjacent cores using measured Compose boundary positions rather than accumulated context widths; `TextHitTester` searches all fragments in that shared row. Compose instrumentation verifies seam continuity and fragment-aware hit testing. Wrapped long-line segment seams remain unverified.
- Tab expansion foundation: The resolver is production source with Compose instrumentation source. `TextLayoutEngine` wires the resolver and `TabExpansionMap` into both no-wrap and soft-wrapped segment shaping. Tab stops use `EditorLayoutConstraints.tabWidth`; ordinary grapheme display columns come from measured Compose caret advances relative to the measured space glyph. Wrapped layout carries display columns across emitted visual-row seams, maps expanded visual-row/caret/BiDi ranges back to original UTF-16 source offsets, and only then converts through `DocumentSnapshot` to canonical UTF-8 byte offsets. A tab expansion is atomic across visual rows: a boundary inside synthetic spaces is rejected rather than emitting split/overlapping source ranges. A viewport beginning mid-line reconstructs display-column carry from a prefix bounded to MAX_LINE_READ_BYTES (1 MiB); larger prefixes still require a persistent sparse display-column index and currently fail explicitly. New Compose instrumentation source covers wrapped tabs and contiguous source ranges; execution evidence remains pending.
- Remaining integration and correctness work: stress-test soft-wrapped tab expansion across narrow widths, segment seams, BiDi, mid-line viewport starts and tab-heavy long lines; validate explicit non-splitting tab semantics and source-range ownership without guessing Unicode display widths; route committed change sets through `LayoutInvalidationPlanner` at the viewport/session coordinator; add Unicode/CRLF, partial-line viewport context, trailing-empty-line, wrapped long-line seam, cancellation and 100 MiB viewport stress tests. No-wrap long-line fragment placement now uses measured core-boundary seams; wrapped long-line seams remain an explicit unverified gap. The current public `EditorLayoutEngine.layout` contract has no change-set parameter, so invalidation remains at the viewport/session coordinator rather than being fabricated inside the engine.
- Status: SOURCE / INSTRUMENTATION SOURCE; WIRED end-to-end, BUILD, UNIT_TEST, INSTRUMENTED, DEVICE and PERF remain separately gated.
- Status: SOURCE / TEST SOURCE / INSTRUMENTATION SOURCE; WIRED / BUILD / UNIT_TEST / INSTRUMENTED / DEVICE / PERF remain separately gated.

#### 15.4.8 Grapheme-aware caret geometry and hit testing

- `editor-api/layout/EditorLayoutContracts.kt` exposes `TextCaretStopLayout` and per-row `caretStops`; each stop carries a canonical UTF-8 `TextOffset`, Compose-measured x coordinate and BEFORE/AFTER affinity.
- `layout/TextLayoutEngine.kt` derives caret positions from the same `TextLayoutResult` that performed shaping/wrapping. It enumerates the bounded `GraphemeLayoutIndex` boundaries, maps each through the snapshot coordinate bridge, and keeps both adjacent-run positions at BiDi boundaries when their x coordinates differ.
- `layout/TextHitTester.kt` resolves the visual row by y and selects the nearest measured caret stop by x. It has no document/text dependency and performs no glyph-width estimation. The text-free layout cache defensively copies caret stops and bounds aggregate retention to 262,144 caret stops across its entries.
- JVM tests cover nearest-stop selection, affinity, vertical row resolution, invalid coordinates and dual BiDi positions; Compose instrumentation checks engine-produced caret geometry. Build/test/device execution evidence remains separate.
- Remaining renderer gaps: actual tab expansion, stable shaping/wrap context for viewport windows starting mid-line, long-line wrapped segment seam stress coverage, and viewport-coordinator integration of edit invalidation.

#### 15.4.7 Bounded Compose paragraph shaping and BiDi geometry

- `layout/GlyphRunShaper.kt` measures one already-bounded visible line segment through a single Compose `TextMeasurer` paragraph call. It enforces a 16 Ki UTF-16-unit segment limit, rejects paragraph separators, and returns the shaped `TextLayoutResult` plus version-independent window geometry.
- `layout/BidiResolver.kt` reads Compose's resolved paragraph/run directions and horizontal caret positions from that exact result. It returns immutable logical-order and visual-order runs with absolute Long UTF-16 window offsets.
- Compose remains authoritative for the Unicode Bidirectional Algorithm, glyph shaping, contextual Arabic shaping, font fallback and ligatures. The implementation deliberately does not measure each directional run separately.
- Android instrumentation source covers mixed LTR/RTL text, absolute offsets, full-paragraph cache reuse, and rejection of oversized, multi-paragraph or surrogate-splitting windows. The editor-core validation workflow now compiles `:editor-core:editor-presentation:compileDebugAndroidTestKotlin`; actual instrumentation execution, supported-device Unicode conformance and viewport/layout integration remain pending.
- Status: SOURCE / INSTRUMENTATION SOURCE; WIRED, BUILD, UNIT_TEST, INSTRUMENTED, DEVICE and PERF are not inferred from source presence.

#### 15.4.6 Bounded grapheme boundary index

- `layout/GraphemeLayoutIndex.kt` builds a character-boundary index for one already-sliced UTF-16 window, with a 1 Mi UTF-16-unit maximum. It exposes absolute Long UTF-16 boundary offsets, floor/ceil snapping and previous/next navigation.
- The index does not read the document or create a full-file string. Its boundary rules are supplied by the platform `BreakIterator` and therefore follow the runtime's Unicode data version; callers must not assume identical results across Android/JDK Unicode versions.
- Tests cover combining sequences, surrogate pairs, large absolute offsets, empty windows and oversized-window rejection. Complex emoji ZWJ conformance across supported Android versions still requires device/instrumented verification.
- Status: SOURCE / TEST SOURCE; build, Unicode conformance matrix and device evidence remain pending.

GlyphRunShaper/BidiResolver now have production SOURCE and Android instrumentation SOURCE: each bounded line segment is measured as one Compose paragraph, and directional runs are metadata extracted from that same result. This preserves Compose's contextual shaping, font fallback, ligatures and BiDi resolution; directional fragments are never measured independently. The next renderer work is end-to-end viewport/layout wiring, including tab stops, wrapping, long-line segmentation, visual-line indexing and hit testing, followed by incremental minimap sample production. Compose-backed cache and shaping instrumentation execution remains pending. The minimap sample producer must be fed by document/layout indexes and must never scan or materialize the whole document.
- Glyph shaping/font fallback/ligatures/BiDi/grapheme/emoji ZWJ/combining/East Asian width/tab stops.
- Logical line ↔ visual row mapping, soft wrap, long-line segmentation, stable scroll anchors.
- Gutter line numbers/relative numbers/markers/breakpoints/fold controls; error stripe; sticky enclosing declaration lines; breadcrumb/structure path.
- Layered syntax/semantic/diagnostic/search/diff/execution/bookmark decorations with deterministic priority and revision invalidation.
- Inline completion, inlay hints, Code Lens/Code Vision, parameter hints, fold placeholder/collapsed text.
- Minimap bounded by sampled summary/viewport; never whole-file layout.
- Native Compose draw/input is final target; Sora AndroidView is transitional.

#### 15.4.9 Frame publication ordering gate (PR #633; pending merge)

- `rendering/EditorDrawFrameGenerationGate.kt` adds a production presentation-boundary guard for duplicate or out-of-order draw frame publication. It accepts the first generation, then only strictly increasing `EditorDrawFrame.generation` values; reset is explicit when an editor session is detached or replaced.
- The gate is synchronized and retains only one nullable Long. It does not retain frames, snapshots, text payloads or Compose state, and it does not compare `DocumentVersion` values. Document revision ordering remains the document model's responsibility; frame generation also covers layout/configuration-only updates.
- The host frame producer must assign monotonically increasing generations within an attached session. Existing frame generation defaults remain source-compatible; callers that leave the default unchanged will naturally be rejected after the first publication, so production host wiring must assign generations.
- JVM test source: `rendering/EditorDrawFrameGenerationGateTest.kt` covers first/increasing generations, duplicate/stale rejection, reset and concurrent duplicate publication. The test is committed; exact-head test execution remains pending and is not inferred from source presence.

#### 15.4.10 Version-pinned layout-to-draw-frame assembly (PR #633; pending merge)

- `rendering/EditorDrawFrameAssembler.kt` adds the production bridge from `EditorLayoutSnapshot` to the immutable `EditorDrawFrame` consumed by `EditorSurfaceRenderer`. It requires an exact document identity and document-version match (the public layout contract now carries an optional document identity for compatibility; `TextLayoutEngine` always populates it, while the assembler rejects unbound/foreign layouts) and validates the layout's canonical UTF-8 byte range against the supplied immutable `DocumentSnapshot` before reading any paint text.
- Glyph payload is fetched one measured `TextRunLayout.range` at a time through `DocumentSnapshot.readBounded`; the returned range must be complete/exact and decoded UTF-16 length must match the snapshot coordinate bridge. Scalar-safe UTF-16 endpoints must belong to the row's logical line, and each glyph byte range must also be contained in that exact visual row's document range. Per-run 16 Ki UTF-16 and aggregate 2 Mi UTF-16 / 64 Ki run-count budgets are enforced before publication; no document-wide String, second buffer, Piece Tree access or snapshot ownership is introduced.
- The assembler translates text-run x coordinates from the text viewport into surface coordinates by adding the gutter width, assigns 1-based logical line labels and caller-supplied gutter markers only to the first visible fragment of each logical line, and carries already-resolved selection/caret/decoration/whitespace/widget/error-stripe geometry without reinterpreting it.
- `EditorDrawTextRun` carries LTR/RTL direction inferred from the measured logical start/end x positions. `EditorTextRenderer` applies Compose `TextDirection` while measuring each isolated run; the full `TextStyle` (including direction) remains part of the layout-cache key.
- JVM test source covers bounded exact reads, multi-line gutter mapping, generation propagation, RTL edge normalization, first-fragment-only gutter ownership across soft-wrap rows, per-row glyph-range ownership, cross-document and stale-version layout rejection before text access, oversized run rejection and incomplete read rejection. Exact-head Gradle execution and Compose/device rendering verification remain pending.
- Boundary: frame generation is supplied by the host/scheduler and later checked by `EditorDrawFrameGenerationGate`; this assembler does not allocate generations, publish Compose state, close snapshots, infer decorations, or own the document/session lifecycle.


#### 15.4.11 Production source inventory and remaining implementation ledger (2026-12-13)

- Main baseline is audited from recursive Git Tree `2e862a70d85742c2a35b1fba9ff7daac42d0b08e`: 28 production Kotlin files, 13 JVM test files and 6 Android instrumentation files under `:editor-core:editor-presentation`.
- PR #633 currently adds six production files and six JVM test files beyond the main baseline: frame assembler/generation gate/minimap sampler/viewport coordinator/frame budget/row cache. It also modifies the scheduler and existing presentation contracts/renderers. These remain pending merge; they are not counted as main production files.
- The complete path-by-path main inventory and explicit NEW source targets are recorded in `EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md`, section A6.1–A6.4. That section is the current file-existence ledger; do not duplicate it here.
- Remaining production source: viewport/session host coordinator; viewport state/visible-range/scroll-anchor/scroll-controller/prefetch/sticky-scroll/restoration components; folding registry/tree/normalization/merge/rebase/visibility/command/persistence; decoration store/range-transform/merge/visible-query/invalidation; sticky-lines/breadcrumb/error-stripe model/accessibility semantics/parameter hints/inline completion/Code Vision; bounded minimap sample producer (implemented on PR #633; pending merge).
- Existing `EditorDecorationRenderer`, `EditorMinimapModel`, `EditorMinimapRenderer` and `EditorMinimapViewportMapper` are paint/model consumers, not substitutes for the missing decoration data pipeline, minimap sampler or viewport owner.
- Integration still required: route post-commit document changes through `LayoutInvalidationPlanner`; connect viewport request/cancellation and `TextLayoutEngine`; assign monotonically increasing frame generations; assemble `EditorDrawFrame`; publish only through `EditorDrawFrameGenerationGate`; source overlays from authoritative selection/decoration/widget state.
- Layout corrections: `TabExpansionMap` is already wired into both no-wrap and soft-wrapped segment shaping. The remaining tab issue is large mid-line prefix reconstruction (currently bounded at 1 MiB), not an entirely missing wrapped-tab path. `EditorViewportState` already exists as an API model in `EditorTypes.kt`; presentation must reuse it rather than add a duplicate `EditorViewportState.kt`. Wrapped long-line seam stress, Unicode/CRLF/BiDi/tab combinations, cancellation, 100 MiB and multi-million-line viewport tests remain incomplete.
- Acceptance gates remain separate: source exists, compile succeeds, JVM tests pass, Android instrumentation executes, device matrix passes, and measured performance budgets are published. Never infer a later gate from an earlier one.

### 15.5 Language intelligence/workspace features
- Completion (basic/smart/statement where provider supports), filtering/sorting/resolve/insert-replace ranges/commit characters/cancellation.
- Definition/declaration/implementation/type definition/references, document/workspace symbols, type/call hierarchy, recent locations.
- Diagnostics, quick fixes/intentions, code actions, rename, formatting, organize imports, safe delete/extract/move only with semantic proof; preview + expected-version transaction mandatory.
- File/fuzzy symbol/text/regex/structural search, bounded result store, replace preview and workspace transaction.
- Declaration/reference/import/dependency/call/type hierarchy indexes; persistent schema/generation/fingerprint, incremental updates/rebuild/incomplete status.
- LSP capability gating/dynamic registration, document/workspace lifecycle, versioned diagnostics, partial results, cancellation/timeouts, restart, WorkspaceEdit and provider health.

### 15.6 Reliability/accessibility/configuration
- Async results carry documentId/documentVersion plus applicable workspace/provider/session generation; stale results rejected or explicitly rebased.
- Provider lifecycle includes close/cancel, bounded work/result budget, status and provenance.
- Read-only, concurrent edit, split panes/shared doc, close/reopen, server restart, provider failure and external change are first-class tests.
- Accessibility semantics for caret/selection/line/gutter/diagnostics, screen-reader announcements, navigation actions and non-color-only cues.
- Editor profiles/per-language overrides for theme/font/spacing/keymap/soft-wrap/folding; deterministic precedence and persistence migration.

### 15.7 Performance gates
Create/maintain `EDITOR_PERFORMANCE_BUDGET.md`: measure P50/P95/P99 for cold open/first visible frame, typing-to-frame, caret navigation, scroll, incremental layout/parse, search/save/LSP. Track Java heap, native heap, PSS/RSS and cache categories independently. Fixtures: 1/10/100 MiB, multi-million lines, no-newline, very long line, CRLF-heavy, Unicode/ZWJ/BiDi. Thresholds must be measured on defined device classes (not guessed); publish regression tolerance, SHA/device/OS/run id.

Add/maintain `EDITOR_SUBSYSTEM_CONSISTENCY_PROTOCOL.md` (version/coordinate/edit delta/invalidation/lease/provider lifecycle) and `EDITOR_INTEGRATION_TEST_MATRIX.md` (unit/property/fuzz/instrumented/device/fault injection/evidence), plus six logical capability plans (renderer/interaction/IME/document/decoration/folding). These files are planning artifacts until confirmed in Git Tree.


## 18. 2026-12-13 execution increment — editor events and renderer

### 18.1 Delivered source

The current implementation remains inside the consolidated projects:
- Editor event payloads and Android lifecycle adapters belong to `:editor-core:editor-runtime`; do not create a duplicate editor-event Gradle project or a second SharedFlow bus.
- Renderer sample retention belongs to `:editor-core:editor-presentation`; do not create a duplicate editor-renderer Gradle project.

Implemented contracts:
1. Text transaction events are metadata-only, document-versioned and range-bounded. They describe committed changes; they do not carry inserted/deleted strings.
2. File events cover resource change facts and operation terminal outcomes using absolute opaque URIs. They avoid Android object references and cap collection payloads.
3. Android lifecycle observation maps host transitions to the shared editor topic using non-blocking `tryPublish`; admission is surfaced to the caller. Lifecycle-bound subscriptions are active only while STARTED and join managed handles during teardown.
4. Workspace, opaque file and Android host scope helpers isolate event partitions. The editor domain topic schema version is now 2.
5. Minimap samples have a bounded, synchronized, version-fenced cache. Stale producers are rejected; overlapping sample replacements and changed-line invalidation cannot leave contradictory ranges.

### 18.2 Required follow-through — not yet implemented

- Wire the authoritative document transaction owner to publish `EditorTextEvent.TransactionCommitted` after commit and after releasing transaction locks. Failed, rejected or rolled-back transactions must publish nothing.
- Keep `EditorDomainEvent.DocumentChanged` as the coarse invalidation fact only where consumers need it; avoid double-applying one transaction through both event variants. Define the canonical publication policy before wiring producers.
- Add file event producers at DocumentStorageProvider / SAF / filesystem watcher / workspace operation boundaries. Preserve provider revision and stable operation IDs; do not infer success from request submission.
- Add a dedicated `flow-event-android` module only when Android lifecycle, Compose and platform callback adapters are sufficiently broad to justify the module boundary. The current lifecycle adapter is intentionally housed in editor-runtime because it is editor-host-specific.
- Add contract tests for lifecycle STARTED/STOPPED teardown against LifecycleRegistry and verify observer removal by the real host owner.
- Build a minimap sample producer from existing sparse document/layout indexes. It must be incremental, version-fenced and bounded; it must not enumerate all logical lines or materialize document text.
- Wire minimap cache invalidation to canonical post-commit changed ranges and layout invalidation generation.
- Continue renderer implementation against existing Compose TextMeasurer, DrawFrame and layout contracts. Do not add pixel-to-document offset calculations to paint renderers; those belong to layout/hit-testing.
- Add Android instrumentation and performance measurements for real paragraph drawing, clipping, decorations, minimap sampling and frame invalidation.

### 18.3 Validation status

The new production and test source files are present on the development branch. No Gradle build, unit test, Android instrumentation, device test or benchmark result is claimed here. In particular, the independently documented Flow Event Core compilation blocker must be resolved before editor-event end-to-end validation can pass.


### 18.4 Post-commit producer wiring increment

`EditorDocumentEventBinding` now bridges the existing `EditorDocument.addChangeListener` contract to `EditorEventHub`. The authoritative document owner notifies listeners only after a committed transition and outside the mutation lock; the binding publishes the committed document ID, version and changed ranges. It exposes the Flow Event `DeliveryResult` and callback failures rather than treating `tryPublish` admission as consumer acknowledgement. Its subscription teardown is idempotent.

The richer `EditorTextEvent.TransactionCommitted` remains a contract only. Current `EditResult` does not carry a stable transaction ID, inserted/deleted byte counts or original edit origin, so the adapter intentionally does not invent those values. Extend the authoritative transaction receipt first, then publish the richer event from the post-commit boundary.


### 18.5 Invariant hardening

The coarse `DocumentChanged` payload now owns an immutable sorted range snapshot and rejects overlapping ranges. The minimap cache now enforces monotonic document versions and a single logical-line extent per version; regression and same-version extent mismatch have explicit test cases.


### 18.6 Renderer frame execution and publication increment

The renderer now has two additional production primitives inside `:editor-core:editor-presentation`:

- `EditorFrameWorkBudget` applies a measured monotonic-nanosecond budget to work that can safely continue on a later frame. Mandatory work is never skipped; the first deferrable operation is admitted to guarantee progress; later work is deferred once the frame budget is consumed. It reports whether the host must request another frame and does not own a scheduler or run background work.
- `EditorRenderFrameStore` retains at most one immutable visible frame for one attached editor session. The session token binds a DocumentId and monotonically increasing attachment generation. It rejects stale-session publications, document-version regressions and duplicate/regressing frame generations, and releases the retained frame on replacement/detach.

These primitives adapt the legacy editor-core FrameBudget progress guarantee while keeping the new implementation Compose-native and independent of Android Canvas/RenderNode. They do not replace `EditorDrawScheduler`: the scheduler coalesces invalidation requests; the budget bounds deferrable frame work; the frame store fences the final immutable frame hand-off.

JVM test source covers fake-clock budget behavior, mandatory/deferred work, frame reset, exception accounting, session replacement, stale detach, version ordering and generation ordering. Tests have not been executed in this increment. Renderer integration must next connect the host's frame callback to the budget and store, and use the existing `EditorDrawScheduler` generation as the frame generation. Do not mark the frame pipeline WIRED until that host path is implemented and verified.


### 18.7 Renderer frame pipeline coordination

`EditorRenderFramePipeline` now connects the three production primitives:

`EditorDrawScheduler → EditorFrameWorkBudget → EditorRenderFrameStore`

- Attaching a document creates a new opaque render-session token, drops pending work from the prior attachment and requests the first full frame.
- Invalidations are accepted only for the current session and retain the scheduler's bounded dirty-region/full-frame semantics.
- A frame callback consumes one invalidation and receives the frame budget. The layout/frame builder remains responsible for bounded snapshot reads and can distinguish mandatory work from deferrable styling/sampling.
- A published frame must carry the exact generation of the consumed invalidation. The frame store then applies session identity and document-version fencing.
- If the builder defers optional work, the pipeline requests another frame after publishing the current complete frame. A stale session cannot publish or detach a newer session. Session attach/invalidate/detach operations are serialized; a document switch racing a frame build preserves the new session's pending invalidation and rejects the old frame at publication.
- The pipeline does not perform layout, read document text, dispatch background work or draw pixels. The Compose host still must call `renderNextFrame` from its actual frame callback; source presence alone does not mark the host path WIRED.

JVM test source covers initial frame request, publication generation matching, deferred-work rescheduling, document switch, stale session and detach. BUILD / UNIT_TEST remain pending exact-head CI.


### 18.8 Render-frame document identity fencing

The visible-frame model now carries both `DocumentId` and `DocumentVersion`. The frame store rejects a candidate whose document identity differs from the active render-session token, before applying monotonic version and frame-generation checks. This closes the cross-document collision case where two independent documents happen to expose the same numeric revision. Store and pipeline test fixtures now bind frames to their owning session, and a regression test proves a mismatched document frame is rejected without replacing the current frame. This is a correctness guard only; it does not change Piece Tree ownership, layout coordinate semantics, scheduling, or the Compose paint path. BUILD / UNIT_TEST remain pending exact-head CI.


### 18.9 Authoritative document commit invalidation

`EditorDocumentRenderBinding` connects the production `EditorDocument.addChangeListener` contract to one attached `EditorRenderSession`. It requests renderer invalidation only from post-commit `EditResult` notifications, after the document owner has published the committed version outside its mutation lock. The binding does not publish edit requests, duplicate Flow Event transport, retain document text, or own the document/session lifecycle.

Registration precedes the baseline version read. Notifications arriving during that interval are coalesced to the greatest observed version and compared with the captured baseline, so commits cannot disappear in the registration race and commits already represented by the baseline do not cause redundant invalidations. Foreign DocumentIds are reported; duplicate or regressing versions are ignored. The binding owns only its listener subscription and should be closed before detaching the render session.

Changed UTF-8 ranges are intentionally escalated to full-frame invalidation here. Mapping them to dirty pixel rectangles requires the current version-matched layout/viewport snapshot and remains the viewport coordinator's responsibility. JVM test source covers commit publication, duplicate/regressing versions, registration/baseline race, foreign document identity and mismatched initial attachment. Exact-head BUILD / UNIT_TEST evidence is still required.


### 18.10 Layout-to-draw-frame assembly

`EditorDrawFrameAssembler` is the production adapter between the existing Compose `TextLayoutEngine` output and the immutable renderer frame model. It accepts the exact leased `DocumentSnapshot` used for layout, its `EditorLayoutSnapshot`, resolved physical-pixel viewport configuration and the consumed scheduler generation.

The assembler rejects a document/layout version mismatch before reading any text. For each visible `TextRunLayout`, it calls `DocumentSnapshot.readBounded` with that run's canonical UTF-8 byte range, verifies exact range completion, and copies only the visible glyph payload into the bounded `EditorDrawFrame`. Per-run UTF-8 source reads are capped at four bytes per allowed UTF-16 unit; aggregate source reads are capped at four bytes per frame UTF-16 budget. Run count and decoded UTF-16 units are independently checked. No full-document string, Piece Tree reference or mutable layout object is retained.

Style identifiers are resolved through an injected renderer style resolver; line-number labels and gutter markers are supplied through bounded visible-line callbacks. Fragmented long logical lines emit their gutter label only on fragment zero to avoid repeated line numbers. The returned frame carries the snapshot DocumentId/DocumentVersion and caller-supplied invalidation generation, allowing the existing `EditorRenderFramePipeline` and `EditorRenderFrameStore` to enforce session/version/generation fencing.

Failure is atomic: stale versions, invalid geometry ranges, oversized source windows and incomplete reads abort frame assembly rather than publishing a frame with silently missing glyphs. The snapshot lease remains caller-owned and must stay open until assembly returns. JVM tests cover visible-range reads, style/gutter resolution, version mismatch, incomplete reads and the actual per-run source-byte limit. Exact-head CI must establish BUILD / UNIT_TEST status.


### 18.11 Measured selection and caret geometry

`EditorLayoutGeometryMapper` converts selection ranges and caret requests into renderer geometry using only the exact `TextCaretStopLayout` entries emitted by Compose paragraph shaping. It never estimates glyph widths, reads document text or queries Piece Tree internals. Selection and caret requests carry a DocumentVersion and are rejected unless it exactly matches the layout snapshot. Exact byte-offset matches are required; offsets inside grapheme clusters are not rounded to arbitrary pixels. BiDi boundary affinity is honored so one logical byte offset can resolve to its distinct leading/trailing visual positions.

Wrapped selections are intersected with each visible visual row and produce clipped per-row rectangles. Carets resolve against the requested affinity and are clipped to the visible text viewport. Selection count, rectangle count and caret count are bounded by the existing draw-frame model. `EditorDrawFrameAssembler` now accepts immutable selection/caret requests and includes the resolved geometry in the final version-bound frame.

JVM tests cover multi-row wrapped selections, gutter clipping, BiDi affinity, caret geometry and unavailable grapheme-interior endpoints. Exact-head BUILD / UNIT_TEST remains unverified.



### 18.12 File-event publication and renderer failure recovery

The editor runtime now exposes `EditorFileEventPublisher`, a scoped publication gateway for authoritative file-provider facts. It supports workspace and opaque file scopes, with both suspending publication (honouring the configured Flow Event backpressure policy) and non-blocking `tryPublish`. Both return the original `DeliveryResult`; accepted admission is not subscriber acknowledgement. The gateway deliberately does not watch storage, infer resource changes from UI intent, or retain file bytes/Android objects. Provider, watcher and operation owners must publish only after their actual outcome is known.

The renderer frame pipeline now restores pending invalidation when frame construction throws after consuming the prior request. It retries only while the exact render session remains current, propagates the original frame failure, and attaches any retry-dispatch failure as suppressed. A detached/replaced session is not re-armed. A null frame without deferred work is not automatically retried, preventing an unbounded frame loop when the producer has no publishable snapshot. JVM regression source covers retry generation and subsequent successful publication. Exact-head BUILD / UNIT_TEST remains unverified.


### 18.13 Suspendable frame preparation and snapshot lease ownership

The synchronous `EditorRenderFramePipeline.renderNextFrame` remains the frame-thread path for bounded work that does not suspend. A separate `prepareNextFrame` path now supports asynchronous snapshot reads and layout preparation outside the Compose draw callback. It consumes one invalidation generation, awaits a complete frame candidate, validates the generation and publishes through the same `EditorRenderFrameStore`. Preparation failure restores the dirty request only while the exact session remains attached.

`EditorRenderFramePreparer` provides the production integration: acquire one `EditorDocument.snapshot()`, run `EditorLayoutEngine.layout` on that exact snapshot, assemble bounded visible text and geometry, compare the live document version with the snapshot version, then close the snapshot lease in `finally`. A commit racing the assembly discards the stale candidate and queues a fresh invalidation. The class owns no coroutine scope or Android lifecycle; the host supplies cancellation and session lifetime.

The Compose draw callback is consequently a pure paint consumer: read the latest immutable frame and call `EditorSurfaceRenderer`. It must not suspend, acquire a document snapshot, perform layout or materialize whole-document text. JVM regression tests cover suspended preparation and failure recovery. Exact-head BUILD / UNIT_TEST remains pending; Android device frame pacing, cancellation under rapid document switches and performance budgets remain unverified.


### 18.14 Compose immutable-frame paint boundary

`EditorRenderSurface` is the terminal Compose painting component for the renderer pipeline. It accepts the newest immutable `EditorDrawFrame` supplied by the host, retains a surface-scoped `EditorSurfaceRenderer` and Compose `TextMeasurer`, and invokes the existing deterministic layer compositor from `Modifier.drawBehind`. It does not acquire document snapshots, run layout, read Piece Tree data, collect Flow events, launch coroutines or schedule another frame. The host remains responsible for observing frame publication, render-session lifecycle, input/scroll/IME and accessibility semantics.

This preserves the required thread boundary: `EditorRenderFramePreparer` builds bounded frames asynchronously; `EditorRenderFrameStore` fences and retains the newest frame; Compose recomposition supplies that immutable value to `EditorRenderSurface`; the surface only paints. A null frame paints nothing, so document detach/switch cannot leave a previously supplied frame visible after the host clears its state.

Android Compose instrumentation source verifies initial background painting, frame replacement on recomposition and null-frame clearing. The next host integration is push-based and lifecycle-bound:

- `EditorRenderFrameStore.observe(session, observer)` registers the observer and captures its initial revisioned snapshot under the same lock. This prevents the subscribe/read race that could otherwise lose the first frame.
- Store attach, publish and detach produce revisioned state notifications after releasing the store lock. Observer callbacks are serialized per subscription and stale revisions are discarded. Intermediate states may be coalesced under contention; this is a latest-frame state contract, not durable event replay.
- `EditorRenderFramePipeline` exposes the observation and state-snapshot boundary without making Compose depend on the store implementation.
- `rememberEditorRenderFrameState` uses Compose `State` plus `DisposableEffect`; session replacement or composition disposal closes the old observation. It does not retain Activity/Fragment/View/Context, create another CoroutineScope, poll, schedule frames or perform layout.
- The host passes `state.value.frame` to `EditorRenderSurface`. A stale/detached session is represented explicitly by `isCurrentSession=false` and `frame=null`; the paint surface remains a terminal immutable-frame consumer.

Observer callbacks execute on the thread that mutates the store and must remain short. The Compose bridge only updates Compose state; all snapshot acquisition, layout and bounded frame assembly remain in the host's preparation path. JVM tests cover observer registration, revision ordering, replacement, detach and close. Android instrumentation source covers the complete publication-to-paint path and detach clearing. Exact-head BUILD / UNIT_TEST / ANDROID_INSTRUMENTED remains pending until CI executes successfully.


### 18.15 Version-aware viewport layout invalidation and geometry reuse

The existing `LayoutInvalidationPlanner` is now connected to committed document changes through `EditorViewportLayoutCoordinator` and the optional viewport-coordinator integration on `EditorDocumentRenderBinding`.

The coordinator retains one immutable visible `EditorLayoutSnapshot` with a document-version fence. On each accepted post-commit `EditResult`, it verifies the version chain before passing changed byte ranges to the planner:

- A contiguous change strictly after the half-open visible range leaves visible geometry unchanged. The coordinator creates a version-rebound immutable layout snapshot for the new document version; the host may pass this exact snapshot to `EditorRenderFramePreparer`.
- A change before, inside, or exactly at the visible-range end invalidates retained layout and requires fresh measurement.
- A missed/out-of-order version link is treated as unknown changed ranges and forces a full visible-layout rebuild. The coordinator never guesses missing edit ranges.
- A viewport-constraint change (size, density, font metrics, wrapping or equivalent layout input) discards geometry even when the document version is unchanged.
- An older asynchronous layout result cannot overwrite a newer installed layout.

`EditorRenderFramePreparer` accepts an optional reusable layout only when its document version and visible range exactly match the acquired immutable document snapshot and requested range. It still assembles glyph text from the current snapshot, closes the snapshot lease in `finally`, and publishes through the existing session/generation fence. This optimization reuses geometry only; it does not reuse stale text payloads or materialize whole-document content.

The document binding preserves a complete highest-version change receipt if a commit races listener registration and the baseline version read. The coordinator detects any skipped version link and falls back to full layout invalidation. Its decision callback executes on the document listener thread and must remain short; scheduling, cancellation and actual layout remain host responsibilities.

JVM tests cover safe post-viewport reuse, visible edits, version gaps, duplicate/regressing receipts, constraint changes, stale layout rejection, binding integration and preparer reuse. Exact-head CI, Android instrumentation, device behavior and performance acceptance remain pending until independently verified.


### 18.16 Compose render-session lifetime owner

Added production `EditorRenderSessionEffect` in `:editor-core:editor-presentation`. The composable attaches a render session when its `(pipeline, documentId)` effect keys become active, then detaches that exact opaque session token on disposal or key replacement. It publishes the session/null lifecycle through a caller callback kept current with `rememberUpdatedState`; the callback is required to stay lightweight.

The effect is deliberately not a frame scheduler or preparation owner. Compose host composition now has a lifecycle binding primitive, while frame observation remains with `rememberEditorRenderFrameState`, snapshot/layout preparation remains with the caller-owned coroutine and `EditorRenderFramePreparer`, and painting remains with `EditorRenderSurface`. This separation avoids coupling attachment cleanup to drawing or implicitly creating a coroutine scope. Source-map entry added at §20.12. Validation is pending exact-head CI; no BUILD / UNIT_TEST / INSTRUMENTED / DEVICE claim is made.


### 18.17 Compose frame-clock dispatch bridge
Implemented production `EditorComposeFrameRequestQueue` and `EditorComposeFrameClockEffect` in `:editor-core:editor-presentation`. The bridge connects the pipeline's generation callback to the Compose frame clock without an Android View/Choreographer dependency. Requests are thread-safe and conflated; dispatch is at `withFrameNanos`, queue capacity is bounded to one, consumer close is handled without leaking a closed-channel exception, and callback exceptions are reported while the consumer remains usable. Coroutine cancellation is preserved. The callback is not a suspendable preparation location: snapshot/layout work must be handed to the host's preparation coroutine, while frame-thread confined rendering stays bounded.

Added Compose instrumentation source covering frame-clock dispatch, latest-generation conflation, queue closure and callback-failure recovery. Source presence is not test execution evidence; exact-head CI and device execution remain pending. The source-map entry is §20.13.


### 18.18 Production decoration data pipeline — 2026-12-13

Implemented the five planned decoration pipeline owners in `:editor-core:editor-presentation`:

- `DecorationStore` keeps immutable provider snapshots per source, rejects stale document versions and non-increasing source generations, applies complete full-document publications atomically, and replaces only the requested range for complete range-scoped publications. Incomplete range results are ignored so a provider refresh cannot blank previously rendered diagnostics/search results. Source count and aggregate decoration count are bounded.
- `DecorationRangeTransformer` accepts an explicit, contiguous old/new edit-range mapping in canonical UTF-8 byte coordinates. It shifts annotations after edits, invalidates annotations whose text was touched, and defines insertion affinity: insertions at a decoration start move it after inserted bytes; insertions at its end do not expand it. It deliberately does not derive edit deltas from `EditResult.changedRanges`, which contains post-commit ranges only.
- `DecorationMerger` provides deterministic start/priority/end/kind/source/id ordering and coalesces overlapping or adjacent invalidation ranges. Provider-local IDs remain namespaced by source.
- `VisibleDecorationQuery` selects only decorations intersecting the requested half-open visible byte range and enforces a result limit. Each immutable store snapshot builds one start-sorted entry array and a prefix-maximum-end index; viewport queries binary-search the first possible interval and the end bound instead of sorting/scanning every stored decoration on each frame. It does not perform pixel mapping or read document text.
- `DecorationInvalidationCoordinator` advances the store through one contiguous committed edit batch, retains and rebases unaffected decorations, drops touched decorations, and returns post-commit dirty ranges plus the provider sources that must refresh.

JVM test source: `DecorationPipelineTest` covers partial source replacement, provider isolation, stale document/source generations, incomplete-result retention, Long byte-range transformation, insertion boundary affinity, touched-range invalidation, visible half-open queries, result budgets, range coalescing and concurrent provider-generation publication fencing.

Integration boundary: the coordinator requires exact old/new edit-range pairs from an authoritative transaction receipt. The current public `EditResult.changedRanges` alone is not sufficient to synthesize those pairs. The returned dirty byte ranges are ready for the existing layout invalidation pipeline but are not yet pixel rectangles; the host remains responsible for connecting provider publications and decoration snapshots to frame assembly.

Status: five production SOURCE files and one JVM TEST SOURCE file are committed on the existing renderer/Flow Event PR branch. Exact-head Gradle build and test execution, Android instrumentation, provider integration, and device/performance verification remain separate gates; no pass is inferred from source presence.


### 18.19 Provider decoration to immutable Compose frame integration — 2026-12-13

Implemented the next A6 rendering integration boundary in `:editor-core:editor-presentation`:

- `EditorDecorationFrameAssembler` consumes a `DecorationStoreSnapshot` only when its DocumentId and DocumentVersion match the active document/layout. It performs the existing bounded `VisibleDecorationQuery`, resolves paint style through an injected provider-aware resolver, and maps each decoration to one or more visible wrapped-row fragments using exact measured `TextCaretStopLayout` endpoints.
- Geometry is clipped to the text viewport and the gutter boundary. Missing grapheme-safe endpoints do not get approximated; that fragment is omitted. Unsupported decoration kinds/styles are omitted by an explicit nullable resolver result rather than assigned invented colors or visual semantics.
- `EditorDrawFrameAssembler` now accepts an optional `DecorationStoreSnapshot` and delegates to the decoration frame assembler. `EditorRenderFramePreparer` can obtain the exact-version store snapshot from an injected `(DocumentId, DocumentVersion)` provider and passes it into frame assembly; the provider is called against the acquired snapshot identity/version, not an independently sampled live version. The resulting immutable `EditorDecorationGeometry` list is included in `EditorDrawFrame`, which is already consumed by `EditorRenderSurface` and the existing background/foreground decoration paint passes.
- The injected style resolver is deliberate: `EditorDecoration` is a semantic API contract and does not define color, underline style or theme policy. The renderer must not infer presentation colors from diagnostic kinds or provider metadata without an explicit theme/provider mapping.
- Added JVM regression coverage for wrapped decorations producing multiple visual fragments, clipping to the text viewport, stale document/version rejection, unsupported style filtering, rejection of unmeasured grapheme endpoints, visible-line range containment, the full `DecorationStoreSnapshot → EditorDrawFrameAssembler → EditorDrawFrame` path, and `EditorRenderFramePreparer` obtaining the exact-version store snapshot and publishing the decorated immutable frame.

Integration remains opt-in at the host call site: the owner must supply the current store snapshot and a resolver tied to the active editor theme/provider policy. No document text is read by the decoration mapper, no Piece Tree implementation is referenced, and no pixel mapping is added to the paint renderer.

Validation status: source and test files are committed on the existing PR branch. Exact-head Gradle BUILD / UNIT_TEST and Android instrumentation have not yet been observed; this section does not claim they passed.


### 18.20 Production folding provider and interval-tree foundation — 2026-12-13

Implemented the first production folding subsystem owners in `:editor-core:editor-presentation`, following A6's planned folding sequence and reusing the checked-in `docs/Development-Plan/editor/core` folding semantics:

- `FoldingProviderRegistry` owns thread-safe provider registration for one presentation instance. Registry snapshots are immutable and ordered by descending priority then stable provider ID. Registration handles are idempotent and token-fenced, so closing an obsolete handle cannot unregister a later registration with the same ID. It deliberately does not launch provider jobs or own coroutine scopes.
- `FoldingRegionNormalizer` canonicalizes canonical-UTF-8 half-open ranges, enforces a configurable region budget, rejects duplicate IDs/ranges and crossing intervals, validates explicit parent references, and derives the nearest geometric parent. Nested and disjoint regions remain valid.
- `FoldingRegionTree` builds an immutable document/version-pinned hierarchy iteratively (no recursive tree construction), exposes node lookup, ancestor lookup, deepest-containing lookup and outer-to-inner containing paths. Sibling queries use binary search and half-open end semantics. It retains no text, document snapshot or layout.
- `FoldingSnapshotMerger` validates exact DocumentId, DocumentVersion and computation-scope agreement; rejects incomplete or mixed-scope provider results; namespaces provider-local region IDs; resolves identical ranges by descending provider priority and stable provider ID; and rejects crossing ranges rather than silently discarding structural data. Aggregate provider/region input is bounded before merge allocation.
- `FoldingPipelineTest` adds JVM regression source for provider ordering/lifecycle, stale registration-handle isolation, parent validation/normalization, deep nesting, interval lookup and half-open boundaries, provider ID namespacing, duplicate-range priority and cross-provider crossing rejection.

Reference reuse: `core/editor/structure/Folding.kt` supplies the provider-owned fold-range concept; `core/editor/structure/FoldingModel.kt` establishes the separation between provider candidates and user collapse state; `core/editor/layout/FoldedLayout.kt` demonstrates hiding folded rows through a layout adapter rather than teaching the renderer to reinterpret text. The new implementation changes the reference's 1-based line/Int model to the editor API's version-pinned UTF-8 byte/Long model and keeps the Piece Tree as the sole document storage owner.

Integration boundary: this batch establishes provider registration, canonical nested structure and deterministic provider merging. It does not yet rebase user collapse state across edits, compute visible-line/fold-placeholder geometry, persist fold choices, or wire syntax/LSP providers. Those remain the next A6 folding owners; no existing layout or renderer is bypassed.

Validation status: production and JVM test sources are committed. Exact-head Gradle BUILD / UNIT_TEST and Android/device validation must be confirmed independently; source presence is not test execution evidence.

### 18.21 Folding edit rebasing and user-state reconciliation — 2026-12-13

The next planned folding owners are implemented in the existing `:editor-core:editor-presentation` module:

- `FoldingEditRebaser` accepts an exact document/version-bound batch of old/new canonical UTF-8 byte ranges. It validates cumulative coordinate consistency and rejects ambiguous or overlapping edits. Fold ranges strictly after the edit batch shift by the accumulated byte delta; ranges before remain unchanged; folds touched by edits are removed so they reopen. Nested parent IDs are recomputed after mapping. A range-scoped provider snapshot is discarded if the edit intersects its computation scope because its completeness guarantee is no longer valid.
- `FoldingStateReconciler` keeps user collapse state separate from provider candidates. Complete snapshots prune removed IDs. Same-version partial snapshots prune only prior folds intersecting the refreshed scope. Newer partial snapshots conservatively retain prior IDs until an exact edit mapping or full snapshot makes pruning safe. `collapsedByDefault` is applied only to newly discovered IDs, preserving explicit user expansion.
- Added `FoldingEditRebaserTest` and `FoldingStateReconcilerTest` JVM regression suites covering transaction mapping, boundary affinity, touched-fold invalidation, range completeness, large Long offsets, state retention/pruning and stale/foreign document rejection.

The behavior is adapted from the legacy `FoldingModel.onTextChanged` and `FoldedLayout` sources, while preserving the current architecture's UTF-8 Long coordinates, immutable versioned snapshots and Compose-native separation. No legacy Android View/Canvas type is imported.

Remaining folding work: visible-row/hidden-range indexing, fold command controller, persistence adapter, and wiring provider/state changes into the active viewport/layout invalidation pipeline. Source and test presence are not build or device evidence; exact-head CI remains the verification gate.


### 18.22 Folding visibility, command control and persistence — 2026-12-14

Completed the next four folding owners from the authoritative source map in the existing `:editor-core:editor-presentation` module:

- `FoldingVisibilityIndex` consumes an exact-version `FoldingSnapshot`, `FoldingState`, `VisualLineIndex` and an injected byte-offset-to-`TextPosition` resolver. It translates collapsed regions into hidden logical lines after the visible start line, excludes a line beginning exactly at the half-open fold end, merges nested/adjacent ranges, hides every wrapped fragment of hidden logical lines, and builds binary-search run tables for visible↔unfolded row conversion. Fold placeholders anchor to the final visible wrapped fragment of the start line; anchors hidden by a collapsed ancestor are suppressed. It never reads document text or owns a layout engine.
- `FoldingCommandController` is the synchronized command owner for the active snapshot/state pair. It implements fold, unfold, toggle, recursive fold/unfold, fold-all, unfold-all and reveal at a canonical UTF-8 byte offset. Its generation changes only when a snapshot/state transition is accepted; provider refresh is reconciled and stale document versions are rejected.
- `FoldingStateCodec` persists stable known region IDs separately from collapsed IDs in a deterministic schema-v1 binary record. It uses strict UTF-8, bounded ID/record sizes, duplicate/subset validation, trailing-byte rejection and CRC32.
- `FoldingPersistenceAdapter` serializes suspend storage operations behind a coroutine mutex. It preserves explicit expansion through known IDs, applies defaults only to newly discovered IDs, prunes deleted IDs only with a complete document snapshot, retains out-of-scope state for partial snapshots, and reports corrupt records without deleting user data.
- Corrected `FoldingStateReconciler` so retained IDs outside a prior partial provider snapshot are accepted on subsequent reconciliations; they are user state and cannot be required to exist in a range-scoped provider result.

Added four JVM test files covering visibility/row mapping, command semantics, codec integrity and persistence reconciliation. The reference behavior is taken from the checked-in legacy `FoldingModel.kt` and `FoldedLayout.kt`, while the implementation remains on the current UTF-8 Long/Compose/immutable-snapshot architecture.

Remaining A6 integration work: expose placeholder anchors and hidden-row mapping to final draw-frame/gutter/selection/accessibility surfaces; connect provider computation invalidation to the current document/viewport owner; add syntax/LSP provider adapters and device/performance acceptance. Exact-head build and test evidence remains required.


A6.6 hardening: `FoldingVisibilityIndex.toVisibleIndex` returns null for a hidden row when the viewport contains no visible row above it (including a viewport entirely inside a collapsed body). Out-of-scope collapsed IDs retained by partial snapshots are ignored for the current viewport rather than rejected; `foldAll` preserves those IDs. The codec estimates aggregate encoded size before allocating its output buffer.


The byte-offset-to-logical-position resolver is itself fenced by DocumentId and DocumentVersion. A layout cannot be combined with a coordinate resolver sampled from another document revision.


### Continued implementation — viewport state and anchor foundation (PR #634)

Production source added in `:editor-core:editor-presentation`:
- revision-bound `ScrollAnchor` and identity/version-fenced `ScrollAnchorResolver`;
- viewport geometry intersection `VisibleRangeCalculator` operating on the existing measured `EditorLayoutSnapshot` and visual rows;
- clamped `ViewportStateRestorer` for the public `EditorViewportState` contract;
- synchronized `ViewportScrollStateController` with immutable snapshots and finite delta validation.

JVM regression sources cover row intersection/empty viewport/inverted bounds, scroll state update/delta clamp/reset, and anchor identity/version rejection. These files are SOURCE/TEST SOURCE only until the current branch head's Gradle jobs complete. Host scroll callback wiring and durable per-document viewport persistence remain subsequent tasks; this increment does not mark them WIRED.


### 18.23 Viewport scroll, prefetch and layout coordination — 2026-12-14

Implemented the next viewport owners in the existing `:editor-core:editor-presentation` module, reusing the public `EditorViewportState`, `EditorLayoutSnapshot`, `EditorLayoutEngine` and `LayoutInvalidationPlanner` contracts:

- Scroll bounds are derived from measured content extents minus viewport dimensions. A bounded controller applies absolute and delta scroll requests and immediately clamps after layout bounds change.
- Prefetch planning consumes signed pixel velocity and a caller-provided measured byte estimate per viewport. It caps both velocity amplification and requested bytes, emits only the adjacent range in the direction of travel, and clamps to the document's canonical UTF-8 byte length.
- Anchor capture uses the measured visual row intersecting the viewport top and preserves document ID, document version, canonical byte offset and affinity.
- Viewport layout coordination now connects post-commit changed ranges to `LayoutInvalidationPlanner` and `EditorLayoutEngine`. Geometry reuse is permitted only when the host confirms the same DocumentId and the planner proves that changes are strictly after the visible range. Otherwise it requests the invalidated range, bounded to the snapshot byte length, and rejects a layout result for the wrong document version. Snapshot ownership and closure remain with the caller.

Added five JVM regression source files for bounds, scroll clamping, prefetch direction/budgets, anchor capture and layout reuse/invalidation. The coordinator intentionally does not invent a global visual-row index or duplicate the public viewport state contract.

Remaining integration: wire actual Compose scroll callbacks and viewport dimensions to the controller; connect prefetch plans to document-paging request/cancellation; route frame generations through the renderer's publication gate; persist viewport state per document/session. SOURCE / TEST SOURCE do not imply BUILD / UNIT_TEST / INSTRUMENTED / DEVICE / PERF; those require exact-head evidence.


Viewport restore correctness follow-up (same PR): corrected an invalid local-window/global-index assumption. A bounded `EditorLayoutSnapshot.visualLines` list cannot be used as the maximum global visual-row index, so restoration now preserves saved indices by default and clamps only when an authoritative document-wide maximum is supplied. Added JVM regression coverage for large global row indices and explicit clamping.


### 18.24 Revision-aware decoration storage and query pipeline — 2026-12-14

Implemented the five planned decoration pipeline owners in `:editor-core:editor-presentation`, plus the shared immutable batch model:

- Provider batches are bound to document identity, exact document revision, source identity/priority and optional range scope. Complete source snapshots replace their prior source output; partial results are stored as independently replaceable shards, and complete/partial modes cannot be mixed for one source revision.
- The store enforces source, shard and decoration budgets and publishes immutable snapshots with a monotonic generation. Updates are prepared off to the side and committed only after validation; stale, conflicting or over-budget updates leave the existing state unchanged.
- Exact edit mappings rebase decorations across canonical UTF-8 byte offsets. Decorations intersecting edits are discarded; unaffected later ranges shift through signed cumulative byte deltas. Partial provider shards are invalidated when an edit touches their computed scope.
- Provider output is merged with source-scoped identity and deterministic decoration/provider priority. A reusable interval index filters one document version and uses prefix-maximum end offsets plus binary search for bounded visible-range queries.
- Edit invalidation uses both document version and store generation. If a provider writes another batch while an edit rebase is being prepared, the stale rebase is rejected rather than overwriting that same-version update.

Added five JVM regression sources covering store ownership/budgets, insertion and deletion rebasing, merge precedence, visible interval queries and concurrent invalidation fencing.

Integration still pending: wire the query index into `EditorDrawFrame` assembly and the existing `EditorDecorationRenderer`; add real diagnostic/search/diff/LSP provider adapters and viewport invalidation producers. These components do not read or materialize document text. SOURCE / TEST SOURCE does not imply successful build or test execution.


Decoration correctness follow-up (same PR): added per-document store-generation fencing to prevent lost same-version provider updates during rebase; rejected overlapping partial source shards and ambiguous same-offset insertion mappings; hardened signed delta arithmetic for deletion cases. Regression sources now cover these conditions.


Viewport coordinator follow-up: geometry reuse is now fenced by exact requested-range equality in addition to DocumentId/version. A scroll to a different byte window cannot accidentally return the prior viewport's geometry merely because the latest edit occurred after that old window. Added regression coverage.


### 18.25 Long-offset document paging metadata and resident cache — 2026-12-14

Added six production paging sources and five JVM regression sources on the persistent PR #634 branch. This increment supplies revision-bound canonical UTF-8 page descriptors/indexing, Long byte-offset binary lookup, byte-budget admission, pinned-aware deterministic LRU policy, immutable resident page records and explicit idempotent leases. Page boundaries are not synthesized by cutting raw byte offsets: the index validates a contiguous page sequence emitted by a boundary-aware producer.

Important integration boundary: the pre-existing `PieceTreePageCache` remains UTF-16/Int-based, and the storage-owned `PieceTreeDocumentFragmentServer` remains in place. This new paging cache is not yet connected to a DocumentSnapshot fragment reader or unified with those legacy caches. Next planned owner work is page-boundary resolution, DocumentFragmentReader, cache/lease integration and prefetch request deduplication/cancellation, followed by removal/migration of duplicate legacy cache ownership. No build/test success is implied by source presence.


### Continued A7 implementation — boundary-aware fragment reader (PR #634)

The document-paging component now has a production bounded fragment reader that consumes the public immutable `DocumentSnapshot` contract. It enforces descriptor DocumentId/DocumentVersion equality, document extent, caller maxBytes, complete chunk response and exact byte-range match before constructing a resident page. It does not close or retain the caller's snapshot. Resident byte accounting uses UTF-16 payload storage size rather than canonical UTF-8 byte range length.

A separate `PageBoundaryResolver` aligns a requested local window to UTF-8 scalar and CRLF boundaries, bounded by the actual supplied bytes; callers must supply overlap when a boundary may straddle the window. Regression source covers scalar continuation endpoints, CRLF splits, invalid ranges and fully-consumed windows.

Cache admission hardening fixes projected byte-budget accounting during iterative eviction and adds tests for LRU fit and page replacement. These remain SOURCE / TEST SOURCE; exact-head Gradle BUILD / UNIT_TEST is not yet verified. Follow-up: implement the authoritative page producer that obtains boundary-safe descriptors, prefetch cancellation/dedup, and migration/unification of legacy UTF-16 cache and fragment-server owners as map specifies.


### 18.26 Bounded page-prefetch demand and scheduler — 2026-12-14

Added production demand/policy/scheduler source and JVM regression sources to document-paging. Prefetch demand is immutable and fenced by document ID, exact version and engine generation; page indices are unique, bounded and ordered by explicit direction. The policy emits bounded ahead/behind windows with edge clamps. Scheduler limits simultaneous loaders using a coroutine Semaphore and shares in-flight loads for the same revision/generation/page through a deferred result.

Integration status: SOURCE / TEST SOURCE only. The scheduler is not yet connected to editor-viewport visible range/overscan, cache byte reservation, or PDE attach/detach lifecycle. Next tasks: robust cancellation ownership and byte reservation; add request deduplicator abstraction with cancellation refcounts; wire generation lifecycle and diagnostics; migrate legacy PieceTree page cache/fragment server only after tests establish single cache authority. BUILD / UNIT_TEST not asserted.


### 18.27 Bounded long-line window and cross-page continuation primitives — 2026-12-14 (PR #634)

Added production paging primitives for the planned very-long-line and cross-page state path:

- `LongLineWindowPlanner` selects a bounded Long-byte window around a target position, including EOF caret and empty-line cases, using checked arithmetic and no line-text allocation.
- `CrossPageCarryState` represents incomplete UTF-8 scalar prefixes, pending CR at an EOL seam, and bounded opaque parser/token continuations. UTF-8 prefix validation excludes malformed sequences and complete scalars; caller payloads have explicit configurable limits.
- JVM regression sources validate centered/clamped windows, Long offset handling, overflow rejection, and carry-state limits/validation.

This is SOURCE / TEST SOURCE only. Window edges are raw byte planning outputs and are not independently guaranteed scalar/CRLF boundaries; the consumer must use the existing `PageBoundaryResolver` with supplied overlap. These classes are not yet connected to an authoritative paged line reader, grammar/token carry adapter, viewport prefetch, or the page-cache lease path. Exact-head Gradle build and tests are not asserted. Next integration should preserve the single Piece Tree owner and route all text access through snapshot-bounded reads.


### 18.28 Neutral prefetch Long-extent arithmetic hardening — 2026-12-14 (PR #634)

Adjusted neutral-direction page planning to use bounded left/right distance arithmetic rather than unchecked `anchor + distance` comparisons. This prevents wraparound at Long document/page extents. Also capped eager result-list initial capacity while retaining the configured output bound. Added a near-`Long.MAX_VALUE` regression test. Source-level change only; exact-head BUILD / UNIT_TEST remains unverified.


### 18.29 Cancellation-safe page request deduplication and viewport demand ownership — 2026-12-14 (PR #634 continuation)

Completed the next A7 paging lifecycle slice in the existing `:editor-core:document-paging` owner:

- Added `PageRequestKey` for immutable page identity: DocumentId + DocumentVersion + page index. Engine generation is intentionally excluded from page-content identity, allowing overlapping viewport generations to share the same version-bound page read.
- Added `PagePrefetchDemandKey` for replaceable demand ownership: DocumentId + DocumentVersion + generation. A generation collision in another document/version can no longer cancel unrelated work.
- Added `PageRequestDeduplicator` with reference-counted waiters, lazy loader start, final-waiter cancellation, failure eviction/retry, synchronous close and caller-scope non-ownership.
- Reworked `PagePrefetchScheduler` to use the deduplicator, preserve a newer generation's shared load when an older demand is cancelled, bound concurrent loaders, propagate failures to the requesting coroutine, and synchronously reject/cancel work after close.
- Added immutable scheduler/deduplicator statistics for active demand, in-flight page requests and waiter counts.
- Added focused JVM regression sources for identity keys, same-page deduplication, cross-generation sharing, waiter cancellation, final-waiter loader cancellation, close, failure propagation and retry.
- Updated the module README and comprehensive source map.

Status: production SOURCE and JVM TEST SOURCE are present. Exact-head Gradle compilation/unit-test execution, integration with the Paged Document Engine attach/detach lifecycle, cache byte reservation and viewport/device acceptance are still unverified. No BUILD / UNIT_TEST / DEVICE / PERF pass is claimed.


A7 lifecycle contract correction: page loaders now receive the full `PageRequestKey` and must own a version-bound snapshot lease for the complete load duration. Exact document/version/generation cancellation is exposed separately from the legacy generation-only compatibility method; cancellation in one document cannot cancel an unrelated document that happens to reuse the same generation. Added a JVM regression source for this isolation rule. This remains SOURCE / TEST SOURCE until exact-head validation.


### A7 viewport-demand to resident-page cache integration — 2026-12-14 (PR #634 continuation)

Implemented a production integration slice in the authoritative `:editor-core:document-paging` module:

- `PagePrefetchDemandFactory` converts an exact `DocumentPageIndex` revision, anchor page, scroll direction and generation into a bounded `PagePrefetchDemand`. It rejects out-of-range anchors and normalizes neutral-direction ordering to the demand contract.
- `PagePrefetchCacheCoordinator` wires demand to the existing cancellation-safe `PagePrefetchScheduler`, `DocumentFragmentReader` and `DocumentPageCache`. It validates document/version/page identity, short-circuits resident cache hits, obtains a dedicated immutable snapshot lease per load, validates the lease revision, admits only successful page reads, surfaces cache admission failures and closes each snapshot in `finally`.
- Added JVM test sources for directional demand construction, neutral-order normalization, empty-document behavior, invalid anchor rejection, cache revision binding and invalid read-budget rejection.

Files: 2 production Kotlin sources and 3 JVM test sources (plus this plan/map update). A further regression test rejects a foreign-document demand before snapshot acquisition. Status: SOURCE / TEST SOURCE only. The integration is not yet connected to the live Compose viewport callbacks or Paged Document Engine attach/detach owner. The cache still coexists with the legacy UTF-16 `PieceTreePageCache` and storage-owned fragment server; no migration or single-cache-authority claim is made. BUILD / UNIT_TEST / INSTRUMENTED / DEVICE / PERF require exact-head evidence.


### A7 viewport-demand replacement and in-flight byte admission — 2026-12-14 (PR #634 continuation)

Implemented in the existing consolidated `:editor-core:document-paging` module:

- `PageLoadReservation.kt` [PR SOURCE]: idempotent closeable reservation for transient page-load memory; separate from a resident page lease.
- `PageLoadByteBudget.kt` [PR SOURCE]: FIFO weighted admission for in-flight page decoding. Oversized requests fail before I/O; queued requests are cancellation-safe; budget close rejects pending work; immutable counters expose reserved bytes and queue depth.
- `PagePrefetchCacheCoordinator.kt` [PR SOURCE MODIFIED]: obtains a conservative decoded-heap reservation (2 × indexed UTF-8 byte extent) before acquiring a snapshot or reading. Reservation is released after cache admission or on every failure/cancellation path. Resident cache budget and transient decode budget remain separately accounted.
- `ViewportPageDemandAdapter.kt` [PR SOURCE]: converts a measured half-open viewport byte range into page demand using the exact revision-bound index; all visible pages are excluded from speculative prefetch, including the EOF and empty-document cases.
- `PagePrefetchDemandController.kt` [PR SOURCE]: owns the replaceable latest demand for one editor session; monotonically increasing generations cancel and join prior demand before new work executes. It does not own the scheduler or caller scope.

JVM TEST SOURCE:
- `PageLoadByteBudgetTest.kt`: exact accounting, idempotent release, FIFO weighted admission, cancellation removal, oversized request and closed-budget behavior.
- `ViewportPageDemandAdapterTest.kt`: visible-page exclusion, EOF anchor, empty document and indexed-extent validation.
- `PagePrefetchDemandControllerTest.kt`: generation replacement, monotonic generation guard, owned-job cancellation and caller-scope preservation.

Status: 4 new production Kotlin files + 1 modified production coordinator; 3 new JVM test sources. These remain SOURCE / TEST SOURCE. The adapter/controller are not yet called by the real Compose viewport host or a fully orchestrating PDE session. Legacy `PieceTreeDocumentFragmentServer` and `PieceTreePageCache` consolidation is still open; no second cache is declared authoritative. Exact-head BUILD / UNIT_TEST / INTEGRATION / DEVICE / PERF remain separate and unverified.


**Bounded-admission hardening (same PR):** `PageLoadByteBudget` now caps its FIFO waiter queue (default 1,024) and fails admission when the queue is full; `PagePrefetchPolicy` caps one demand at 4,096 pages. These limits prevent the new accounting layer from replacing unbounded in-flight memory with an unbounded queue of suspended coroutines. This remains SOURCE / TEST SOURCE pending exact-head validation.

PagePrefetchDemandController now cancels the superseded Job synchronously before starting the replacement lazy Job, then joins the prior Job before executing the new demand. This closes the rapid-submit race where a replacement Job could itself be cancelled before its coroutine body ran, leaving an older demand active. `PagePrefetchDemandControllerTest.rapidlySupersededLazyDemandCannotLeaveOlderJobRunning` covers the race. This correction is SOURCE / TEST SOURCE only.
