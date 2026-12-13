> **LEGACY SOURCE MAP NOTICE — 2026-12-12**  
> 当前 main 已将原 27 个 Gradle project 收敛为 11 个模块。下方旧模块章节属于迁移前路径的历史来源地图，**不作为当前 project path 或实施入口**。文末新增「当前 11 模块权威地图」才是开发入口；当前实际文件计数、真实 main 路径和 exact-head CI 以 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 为准。

# ZeroStudio Editor Core 全面源码文件地图

> 更新：2026-12-12（main HEAD 审计修订）。审计基准：main 分支 Git Tree；本文件以实际生产/测试路径为准。
> 本地图同时记录真实存在文件和未来生产文件。文件名为规划项不代表源码已经创建。
> 状态标记：EXISTING=main 已存在；MOVE=计划迁移 owner；REFACTOR=计划拆分/替换；NEW=尚未实现；TEST=测试计划；RETIRED=退役。
> Gradle 模块合并说明：Editor event 是 `:editor-core:editor-runtime` 内的逻辑组件，不是独立 `:editor-core:editor-runtime` project；其真实源码路径以第 19 节为准。

## 0. 阅读规则与审计范围（旧章节为迁移历史；权威地图见文末）

- 本地图覆盖用户指定的 26 个模块。
- 真实文件以 Git Tree 路径为准；README 中的职责描述不自动视为源码实现。
- 生产源码和测试源码分开记录。模块只有 AndroidManifest.xml、README、build.gradle.kts 时，标记为 scaffold，不虚构已有 Kotlin 类。
- 新文件只有在职责、输入/输出、版本边界和测试策略明确后才创建；不得为了“补齐地图”先创建空 class。
- 现有 editor-api 的公共契约文件不在实现模块重复定义；需要扩展时优先扩展现有 API。
- 根目录 editor/ 是 DEPRECATED 历史材料，不作为新源码来源。

## 1. 当前 main 源码盘点摘要

| 模块 | Kotlin/Java 生产文件 | 测试文件 | main 当前状态 |
|---|---:|---:|---|
| document-io | 0 | 0 | Scaffold |
| document-model | 5 | 5 | Production transaction/revision/snapshot-lease foundation; owner migration pending |
| document-paging | 1 | 1 | Partial implementation |
| document-recovery | 0 | 0 | Scaffold |
| document-storage | 5 | 6 | Production storage adapter |
| editor-analysis | 1 | 1 | Symbol provider router only |
| editor-api | 42 | 24 | Broad public contract layer |
| editor-command | 0 | 0 | Scaffold |
| editor-compose | 3 | 1 | Sora AndroidView bridge + bounded line index |
| editor-decoration | 0 | 0 | Scaffold |
| editor-diff | 0 | 0 | Scaffold |
| editor-runtime / editor-event component | 3 | 1 | Typed Flow adapter inside consolidated runtime; producer/session wiring pending |
| editor-input | 0 | 0 | Scaffold |
| editor-language | 0 | 0 | Scaffold |
| editor-language-ats | 0 | 0 | Scaffold |
| editor-layout | 0 | 0 | Scaffold |
| editor-lsp | 7 | 0 | Partial LSP runtime |
| editor-lsp-client | 4 | 1 | LSP4J transport/client |
| editor-lsp-model | 4 | 3 | LSP4J model/config/sync |
| editor-model | 0 | 0 | Scaffold |
| editor-rendering | 0 | 0 | Scaffold |
| editor-search | 0 | 0 | Scaffold |
| editor-treesitter | 0 | 0 | Scaffold |
| editor-ui | 0 | 0 | Physical directory, not included by settings |
| editor-view | 0 | 0 | Physical directory, not included; target RETIRED |
| editor-viewport | 0 | 0 | Scaffold |

说明：editor-api 有 42 个生产 Kotlin 文件和 24 个测试文件；它们主要是稳定公共契约和局部校验，不代表其它模块的实现已接线。

## 2. document-storage

### 2.1 已有生产源码

| 文件 | 当前职责 | 后续处理 |
|---|---|---|
| src/main/kotlin/com/zerostudio/idea/editor/document/storage/PieceTreeDocumentBuffer.kt | PieceTreeTextBuffer 权威适配；UTF-16 内部坐标；读写锁；版本化快照；原子 byte edit 映射；slice-backed undo/redo；历史预算/保存点；bounded search；流式加载/写出；compaction；coordinate index 缓存 | EXISTING + REFACTOR：保持 Piece Tree owner 和低层编辑能力；把通用文件 I/O 编排移到 document-io；公开文档事务协调移到 document-model |
| src/main/kotlin/com/zerostudio/idea/editor/document/storage/PieceTreeDocumentSnapshot.kt | PieceTreeSnapshot + PieceTreeUtf8CoordinateIndex 的不可变 DocumentSnapshot 适配；bounded read；byte/UTF 坐标转换；close 后释放 snapshot/index 引用 | EXISTING：强化 snapshot lease 生命周期和 close race 测试 |
| src/main/kotlin/com/zerostudio/idea/editor/document/storage/PieceTreeUtf8CoordinateIndex.kt | 稀疏行 checkpoint；UTF-8 byte offset 与 Piece Tree UTF-16/UTF-32 坐标转换；拒绝 scalar/CRLF 中间位置 | EXISTING + REFACTOR：拆清索引构建与查询成本；支持增量更新/跨页查询和 Long 文档范围 |
| src/main/kotlin/com/zerostudio/idea/editor/document/storage/PieceTreeEditorDocument.kt | EditorDocument/LargeDocumentAccess 具体 owner；版本事务；历史；snapshot；fragment server；change listener；writeTo/compact/statistics | MOVE：核心 EditorDocument owner/事务/历史协调迁到 document-model；storage 仅保留 Piece Tree storage adapter |
| src/main/kotlin/com/zerostudio/idea/editor/document/storage/PieceTreeDocumentFragmentServer.kt | 有界 fragment cache；版本/文档/范围 cache key；lease pin；LRU eviction；prefetch semaphore；invalidation generation；统计 | MOVE：迁到 document-paging，避免 storage 与 paging 双重缓存 |

### 2.2 已有测试

- PieceTreeDocumentBufferHistoryTest.kt：历史游标、undo/redo、保存点、历史预算与分支。
- PieceTreeDocumentBufferTest.kt：Piece Tree 编辑、读取、版本和存储行为。
- PieceTreeDocumentFragmentServerTest.kt：片段缓存、lease pin、淘汰、prefetch/invalidation。
- PieceTreeDocumentSnapshotTest.kt：快照读取、坐标和生命周期。
- PieceTreeEditorDocumentTest.kt：公共 EditorDocument owner、事务、历史、监听、关闭。
- PieceTreeUtf8CoordinateIndexTest.kt：UTF-8/16/32 映射、Unicode scalar、CRLF、边界。

### 2.3 目标文件地图

- PieceTreeDocumentBuffer.kt [EXISTING/REFACTOR]：唯一 Piece Tree 适配，不承载高层文件系统策略。
- PieceTreeSnapshotLease.kt [NEW]：封装 retained root 的所有权、引用计数/关闭语义。
- PieceTreeEditBatch.kt [NEW]：将已验证的编辑批次映射为 Piece Tree operation；保持原子性。
- PieceTreeStorageStatistics.kt [NEW]：统一存储容量、piece、retained slice、compaction 统计。
- PieceTreeUtf8CoordinateIndex.kt [EXISTING/REFACTOR]：版本固定的内部坐标索引。
- PieceTreeDocumentSnapshot.kt [EXISTING]：只读公共快照适配。
- PieceTreeDocumentFragmentServer.kt [MOVE]：转入 document-paging，不在此模块保留第二份实现。
- PieceTreeEditorDocument.kt [MOVE]：转入 document-model。
- 测试：PieceTreeSnapshotLeaseTest、PieceTreeEditBatchTest、PieceTreeStorageStressTest；原有六个测试随类迁移/重命名并保留。

## 3. document-model

### 当前 main 源码（PR #616、#618 已合并）

| 文件 | 状态 | 职责 |
|---|---|---|
| `src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentCoordinateBridge.kt` | EXISTING / SOURCE | 版本绑定的 UTF-8 Long byte offset/range 与 Piece Tree UTF-16 Int offset/range 双向映射；拒绝 Unicode scalar、surrogate、CRLF 和 stale-index 非法边界。 |
| `src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentDirtyTracker.kt` | EXISTING / SOURCE | 精确 snapshot version 的 savepoint 跟踪；拒绝乱序/过期保存完成；维护替换文档基线。 |
| `src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentRevisionState.kt` | EXISTING / SOURCE | 逻辑文档 revision、generation、dirty projection、savepoint identity 和 external revision 状态。 |
| `src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentSnapshotLeaseRegistry.kt` | EXISTING / SOURCE | owner close 后拒绝新 snapshot acquisition；保留活动 lease，待 suspend read 完成后释放 backing snapshot。 |
| `src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentTransactionCoordinator.kt` | EXISTING / SOURCE | expectedVersion/read-only admission、坐标 preflight、原子 Piece Tree batch、revision/dirty advancement 和 post-commit changed ranges。 |

### 当前 main 测试源码

- `DocumentCoordinateBridgeTest.kt`：UTF-8/16/32、补充平面字符、CRLF、stale index 和版本错配。
- `DocumentDirtyTrackerTest.kt`：精确保存点、乱序/晚到保存、替换基线和非法版本。
- `DocumentRevisionStateTest.kt`：revision/savepoint/external observation/reload 状态迁移。
- `DocumentSnapshotLeaseRegistryTest.kt`：owner/storage close 后快照有效性、新 acquisition 拒绝、幂等 release 和 close/read race。
- `DocumentTransactionCoordinatorTest.kt`：原子编辑、post-commit ranges、stale expectedVersion、scalar boundary、read-only 和 generation-fenced save。

### 当前接线边界

- 上述 5 个生产文件与 5 个测试文件已经在 main；不是待合并分支源码。
- `PieceTreeEditorDocument.kt` 仍在 document-storage，是当前公共 EditorDocument owner；DocumentTransactionCoordinator 尚未成为公共 EditorDocument 唯一 mutation gateway。
- DocumentSnapshotLeaseRegistry 已实现，但现有公共 `snapshot()` 路径尚未全部通过该 registry。
- post-commit Flow Event publisher 尚未接线；必须在 Piece Tree commit 成功且事务锁释放后发布，不得在失败事务或锁内发布。
- document-model 不拥有第二份文本 buffer；document-storage 仍是唯一 Piece Tree 权威存储。

### 后续目标文件

- `PieceTreeEditorDocument.kt` [MOVE]：迁入 document-model，统一 owner、snapshot、history、listener、savepoint 和事务生命周期。
- `DocumentChangePublisher.kt` [NEW]：在成功 commit 后桥接 editor-event/flow-event-core。
- `MultiDocumentTransactionCoordinator.kt` [NEW]：多文档 expectedVersions、preview、commit/compensation。
- `DocumentModelFactory.kt` [NEW]：根据 storage/provider 创建 owner。
- 集成测试：owner close/snapshot lease、事务 gateway 唯一性、并发保存、事件顺序和失败不发布。

### 关键不变量

一个 DocumentId 对应一个逻辑文档；所有页/窗口共享版本；事务原子；异步结果版本不匹配必须拒绝；snapshot 按 lease 规则跨 owner close；所有文本修改最终经唯一 DocumentTransactionCoordinator。


## 4. document-paging

### 已有生产源码
- src/main/kotlin/com/zerostudio/idea/editor/document/paging/PieceTreePageCache.kt [EXISTING]：以 Piece Tree UTF-16 Int offset 划分固定 64K 窗口；按 version/pageIndex 做 LRU；默认 8 MiB 缓存预算；页面缓存不拥有文本真相。
- 当前实现需要复核 snapshot 关闭/释放、Long 全局 byte offset、page boundary 对 Unicode/CRLF 的处理；不能把当前实现标记为完整的 64 位分页系统。
- PieceTreePageCacheTest.kt [TEST]：现有 cache 基本行为。

### 目标生产文件

- DocumentPageIndex.kt [NEW]：全局 byte range ↔ page index 的稀疏索引；不以 UTF-16 Int 作为公共页坐标。
- DocumentPageDescriptor.kt [NEW]：DocumentId/version/page number/byte range/line metadata。
- DocumentPageCache.kt [REFACTOR]：统一 cache owner；按 bytes 预算；支持 pinned/dirty/active windows。
- DocumentPageLease.kt [NEW]：借用窗口、release、pin count、owner close 和 invalidate 语义。
- DocumentFragmentReader.kt [MOVE]：从 PieceTreeDocumentFragmentServer 迁入；从 DocumentSnapshot 读取有界片段。
- PagePrefetchScheduler.kt [NEW]：按滚动方向/优先级预取；并发上限、取消和重复请求合并。
- PageEvictionPolicy.kt [NEW]：LRU/segmented LRU；pin/dirty 不能淘汰。
- PageCacheBudget.kt [NEW]：独立 cache budget、统计、告警和动态调节。
- PageBoundaryResolver.kt [NEW]：UTF-8 scalar、CRLF、line continuation 边界处理。
- LongLineSegmentIndex.kt [NEW]：超长逻辑行的多个可视窗口定位，不复制整行。
- PageCacheInvalidationCoordinator.kt [NEW]：document version 变化时失效/保留策略。
- 测试：DocumentPageIndexTest、DocumentPageCacheTest、DocumentPageLeaseTest、PagePrefetchSchedulerTest、PageBoundaryResolverTest、LongLineSegmentIndexTest、PageCacheStressTest。

## 5. document-io

### 当前状态
main 只有 AndroidManifest、README 和 build.gradle.kts；没有生产源码和测试。

### 目标生产文件

- DocumentStorageProvider.kt [NEW]：文件、SAF、ContentResolver、内存测试 provider 的统一打开/写入/元数据能力。
- DocumentInputHandle.kt [NEW]：输入句柄、长度/mtime/权限、流所有权和 close 语义。
- DocumentOutputHandle.kt [NEW]：临时写入、commit/abort、原子替换能力。
- StreamingDocumentLoader.kt [NEW]：分块读取，按策略创建 Piece Tree 文档；取消和短读处理。
- StreamingDocumentSaver.kt [NEW]：快照流式写出；临时文件、fsync、原子 move 和失败清理。
- TextDecoderPipeline.kt [NEW]：Charset decoder、BOM、malformed/unmappable policy、chunk boundary carry。
- TextEncoderPipeline.kt [NEW]：charset encoder、BOM、replacement/reject、输出字节计数。
- EncodingProbe.kt [NEW]：有界采样、BOM/严格合法性/统计检测 provider；候选与置信度分开。
- LineEndingTracker.kt [NEW]：逐段识别并保留 LF/CRLF/CR 分布，不统一规范化。
- FinalNewlineMetadata.kt [NEW]：文件尾换行状态与保存策略。
- LosslessByteSpanStore.kt [NEW]：非法/无法解码字节的 opaque span 或可逆保留策略；不得静默丢字节。
- DocumentAtomicSaveCoordinator.kt [NEW]：save snapshot version、外部变更、原子替换和冲突检测。
- ExternalDocumentChangeMonitor.kt [NEW]：mtime/size/hash/provider revision 监控。
- DocumentReloadConflictResolver.kt [NEW]：脏文档外部变更、reload/compare/merge 决策。
- StorageProviderRegistry.kt [NEW]：provider scheme/authority 能力注册。
- 测试：StreamingDocumentLoaderTest、StreamingDocumentSaverTest、TextDecoderPipelineTest、TextEncoderPipelineTest、LineEndingRoundTripTest、LosslessByteSpanTest、AtomicSaveFailureTest、SafProviderContractTest、100MiBDocumentIoTest。

## 6. document-recovery

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；没有生产源码和测试。

### 目标生产文件

- RecoveryRecord.kt [NEW]：document identity、base revision、new revision、sequence、timestamp、payload type。
- RecoveryJournalStore.kt [NEW]：append-only journal 存储接口。
- FileRecoveryJournalStore.kt [NEW]：本地文件 journal 实现，分段追加和 fsync 策略。
- RecoveryJournalCodec.kt [NEW]：有版本的二进制记录编码、长度边界和 checksum。
- RecoveryCheckpointStore.kt [NEW]：周期 checkpoint 的临时写入、校验和原子替换。
- RecoveryCoordinator.kt [NEW]：编辑提交后异步 journal、checkpoint 调度、取消和保存完成清理。
- RecoveryReplayEngine.kt [NEW]：按序验证并重放 edit transaction；不跳过未知记录。
- RecoveryIntegrityValidator.kt [NEW]：checksum、序列缺口、版本链和截断尾部验证。
- RecoveryRetentionManager.kt [NEW]：日志预算、checkpoint 周期和旧版本清理。
- RecoverySessionCatalog.kt [NEW]：可恢复文档列表、状态和用户选择。
- RecoveryConflictResolver.kt [NEW]：文件当前版本与 recovery base 不同的 compare/merge/restore 选项。
- 测试：RecoveryJournalCodecTest、RecoveryReplayEngineTest、RecoveryIntegrityValidatorTest、RecoveryCrashFaultInjectionTest、RecoveryRetentionManagerTest、RecoveryLargeDocumentTest。

## 7. editor-api

### 当前生产源码及职责

包根：com.zerostudio.idea.editor.api

#### command
- command/EditorCommand.kt [EXISTING]：基础命令类型、执行结果和 handler 契约。
- command/AdvancedEditorCommands.kt [EXISTING]：多光标、行/词导航、括号、Snippet、LSP 等高级命令契约。
- command/EditorCommandHandlerChain.kt [EXISTING]：handler chain 的顺序/短路执行语义。

#### document
- document/EditorDocument.kt [EXISTING]：DocumentSnapshot、TextEdit、EditTransaction、EditorDocument、EditResult、保存/监听等公共契约。
- document/DocumentHistory.kt [EXISTING]：history policy、position/state、edit group、undo/redo contract。
- document/DocumentLifecycle.kt [EXISTING]：open/save/saveAs/reload/external change contract。
- document/EditDeltaTransformer.kt [EXISTING]：edit 前后 UTF-8 byte offset/range/cursor transform。
- document/HistoryCoalescing.kt [EXISTING]：连续编辑合并描述和纯判定规则。
- document/DocumentFragmentServer.kt [EXISTING]：fragment policy/window/lease/prefetch/statistics contract。
- document/LargeDocumentContracts.kt [EXISTING]：large-document policy、window、storage statistics、streaming writer contract。
- document/MultiCursorEditPlanner.kt [EXISTING]：基于稳定 cursor set 生成版本绑定 edit transaction。

#### encoding
- encoding/TextEncodingRegistry.kt [EXISTING]：charset provider、descriptor、alias resolution 和 registry。
- encoding/TextEncodingDetection.kt [EXISTING]：bounded sample、BOM/strict UTF-8 detection 和 composite detection contract。
- encoding/DocumentEncodingOperations.kt [EXISTING]：编码变更 preview/apply、拒绝原因、source/output charset 和 BOM policy。

#### engine / extension / facade / features
- engine/EditorEngine.kt [EXISTING]：engine capabilities 和 session factory contract。
- engine/EngineCapabilitySnapshot.kt [EXISTING]：supported/experimental/unsupported 能力快照。
- extension/EditorExtension.kt [EXISTING]：extension descriptor、language session/command handler extension point。
- facade/EditorFacade.kt [EXISTING]：统一 facade 与 DefaultEditorFacade 操作入口/兼容映射。
- features/EditorFeatureContracts.kt [EXISTING]：Search、Diff、Decoration、Folding、Navigation、WorkspaceEdit、Refactoring、Snippet、Keymap、InlayHint、CodeLens contracts。

#### input / language
- input/EditorInputContracts.kt [EXISTING]：平台无关 IME、键盘、pointer、paste 和 input handler contracts。
- language/EditorLanguage.kt [EXISTING]：LanguageId/Descriptor/Capabilities/LanguageSession。
- language/EditorLanguageInputFeatures.kt [EXISTING]：局部 UTF-16 窗口、配对符号和换行行为。
- language/LanguageFeatureModels.kt [EXISTING]：Completion、Diagnostic、DocumentSymbol、Hover、SignatureHelp、Folding 等 DTO。
- language/SymbolResolution.kt [EXISTING]：版本化符号解析 request/result/provider/resolver。
- language/SyntaxHighlighting.kt [EXISTING]：语法 token/diagnostic、预算、完整性和 provider。
- language/SyntaxHighlightRouter.kt [EXISTING]：syntax provider 路由与结果校验。

#### layout / lsp / model / session / textboundary / widget
- layout/EditorLayoutContracts.kt [EXISTING]：layout request/result、visual row、text run、hit test。
- lsp/LspContracts.kt [EXISTING]：LSP4J 连接、transport、session 和客户端事件契约。
- lsp/LspDocumentUriMapper.kt [EXISTING]：DocumentId 与 server URI 双向映射。
- lsp/LspPositionMapper.kt [EXISTING]：LSP UTF-8/16/32 Position 与 byte offset 映射。
- lsp/LspTextEditMapper.kt [EXISTING]：LSP4J TextEdit 转 expectedVersion transaction。
- model/EditorIdentity.kt [EXISTING]：WorkspaceId、EditorInstanceId、EditorUri 和坐标空间身份。
- model/EditorTypes.kt [EXISTING]：DocumentId/Version、TextOffset/Range、旧光标兼容模型、模式、编码元数据和 viewport。
- model/TextCoordinate.kt [EXISTING]：UTF-8/16/32 line-column coordinate。
- model/TextCoordinateAdapter.kt [EXISTING]：bounded CharSequence 与 UTF-8 byte offset 转换。
- model/TextEncodingModels.kt [EXISTING]：charset ID、BOM、来源和文档编码状态。
- model/EditorCursor.kt [EXISTING]：单光标/选区值、稳定 ID、affinity、stickiness 和 preferred column。
- model/EditorCursorSet.kt [EXISTING]：不可变多光标集合、主光标身份、移动/选择/编辑合并。
- session/EditorSession.kt [EXISTING]：EditorConfiguration、EditorState、状态监听和 EditorSession contract。
- textboundary/TextBoundaryContracts.kt [EXISTING]：Grapheme/word/subword、delimiter、text object contracts。
- textboundary/TextBoundaryResultValidation.kt [EXISTING]：text-boundary provider request/result consistency validation。
- widget/EditorWidgetConfiguration.kt [EXISTING]：宿主 widget 配置契约。

### 已有 editor-api 测试

- command/EditorCommandContractTest.kt、EditorCommandHandlerChainTest.kt
- document/DocumentHistoryContractsTest.kt、EditDeltaTransformerTest.kt、EditTransactionTest.kt、HistoryCoalescingTest.kt、MultiCursorEditPlannerTest.kt、DocumentLifecycleContractTest.kt、DocumentFragmentContractTest.kt
- encoding/TextEncodingApiTest.kt
- engine/EngineCapabilitySnapshotTest.kt
- extension/EditorExtensionContractTest.kt
- facade/DefaultEditorFacadeTest.kt
- input/EditorInputContractsTest.kt
- language/LanguageFeatureModelsTest.kt、SymbolResolutionApiTest.kt、SyntaxHighlightRouterTest.kt、SyntaxHighlightingApiTest.kt
- lsp/LspPositionMapperTest.kt
- model/EditorCursorSetTest.kt、EditorModelInvariantTest.kt、TextCoordinateAdapterTest.kt
- session/EditorSessionContractTest.kt
- textboundary/TextBoundaryContractsTest.kt、TextBoundaryResultValidationTest.kt
- widget/EditorWidgetConfigurationTest.kt


### PR #615 生命周期 / Fragment 契约（已合并）

- PR #615：`feat/editor-api-p1-lifecycle-fragment-contracts` → `main`，已于 2026-12-11 合并；合并提交：`19cdbb82df9246a9945bbd0540ed519af0a0e12a`。
- 已合并文件：`DocumentLifecycle.kt`、`DocumentFragmentServer.kt`、`EditorDocument.kt`，以及 `DocumentLifecycleContractTest.kt`、`DocumentFragmentContractTest.kt`。
- 主分支 editor-api 当前 Git Tree 统计：42 个 Kotlin/Java 生产文件、30 个 Kotlin/Java 测试文件。
- 历史验证结果：PR #615 的 Actions Run #709 在 `EditorFeatureContracts.kt` 的 immutableMap/immutableList/immutableSet unresolved references 处失败，新增测试未执行。合并状态不等于验证通过；必须在后续修复后对当前精确 commit 重新运行验证。
- 本轮分支不得把 PR #615 标记为未合并，也不得将其失败记录误写为当前分支的测试结果。

### editor-api 后续扩展文件

不重复创建已有 DTO/接口；按现有 EDITOR_DEVELOPMENT_MAP.md P0-P6 完成值类型、DocumentSnapshot、事务、Facade/Session、Command、Input/Layout、Language/Features、LSP、API surface 与兼容性测试。需要新增的 API 文件必须先证明跨模块公开契约缺失，优先使用现有包和类型。

## 8. editor-analysis

### 已有生产源码
- src/main/kotlin/com/zerostudio/idea/editor/analysis/symbol/DocumentSymbolResolverImpl.kt [EXISTING]：按语言过滤 Provider，按 priority 降序/注册顺序选取；验证 providerId/documentId/version/总符号预算和范围；close 时等待 in-flight request 释放 Provider。
- src/test/kotlin/com/zerostudio/idea/editor/analysis/symbol/DocumentSymbolResolverImplTest.kt [TEST]：当前符号 resolver 路由/关闭测试。

### 目标生产文件
- project/ProjectAnalysisCoordinator.kt [NEW]：workspace generation、文件变更队列、分析任务调度。
- index/WorkspaceFileIndex.kt [NEW]：路径、扩展名、文件 metadata 索引；优先复用 core indexing。
- index/DeclarationIndex.kt [NEW]：类型/函数/字段/属性/局部声明索引。
- index/ReferenceIndex.kt [NEW]：读/写引用、调用点和目标符号关系。
- index/ImportDependencyIndex.kt [NEW]：import/use/package/module dependency graph。
- index/InheritanceIndex.kt [NEW]：extends/implements/override hierarchy。
- index/CallIndex.kt [NEW]：调用边、动态分派不确定性和 call hierarchy。
- index/IndexStorage.kt [NEW]：持久化 schema、workspace fingerprint、原子 commit。
- index/IndexInvalidationPlanner.kt [NEW]：文档/依赖/grammar/provider 变更后的增量失效。
- index/IndexRebuildCoordinator.kt [NEW]：全量重建、取消、checkpoint 和进度。
- symbol/DocumentSymbolResolverImpl.kt [EXISTING]：保留并接入 project analysis orchestration。
- symbol/WorkspaceSymbolResolver.kt [NEW]：跨文件符号查询与预算。
- diagnostic/DiagnosticStore.kt [NEW]：按 document/version/source/rule 存储。
- diagnostic/InspectionEngine.kt [NEW]：规则注册、scope、severity、suppressions、baseline。
- diagnostic/QuickFixPlanner.kt [NEW]：诊断到可预览 WorkspaceEdit 的映射。
- refactor/RefactoringPlanner.kt [NEW]：安全重构 preflight、preview、conflict。
- refactor/RenameSymbolPlanner.kt [NEW]：基于精确引用索引的跨文件 rename。
- refactor/ChangeSignaturePlanner.kt [NEW]：参数/返回类型/调用点同步。
- refactor/ExtractInlinePlanner.kt [NEW]：Extract/Inline 的语法与语义前置条件。
- graph/ChangeImpactAnalyzer.kt [NEW]：依赖图上的变更影响范围。
- graph/ArchitectureRuleEngine.kt [NEW]：分层/循环依赖/禁止依赖规则。
- 测试：ProjectAnalysisCoordinatorTest、DeclarationIndexTest、ReferenceIndexTest、IndexInvalidationPlannerTest、IndexPersistenceTest、InspectionEngineTest、RenameSymbolPlannerTest、ChangeImpactAnalyzerTest。

## 9. editor-compose

### 已有生产源码
- src/main/kotlin/com/zerostudio/idea/editorcore/compose/EditorLineIndex.kt [EXISTING]：bounded window 的 UTF-16 local line index；CR/LF/CRLF 行边界；visible line overscan。
- src/main/kotlin/com/zerostudio/idea/editorcore/compose/SoraCodeEditor.kt [EXISTING/REFACTOR]：当前 AndroidView 包装 Sora CodeEditor，转发 EditorWidgetConfiguration；无 Piece Tree 双向 edit bridge，不能用于 100 MiB 主编辑路径。
- src/main/kotlin/com/zerostudio/idea/editorcore/compose/SoraCodeEditorState.kt [EXISTING/REFACTOR]：持有当前 Sora View handle，操作委托给 Sora。
- src/test/kotlin/com/zerostudio/idea/editorcore/compose/EditorLineIndexTest.kt [TEST]。

### 目标原生 Compose 文件
- ZeroEditor.kt [NEW]：对外主 Composable，接收 EditorSession/EditorDocument/EditorConfiguration。
- ZeroEditorState.kt [NEW]：Compose host state、focus、scroll、selection facade；不拥有文档全文。
- EditorSurface.kt [NEW]：surface/pane composition 与 pointer/input routing。
- EditorTextInputHost.kt [NEW]：Compose text input/IME connection；UTF-16 selection bridge。
- EditorTextViewport.kt [NEW]：visible page windows + visual row virtualization。
- EditorCaretLayer.kt [NEW]：primary/secondary caret、blink/affinity。
- EditorSelectionLayer.kt [NEW]：range/rectangular/multi-selection overlay。
- EditorPointerController.kt [NEW]：tap/double/triple/long press/drag/autoscroll。
- EditorKeyboardController.kt [NEW]：hardware key and shortcut routing to editor-input/editor-command。
- EditorAccessibilitySemantics.kt [NEW]：TalkBack selection/caret/action semantics。
- EditorContextToolbar.kt [NEW]：selection actions, quick actions and overflow.
- EditorGutterHost.kt [NEW]：line numbers, breakpoints, diagnostics, fold markers.
- EditorOverlayHost.kt [NEW]：completion/hover/signature/parameter info/quick documentation popups。
- SoraCodeEditor.kt [RETIRED or compatibility-only]：不得作为主编辑器；如保留必须隔离在显式 legacy adapter 并从 100 MiB 路径排除。
- 测试：ZeroEditorStateTest、EditorTextInputHostTest、EditorPointerControllerTest、EditorSelectionLayerTest、EditorAccessibilityTest、EditorComposeInstrumentedTest。

## 10. editor-lsp

### 已有生产源码
- Lsp4jSession.kt [EXISTING]：initialize/initialized/shutdown/exit 状态转换和服务端 position encoding。
- Lsp4jSessionFactory.kt [EXISTING]：创建 transport connection，设置 client position encoding capabilities。
- LspDocumentSyncCoordinator.kt [EXISTING]：didOpen/didChange/didSave/didClose 生命周期协调；按 URI 跟踪 opened documents。
- LspInitializeParamsFactory.kt [EXISTING]：从已验证 server definition 生成 LSP4J InitializeParams。
- LspRequestRegistry.kt [EXISTING]：按 DocumentId/DocumentVersion 跟踪/取消 CompletableFuture。
- LspServerSessionManager.kt [EXISTING]：enabled server 启动、initialize timeout、session register/stop。
- LspSessionRegistry.kt [EXISTING]：按 server id 和 languageId 路由 session。

### 主要缺口与目标文件
- LspFeatureRequestFacade.kt [NEW]：completion/hover/signature/definition/references/symbols/folding/formatting/rename/semantic tokens 等统一 capability-gated facade。
- LspCapabilityRegistry.kt [NEW]：静态/动态注册能力的当前状态与注销。
- LspDocumentSyncState.kt [NEW]：每 URI 同步版本、打开状态、session generation 和顺序。
- LspDocumentSyncCoordinator.kt [EXISTING/REFACTOR]：串行化 didOpen/change/save/close；防止通知乱序、版本跳跃和 session replacement race。
- LspWorkspaceRouter.kt [NEW]：workspace folders、URI root、语言服务器归属与多 server 冲突。
- LspWorkspaceEditCoordinator.kt [NEW]：WorkspaceEdit 转多文档预览/expectedVersions/原子执行。
- LspServerRestartPolicy.kt [NEW]：crash detection、退避、重启上限和用户可见失败。
- LspProgressStore.kt [NEW]：work-done progress 生命周期。
- LspDiagnosticsBridge.kt [NEW]：publishDiagnostics 到 editor-analysis/decoration 的版本化转换。
- LspFeatureResultValidator.kt [NEW]：stale version、URI、session generation、range 和 capability validation。
- 测试：Lsp4jSessionLifecycleTest、LspDocumentSyncCoordinatorTest、LspRequestRegistryRaceTest、LspFeatureRequestFacadeTest、LspWorkspaceEditCoordinatorTest、LspServerRestartPolicyTest、LspLoopbackIntegrationTest。

## 11. editor-lsp-client

### 已有生产源码
- ForwardingLanguageClient.kt [EXISTING]：转发官方 LSP4J LanguageClient callback，包括 diagnostics、applyEdit、dynamic registration、progress、refresh。
- Lsp4jClientConnector.kt [EXISTING]：官方 LSPLauncher client launcher、remote LanguageServer proxy、listener 生命周期。
- LspServerTransportFactory.kt [EXISTING]：PROCESS/SOCKET/AUTO transport 解析、executable locator、Termux RUN_COMMAND、host process launcher。
- ProcessLspTransport.kt [EXISTING]：stdio process；stdout 协议流；stderr 独立消费；process close/destroy。

### 目标扩展文件
- LspTransport.kt [REFACTOR]：明确 transport owner、stream ownership、close idempotence 和 process exit。
- LspProcessPolicy.kt [NEW]：trusted workspace、executable allowlist、working directory、environment allowlist。
- LspProcessMonitor.kt [NEW]：exit code、stderr ring buffer、unexpected EOF、timeout。
- LspSocketTransport.kt [NEW if not already provided by factory]：socket connect timeout、read/write timeout、close。
- LspTransportDiagnostics.kt [NEW]：可观测连接状态和错误原因。
- Lsp4jLauncherLifecycle.kt [NEW]：listener thread/future 管理、取消与关闭竞态。
- 测试：Lsp4jClientConnectorTest、ProcessLspTransportTest、LspProcessPolicyTest、LspProcessMonitorTest、LspSocketTransportTest、LspTransportLeakTest。

## 12. editor-lsp-model

### 已有生产源码
- LspDocumentSyncAdapter.kt [EXISTING]：didOpen/didChange/didSave/didClose 参数构造；FULL/INCREMENTAL/NONE；full sync byte budget。
- LspDocumentSyncSettingsResolver.kt [EXISTING]：ServerCapabilities 转 sync mode/openClose/save。
- LspServerDefinition.kt [EXISTING]：server ID、extensions、language IDs、AUTO/PROCESS/SOCKET、Termux config、JSONC parser。
- LspServerDefinitionStore.kt [EXISTING]：每服务器 JSONC 配置列表、读取、草稿、原子保存/删除。

### 目标扩展文件
- LspCapabilitySnapshot.kt [NEW]：官方 LSP4J ServerCapabilities 的不可变能力快照。
- LspClientCapabilitiesFactory.kt [NEW]：按已实现客户端功能声明能力，不提前声称支持。
- LspWorkspaceUriMapper.kt [NEW]：workspace roots、SAF URI 和 server-visible URI 映射。
- LspWorkspaceEditMapper.kt [NEW]：LSP4J WorkspaceEdit 到内部 transaction/resource operation。
- LspDiagnosticMapper.kt [NEW]：官方 Diagnostic 到 editor-analysis diagnostic source/range/severity。
- LspSemanticTokenMapper.kt [NEW]：semantic token delta/full decode 和 version mapping。
- LspCompletionMapper.kt [NEW]：CompletionItem/CompletionList 与 resolve capability mapping。
- LspServerDefinitionValidator.kt [NEW]：command/environment/URI/extension/root marker 安全验证。
- 测试：LspWorkspaceEditMapperTest、LspDiagnosticMapperTest、LspSemanticTokenMapperTest、LspCapabilitySnapshotTest、LspWorkspaceUriMapperTest。

## 13. editor-language

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；没有 Kotlin/Java 实现或测试。

### 目标生产文件
- LanguageRegistry.kt [NEW]：语言 ID/扩展/MIME/file-name 注册与冲突策略。
- LanguageDescriptorStore.kt [NEW]：语言元数据、优先级和配置快照。
- LanguageCapabilityRouter.kt [NEW]：按 capability 选择 ATS/Tree-sitter/LSP/formatter/completion providers。
- LanguageProviderRegistry.kt [NEW]：Provider ID、priority、supports、lifecycle 和 deterministic selection。
- LanguageSessionFactory.kt [NEW]：为 document/session 创建语言能力聚合会话。
- LanguageInjectionRegionIndex.kt [NEW]：嵌入语言片段范围与父语言版本。
- LanguageFormattingCoordinator.kt [NEW]：format/range/on-type formatting provider 路由和 transaction apply。
- LanguageIndentationEngine.kt [NEW]：indent/newline/electric-character rules。
- LanguagePairingEngine.kt [NEW]：括号/引号/skip-over/surround 规则；遵循 syntax context。
- LanguageFeatureMerger.kt [NEW]：completion/diagnostics/hover/semantic result 来源合并和去重。
- 测试：LanguageRegistryTest、LanguageCapabilityRouterTest、LanguageProviderRegistryTest、LanguageInjectionRegionIndexTest、LanguageFeatureMergerTest。

## 14. editor-language-ats

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；README 已定义 TSH/ATS adapter 边界，但没有 Kotlin/Java 实现或测试。

### 目标生产文件
- TshLanguageProfileRegistry.kt [NEW]：Windbell TSH profile discovery/load/version.
- TshHighlightProvider.kt [NEW]：实现 Editor API SyntaxHighlightProvider。
- TshTextAccessAdapter.kt [NEW]：把 bounded DocumentSnapshot/page lease 适配为 TSH text access，不 flatten 全文。
- TshRangeMapper.kt [NEW]：TSH/PieceTree UTF-16 ranges 与 UTF-8 byte ranges 映射。
- TshCaptureNormalizer.kt [NEW]：ATS selector、Tree-sitter Query 和 optional Regex capture 归一化。
- TshStyleResolver.kt [NEW]：TSH theme/style/color scheme 到 editor rendering style token。
- TshIncrementalInvalidation.kt [NEW]：documentVersion/grammar/profile/tree revision cache invalidation。
- TshParserSessionOwner.kt [NEW]：parser/tree/profile resource lifecycle；取消和 close race。
- TshProviderDiagnostics.kt [NEW]：parse errors、unsupported grammar、partial/truncated status。
- 测试：TshHighlightProviderTest、TshRangeMapperTest、TshCaptureNormalizerTest、TshIncrementalInvalidationTest、TshLargeDocumentTest、TshNativeLifecycleTest。

## 15. editor-treesitter

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；没有 Kotlin/Java runtime source。

### 目标生产文件
- TreeSitterRuntime.kt [NEW]：native runtime init/version/ABI compatibility。
- GrammarDescriptor.kt [NEW]：grammar identity、language ABI、native library mapping、supported extensions。
- GrammarRegistry.kt [NEW]：grammar registration/load/unload and conflict resolution。
- TreeSitterParserPool.kt [NEW]：per-language parser pool、thread confinement、bounded capacity。
- TreeSitterDocumentSession.kt [NEW]：one document/version parser session and tree ownership。
- TreeSitterIncrementalParser.kt [NEW]：InputEdit generation, tree edit, incremental parse and cancellation。
- TreeSitterTextProvider.kt [NEW]：bounded snapshot/page access to parser; no full String flattening。
- TreeSitterQueryCompiler.kt [NEW]：compile embedded queries and cache by grammar/query revision。
- TreeSitterQueryExecutor.kt [NEW]：bounded capture execution, range filter and cancellation。
- TreeSitterSyntaxErrorMapper.kt [NEW]：ERROR/MISSING nodes to diagnostics.
- TreeSitterNativeResourceRegistry.kt [NEW]：native pointer ownership and deterministic close.
- 测试：GrammarRegistryTest、TreeSitterIncrementalParserTest、TreeSitterQueryExecutorTest、TreeSitterNativeResourceRegistryTest、TreeSitterLargeDocumentTest；设备端 Native crash/fuzz test。

## 16. editor-search

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；没有生产源码或测试。

### 目标生产文件
- SearchQuery.kt [NEW]：literal/regex/whole-word/case/normalization/scope/options。
- SearchRequest.kt [NEW]：document/workspace scope、version、budget、cancellation。
- SearchMatch.kt [NEW]：DocumentId/version、byte range、line/context、source completeness。
- DocumentSearchEngine.kt [NEW]：bounded page-by-page literal scan。
- RegexSearchEngine.kt [NEW]：安全 regex backend、step/time/result budget、cancellation。
- TrigramIndex.kt [NEW]：候选片段索引和增量更新。
- WorkspaceSearchCoordinator.kt [NEW]：多文件并发、结果流、scope filter。
- FuzzyFileSearch.kt [NEW]：路径/name fuzzy ranking。
- FuzzySymbolSearch.kt [NEW]：复用 editor-analysis symbol index。
- SearchReplacePlanner.kt [NEW]：结果版本验证、preview、transaction plan。
- SearchResultStore.kt [NEW]：分页结果、稳定排序、stale invalidation。
- 测试：DocumentSearchEngineTest、RegexSearchEngineTest、TrigramIndexTest、WorkspaceSearchCoordinatorTest、SearchReplacePlannerTest、100MiBSearchTest。

## 17. editor-diff

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；没有生产源码或测试。

### 目标生产文件
- DiffRequest.kt [NEW]：source/target snapshots、version、options、budget。
- DiffHunk.kt [NEW]：change type、ranges、line/byte mappings。
- LineDiffEngine.kt [NEW]：Myers baseline and bounded strategy selection。
- PatienceDiffEngine.kt [NEW]：unique-line anchors for moved/reordered blocks。
- HistogramDiffEngine.kt [NEW]：low-frequency anchors。
- IntralineDiffEngine.kt [NEW]：grapheme-aware changed spans。
- ThreeWayMergeEngine.kt [NEW]：base/left/right conflict hunks。
- DiffCoordinateMapper.kt [NEW]：old/new byte offsets and line map。
- MergeConflictResolver.kt [NEW]：accept left/right/both/manual edits with expectedVersion。
- DiffApplyCoordinator.kt [NEW]：preview and atomic apply through document-model。
- 测试：LineDiffEngineTest、IntralineDiffEngineTest、ThreeWayMergeEngineTest、DiffCoordinateMapperTest、DiffLargeDocumentTest。

## 18. editor-decoration

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；没有生产源码或测试。

### 目标生产文件
- Decoration.kt [NEW]：immutable decoration identity/source/range/style/version/priority。
- DecorationLayer.kt [NEW]：syntax/semantic/diagnostic/search/diff/breakpoint/execution/bookmark layers。
- DecorationStore.kt [NEW]：按 document/version/layer 管理批次。
- DecorationRangeTransformer.kt [NEW]：edit delta mapping/stickiness/invalidation。
- DecorationMerger.kt [NEW]：priority、overlap、dedup and source precedence。
- VisibleDecorationQuery.kt [NEW]：viewport-bounded query。
- DecorationInvalidationCoordinator.kt [NEW]：document and provider generation invalidation。
- 测试：DecorationRangeTransformerTest、DecorationMergerTest、VisibleDecorationQueryTest、DecorationStoreConcurrencyTest。

## 19. editor-event

### 当前 main 源码（Editor event component；PR #617 已合并并随 editor-runtime consolidation 迁入）

| 文件 | 状态 | 职责 |
|---|---|---|
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDomainEvent.kt` | EXISTING / SOURCE | 不可变、带版本的 editor-domain payload，实现共享 Flow Event 的 Event marker。 |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventBus.kt` | EXISTING / SOURCE | 编辑器侧 publish/collect/subscribe API；公开 envelope/topic/scope/subscription 类型来自 flow-event-core。 |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHub.kt` | EXISTING / SOURCE | 适配 EventPublisher/EventSubscriber；使用 facade-local SubscriptionRegistry 管理本 facade 的订阅。 |
| `editor-core/editor-runtime/src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt` | EXISTING / TEST SOURCE | envelope/sequence、document scope isolation、facade close ownership、managed subscription 和 payload validation。 |

### 所有权与架构边界

- 通用事件投递机制由 `:flow-event:flow-event-core` 拥有；editor-event 只拥有 editor-domain 事件语义和薄适配层。
- EditorEventHub 不隐式创建/关闭 application-scoped bus，也不关闭调用方 CoroutineScope。
- EditorEventHub.close() 只取消本 facade 注册的订阅。
- DocumentChanged 只能在 authoritative document transaction 成功提交后发布，payload DocumentVersion 必须是已提交版本。
- Cursor、selection、viewport 等当前状态继续由 EditorSession.stateFlow 提供；不重复建立 EditorStateStream。
- 高频 progress/state 应使用 StateEventStream 或专门 conflated stream；ordered domain event topic 不承载终端输出、build log 或 edit journal。

### 当前接线与验证缺口

- 3 个生产源码和 1 个测试源码已经在 main；不再是 scaffold。
- document-model/editor-model 尚未接入真实 runtime producer；当前属于 SOURCE / TEST SOURCE，不是端到端 WIRED。
- workspace/project/session scope factory、指标和 durable delivery 不应在没有 owner/产品语义时虚构；当前不承诺 durable replay/acknowledgement。
- exact-head BUILD / UNIT_TEST 未验证；需要同时验证 flow-event-core 与 editor-event 的 compile/test。

### 后续文件规划

- DocumentChangePublisher [NEW]：由 document-model 在成功 commit 后调用。
- Workspace/Project scope factory [NEW]：待对应模型 owner 存在后增加。
- 高速状态流与 ordered domain event 分离；不得用无界 buffer 代替可靠性设计。


## 20. editor-command

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；editor-api 已有 EditorCommand、AdvancedEditorCommands 和 EditorCommandHandlerChain contracts。

### 目标生产文件
- EditorCommandRegistry.kt [NEW]：唯一 ID、重复注册、owner、priority 和 unregister lifecycle。
- EditorCommandDescriptor.kt [NEW]：title/group/shortcut/context/availability metadata。
- EditorCommandContext.kt [NEW]：document/session/cursor/selection/workspace snapshot。
- EditorCommandDispatcher.kt [NEW]：handler chain、short-circuit、cancellation、error mapping。
- EditorCommandTransactionExecutor.kt [NEW]：command -> EditTransaction -> result/event/history。
- EditorCommandEnablement.kt [NEW]：selection/language/capability/readOnly context predicates。
- EditorCommandRepeatController.kt [NEW]：repeat/dot-repeat eligibility and replay-safe command arguments。
- EditorMacroRecorder.kt [NEW]：可记录命令序列；明确不可重放的外部副作用。
- BuiltInEditingCommands.kt [NEW]：line/word/paragraph/comment/indent/transpose/sort/deduplicate commands。
- CodeGenerationCommands.kt [NEW]：generate constructor/accessors/override/import actions delegated to language providers。
- 测试：EditorCommandRegistryTest、EditorCommandDispatcherTest、EditorCommandTransactionExecutorTest、EditorCommandRepeatTest、BuiltInEditingCommandsTest。

## 21. editor-input

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；editor-api 已有平台无关输入和 IME contract。

### 目标生产文件
- EditorInputRouter.kt [NEW]：platform input event -> editor intent/command。
- ComposeTextInputAdapter.kt [NEW]：Compose text input session and IME connection bridge。
- ImeCompositionController.kt [NEW]：composing/commit/delete/selection lifecycle state machine。
- HardwareKeyboardRouter.kt [NEW]：key events、repeat、modifier/chord。
- KeymapResolver.kt [NEW]：platform-aware keymap/context conflict resolution。
- PointerSelectionController.kt [NEW]：tap/double/triple/long press/drag/rectangular selection。
- MultiCaretInputController.kt [NEW]：multi-caret typing/delete/paste/indent and conflict coalescing。
- SmartPairController.kt [NEW]：auto-close/skip-over/surround with syntax-aware context。
- AutoIndentController.kt [NEW]：newline/indent/electric-character behavior delegated to language provider。
- ClipboardController.kt [NEW]：typed paste payload, multi-selection and large paste streaming。
- DragDropController.kt [NEW]：text/file drop, autoscroll and selection ownership。
- AccessibilityInputAdapter.kt [NEW]：accessibility actions mapped to commands。
- 测试：ImeCompositionControllerTest、KeymapResolverTest、PointerSelectionControllerTest、MultiCaretInputControllerTest、SmartPairControllerTest、ClipboardControllerTest。

## 22. editor-model

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；editor-api 已有 EditorSession/EditorState/CursorSet contracts。

### 目标生产文件
- DefaultEditorSession.kt [NEW]：EditorSession concrete runtime lifecycle。
- EditorStateStore.kt [NEW]：StateFlow state snapshots and revision consistency。
- EditorConfigurationStore.kt [NEW]：editor preferences/config profile and validation。
- EditorViewState.kt [NEW]：per-view caret/selection/viewport/fold/scroll state；文档内容不复制。
- EditorPaneModel.kt [NEW]：split panes and shared document sessions。
- EditorNavigationHistory.kt [NEW]：caret/file navigation locations and recent locations。
- EditorSessionRestorer.kt [NEW]：persist/restore tabs, caret, selection, scroll and folds。
- EditorStateReconciler.kt [NEW]：document version changes -> cursor/selection rebasing。
- 测试：DefaultEditorSessionTest、EditorStateStoreConcurrencyTest、EditorPaneModelTest、EditorSessionRestorerTest、EditorStateReconcilerTest。

## 23. editor-layout

### 当前状态
`editor-core/editor-presentation` 已有 Compose 布局生产组件；当前执行链为有界 `DocumentSnapshot` 读取 → `TextLayoutEngine` → 视觉行与文本缓存。完整接入仍受 Tab Stop、增量失效协调、长行软换行接缝和设备级验证约束。

### 目标生产文件与当前状态
- TextLayoutEngine.kt [EXISTING / PARTIAL]：bounded snapshot window -> visual rows/runs/caret geometry；尚未完成 viewport seam 与 tab expansion。
- FontMetricsCache.kt [EXISTING]：renderer-local bounded Compose line-box metrics cache.
- GlyphRunShaper.kt [EXISTING]：single-paragraph shaping, ligature, fallback and BiDi run boundaries.
- GraphemeLayoutIndex.kt [EXISTING]：bounded UTF-16 grapheme-boundary indexing; platform Unicode-version behavior is documented.
- TabStopCalculator.kt [EXISTING]：strict-forward logical display-column tab stops and pixel positions based on measured space advance.
- MeasuredDisplayColumnResolver (implemented in TabStopCalculator.kt) [EXISTING / WIRED FOR NO-WRAP SEGMENTS]：measures bounded grapheme advances through Compose paragraph caret geometry, resolves tab-separated runs against the active font's measured space advance, and exposes immutable UTF-16 boundary-to-display-column checkpoints; `TextLayoutEngine` now uses `EditorLayoutConstraints.tabWidth` to expand tabs before no-wrap shaping. Wrapped-layout tab expansion is now wired through measured Compose display-column carry and `TabExpansionMap`; expanded visual-row boundaries, caret stops and BiDi run ranges are mapped back to source UTF-16 before canonical UTF-8 conversion. A source tab is kept atomic: if a wrapped row boundary falls inside its synthetic spaces, layout rejects the ambiguous split instead of publishing overlapping source ranges. A viewport beginning mid-line currently reads at most the 1 MiB per-line prefix budget; a persistent sparse display-column index is still required for larger prefixes. Compose instrumentation source covers wrapped-tab range continuity; exact-head execution remains pending.
- TEST SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/MeasuredDisplayColumnResolverComposeTest.kt` — validates measured tab expansion, initial display-column carry and rejection of UTF-16 offsets inside supplementary graphemes.
- LineWrapEngine.kt [EXISTING]：Compose soft-wrap visual-row mapping.
- LongLineLayoutSegmenter.kt [EXISTING]：bounded grapheme-safe core/context segments.
- VisualLineIndex.kt [EXISTING]：logical line ↔ visual row mapping.
- LayoutInvalidationPlanner.kt [EXISTING / NOT WIRED TO VIEWPORT COORDINATOR]：post-commit byte-range invalidation decisions.
- LayoutSnapshotCache.kt [EXISTING]：version/config/viewport keyed bounded cache (64 entries, 16,384 rows and 262,144 aggregate caret stops by default).
- TextHitTester.kt [EXISTING]：pixel coordinate -> grapheme-boundary byte offset using Compose-measured caret stops, including dual visual positions at BiDi boundaries.
- Tests: `TextHitTesterTest.kt`, `TextLayoutEngineComposeTest.kt` and the existing layout component suites.

## 24. editor-viewport

### 当前状态
main 只有 AndroidManifest、README、build.gradle.kts；editor-api 有 viewport/layout contracts。

### 目标生产文件
- EditorViewportState.kt [NEW]：scroll position, visible byte range, visual row range。
- VisibleRangeCalculator.kt [NEW]：layout row + viewport bounds -> visible document range。
- ScrollAnchor.kt [NEW]：stable document anchor across edits/reflow。
- ViewportScrollController.kt [NEW]：vertical/horizontal scroll, fling and jump navigation。
- FoldRegionController.kt [NEW]：nested fold state and invalidation from syntax ranges。
- StickyScrollModel.kt [NEW]：pinned enclosing declarations at viewport top。
- ViewportPrefetchPlanner.kt [NEW]：direction/velocity based page and layout prefetch hints。
- MinimapViewportMapper.kt [NEW]：minimap position ↔ document range。
- ViewportStateRestorer.kt [NEW]：per-document scroll/fold restore。
- 测试：VisibleRangeCalculatorTest、ScrollAnchorTest、FoldRegionControllerTest、ViewportPrefetchPlannerTest、MinimapViewportMapperTest。

## 25. editor-rendering（已合并至 :editor-core:editor-presentation）

### 当前状态
原 `editor-rendering` 是来源职责，不是当前独立 Gradle project。main 已将 layout、viewport、rendering、decoration 统一收敛至 `:editor-core:editor-presentation`。不得重新创建重复的 `:editor-core:editor-renderer` project；渲染实现包为 `com.zerostudio.idea.editor.presentation.rendering`。

生产绘制层已具备不可变有界 draw frame、Compose TextMeasurer glyph renderer、gutter、selection/caret、decoration、whitespace、error stripe、inline widget、minimap、draw invalidation scheduler 和有界文本/字体度量缓存。最新新增的 DocumentSnapshot → draw frame 装配及 Compose surface 入口，详见 A6 的 Rendering 源码清单。

### 当前生产职责与剩余门槛
- Frame assembly：按版本固定的 DocumentSnapshot + EditorLayoutSnapshot 生成可绘制帧；每个可见 visual-line range 一次有界读取；UTF-8 scalar 边界映射；禁止全文件读取。
- Compose surface：主文本 surface 与可选 minimap surface 分开组合；绘制阶段不做 I/O、解析、坐标转换或状态变更。
- Renderer：只消费已解析的 bounded immutable geometry；不拥有 Piece Tree、不解析语法、不将 byte offset 映射为像素。
- Tests：JVM assembler Unicode/range/budget/version tests；Android Compose Canvas instrumentation；设备执行、帧时间/分配量/内存基线仍需实测。

### Frame publication ordering (production implementation slice)
- NEW / PR #633 (not yet in main): `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameGenerationGate.kt` — synchronized, allocation-free generation gate rejecting duplicate/out-of-order frame publication; retains only the last accepted generation; explicit reset on session replacement. The host producer must supply monotonically increasing `EditorDrawFrame.generation` values within one attached session. This gate does not infer or order document versions.
- TEST SOURCE / PR #633 (not yet in main): `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameGenerationGateTest.kt` — first/increasing generation acceptance, duplicate/stale rejection, session reset and concurrent duplicate publication (exact-head execution remains a separate validation gate).

## 26. editor-ui → editor-core integration

### 当前状态
editor-ui 目录存在但未 include，且没有 Kotlin/Java 生产源码；editor-core/README 明确目标是将 editor-ui 调整为 editor-core。

### 目标文件（迁移后的 :editor-core:editor-core）
- EditorRuntime.kt [NEW]：runtime composition root and lifecycle。
- EditorModuleGraph.kt [NEW]：wire document, input, command, event, language, layout, LSP and search services。
- EditorDocumentSessionFactory.kt [NEW]：open document -> storage/model/io/paging/recovery integration。
- EditorFeatureCoordinator.kt [NEW]：feature availability and provider routing。
- EditorWorkspaceBinding.kt [NEW]：workspace/project identity and document mapping。
- EditorToolWindowBridge.kt [NEW]：problems/search/structure/diff/terminal/debugger tool window anchors。
- EditorHostConfiguration.kt [NEW]：host supplied dependencies, policies and platform capabilities。
- EditorRuntimeDiagnostics.kt [NEW]：module readiness, provider health and cache budgets。
- 测试：EditorRuntimeCompositionTest、EditorModuleGraphTest、EditorDocumentSessionFactoryTest、EditorFeatureCoordinatorTest。

不要将所有实现塞入该集成模块；它只负责 wiring 和宿主 API。

## 27. editor-view（RETIRED）

- main 当前物理目录存在但未 include，无 Kotlin/Java 源码。
- NEW_EDITOR_ARCHITECTURE 明确新架构移除 editor-view，所有主编辑器 UI 采用原生 Compose。
- 不新增 EditorView、ViewEditorHost、AndroidView wrapper 等生产类。
- 迁移/清理工作：检查所有 project dependency、settings.gradle.kts、README、source map；删除空目录前确认没有外部引用。
- SoraCodeEditor AndroidView 适配不是保留 editor-view 的理由，应由 editor-compose 的 native Compose surface 取代。

## 28. editor-lsp / client / model 已有文件的职责补充

### editor-lsp 已有 7 个文件
- Lsp4jSession.kt：LSP session initialize/initialized/shutdown/exit lifecycle。
- Lsp4jSessionFactory.kt：LSP4J connector + transport + client capability setup。
- LspDocumentSyncCoordinator.kt：didOpen/change/save/close orchestration。
- LspInitializeParamsFactory.kt：validated server definition -> InitializeParams。
- LspRequestRegistry.kt：按 document/version 跟踪和取消 LSP futures。
- LspServerSessionManager.kt：启动 server、initialize timeout、session registration。
- LspSessionRegistry.kt：按 server id/language id 查找 session。

### editor-lsp-client 已有 4 个文件
- ForwardingLanguageClient.kt：LSP4J callback 转发到宿主 event handler。
- Lsp4jClientConnector.kt：官方 LSPLauncher client connector。
- LspServerTransportFactory.kt：process/socket/auto/Termux/host launcher 解析。
- ProcessLspTransport.kt：stdio transport，stdout 协议专用、stderr drain、process close。

### editor-lsp-model 已有 4 个文件
- LspDocumentSyncAdapter.kt：官方 LSP4J didOpen/didChange/didSave/didClose 参数与同步预算。
- LspDocumentSyncSettingsResolver.kt：ServerCapabilities -> NONE/FULL/INCREMENTAL/openClose/save。
- LspServerDefinition.kt：server config model、connection config、JSONC parse。
- LspServerDefinitionStore.kt：per-server JSONC file store、draft、atomic save/delete。

## 29. 模块文件地图的实施顺序

1. A0：修复 settings/物理目录/模块文档冲突；确认 editor-ui → editor-core 和 editor-view retire。
2. A1：document-storage + document-model；迁移 PieceTreeEditorDocument，稳定 byte/UTF16 bridge。
3. A2：document-paging；迁移 PieceTreeDocumentFragmentServer，统一唯一缓存；补 snapshot leak/lease tests。
4. A3：document-io + document-recovery；先做 byte-preserving streaming 和 journal。
5. A4：editor-model/event/command/input；以 editor-api contract 为边界。
6. A5：editor-layout/viewport/decoration/rendering/compose；替换 Sora AndroidView 主表面。
7. A6：editor-language/treesitter/language-ats；真实 TSH/Tree-sitter integration。
8. A7：editor-search/diff；跨页和大文件预算。
9. A8：editor-analysis；先 syntax-derived declaration index，再接 LSP/编译器 semantic facts。
10. A9：editor-lsp-model/client/lsp；补 feature facade、WorkspaceEdit、动态注册和集成测试。
11. A10：editor-core integration；宿主工作台、工具窗口和完整运行链路。

---

**维护要求：** 每次开发前先核对当前 main 与未合并 PR；完成文件后更新本地图中的状态、职责、测试和依赖。不要把本计划中的 NEW 项当成已存在文件，不要用空实现满足文件数量要求。




# 当前 11 模块权威地图（2026-12-12）

> 本节 supersedes the legacy module-by-module sections above for current development paths. Exact counts/head/CI evidence stay in MAIN_BRANCH_SOURCE_AUDIT. Target names below are planned unless marked EXISTING.

## A. 11 Gradle modules and source map

### A1. editor-api — EXISTING contracts
Physical root: `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/`.
Areas: command/document/encoding/engine/extension/facade/features/input/language/layout/lsp/model/session/textboundary/widget. Reuse `features/EditorFeatureContracts.kt`, `lsp/LspContracts.kt`, `lsp/LspPositionMapper.kt`; no duplicate contract or coordinate mapping layer. API additions only when source search confirms absence.

### A2. document-engine — EXISTING Piece Tree/document base
Verified roots:
- `editor-core/document-engine/src/main/java/x/github/module/piecetable/` (Piece Tree primitives).
- `.../src/main/kotlin/com/zerostudio/idea/editor/document/model/`: DocumentCoordinateBridge, DocumentDirtyTracker, DocumentRevisionState, DocumentSnapshotLeaseRegistry, DocumentTransactionCoordinator.
- `.../src/main/kotlin/com/zerostudio/idea/editor/document/storage/`: PieceTreeDocumentBuffer, PieceTreeDocumentFragmentServer, PieceTreeDocumentSnapshot, PieceTreeEditorDocument, PieceTreeUtf8CoordinateIndex.
Targets: single Document Owner/mutation gateway wiring, full snapshot lease acquisition/release, external-change reconciliation. PieceTreeEditorDocument currently in storage path; owner migration is logical/refactor task and must not create parallel owner. Fragment server cache/lease consolidation to document-paging only after dependency graph reviewed.

### A3. document-paging — EXISTING cache/state foundation; PDE logic here
Verified:
- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/document/paging/PieceTreePageCache.kt`
- `.../paged/engine/PagedDocumentEngineState.kt`
- `.../paged/engine/PagedDocumentStateMachine.kt`
NEW targets: PagedDocumentEngine, PagedDocumentEngineConfig, PagedDocumentWindowController, PagedDocumentRequestToken, PageRequestDeduplicator, PagePrefetchScheduler, LongLineWindowPlanner, CrossPageCarryState. Add DocumentPageIndex or lease registry only if no equivalent exists; one global Long byte index/cache/lease owner. Tests: stale generation, cancellation, dedup, pin/evict/budget, UTF-8/CRLF cross-page, very-long-line/no-newline.

### A4. document-io — scaffold; all below NEW
DocumentStorageProvider, StreamingDocumentLoader/Saver, CharsetDetectionPolicy, DocumentEncodingMetadata, BomPolicy, LineEndingMetadata, InvalidBytePolicy, AtomicSaveCoordinator, SaveSnapshotVersionGuard, ExternalDocumentChangeWatcher/ConflictResolver, DocumentRecoveryJournal, RecoveryCheckpointStore, DocumentRecoveryCoordinator.
Tests: byte-identical roundtrip, BOM/charset, mixed LF/CRLF/CR, final newline, invalid bytes, cancellation, atomic replace, concurrent save, external conflict, fault injection, 100 MiB heap bound.

### A5. editor-runtime — EXISTING event foundation
Verified current source: `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editor/runtime/event/{EditorDomainEvent,EditorEventBus,EditorEventHub}.kt` (paths individually audit-verified).
NEW: DefaultEditorSession, EditorStateStore, EditorViewState, EditorStateReconciler, EditorNavigationHistory, EditorSessionRestorer; EditorCommandRegistry/Dispatcher/Context/TransactionExecutor/BuiltInEditingCommands; EditorInputRouter, ComposeTextInputAdapter, ImeCompositionController, HardwareKeyboardRouter, PointerSelectionController, MultiCaretInputController, SmartPairController, AutoIndentController, ClipboardController, DragDropController, AccessibilityInputAdapter; EditorNavigationController, EditorSelectionController, RectangularSelectionController, VirtualSpaceController, SmartHomeEndController, EditorActionRepeatController.
Tests: IME ordered composition/stale session, key chords/repeat, multi-caret normalization/rebase, pointer device matrix, large clipboard, atomic command, Flow lifecycle/backpressure.

### A6. editor-presentation — partial production implementation; remaining target NEW
Layout: TextLayoutEngine [EXISTING / PARTIAL INTEGRATION], GlyphRunShaper [EXISTING], FontMetricsCache [EXISTING], GraphemeLayoutIndex [EXISTING], BidiResolver [EXISTING], TabStopCalculator [EXISTING / WIRED FOR NO-WRAP], TabExpansionMap [EXISTING / WIRED FOR NO-WRAP AND SOFT-WRAPPED SEGMENTS; MID-LINE LARGE-PREFIX INDEX PENDING], LineWrapEngine [EXISTING], LongLineLayoutSegmenter [EXISTING], VisualLineIndex [EXISTING], LayoutInvalidationPlanner [EXISTING / NOT WIRED TO VIEWPORT COORDINATOR], LayoutSnapshotCache [EXISTING], TextHitTester [EXISTING].
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/FontMetricsCache.kt` — bounded renderer-local LRU of Compose-measured one-line line-box metrics; key isolates TextMeasurer identity, full TextStyle, density, font scale and layout direction; metrics are explicitly not raw font-table values; EditorTextRenderer/EditorSurfaceRenderer expose measure, clear and statistics APIs.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/FontMetricsCacheTest.kt` — capacity, clear lifecycle and metric geometry validation.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/FontMetricsCacheComposeTest.kt` — Compose-backed line-box measurement, cache-hit reuse, density/layout-direction key isolation and bounded LRU eviction. Execution on an Android test device is pending.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/GraphemeLayoutIndex.kt` — bounded, window-scoped UTF-16 grapheme boundary index using the platform character BreakIterator; global offsets use Long and no document-wide text is retained. Unicode boundary behavior follows the runtime Unicode data version.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/GraphemeLayoutIndexTest.kt` — combining sequences, surrogate-pair navigation, Long global offsets, empty windows and window-budget rejection.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/BidiResolver.kt` — extracts logical and visual BiDi run geometry from the exact Compose `TextLayoutResult`; uses scalar-safe UTF-16 boundaries and absolute Long window offsets; Compose remains the single authority for BiDi and contextual shaping.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/GlyphRunShaper.kt` — shapes one bounded visible line segment with one `TextMeasurer` paragraph call, then delegates directional run geometry to `BidiResolver`; never independently measures fragments, preserving Arabic contextual shaping and ligatures.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TabStopCalculator.kt` — computes strictly-forward tab stops in logical display columns and aligns pixel positions to the line origin using the active measured space advance; does not guess grapheme/East-Asian widths.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TabExpansionMap.kt` — bounded reversible UTF-16 mapping between a source shaping window and its tab-expanded text; requires an explicit positive expansion for every tab, preserves source/expanded boundaries, and maps synthetic-space caret positions using BEFORE/AFTER affinity. `TextLayoutEngine` consumes it in both no-wrap and soft-wrapped segment paths; wrapped rows/carets/BiDi ranges map back to source offsets and tabs remain atomic across row boundaries. Mid-line viewport display-column reconstruction is currently bounded to a 1 MiB prefix; a persistent sparse display-column index is still NEW.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/TabExpansionMapTest.kt` — multiple/consecutive tabs, source/expanded offset round trips, synthetic-space affinity, supplementary Unicode offsets, invalid expansion entries and aggregate window budget.

- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/TabStopCalculatorTest.kt` — default/custom stops, exact-stop advance, line-origin alignment, hit-test approximation and overflow/inconsistent geometry rejection.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/WrappedFragmentSeamResolver.kt` — assigns only complete Compose-wrapped rows to bounded segment cores; defers a context-tail row that may be clipped and resumes the next segment from the last emitted visual-row boundary, preventing artificial wrap seams and context-row duplication.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/WrappedFragmentSeamResolverTest.kt` — core-crossing rows, deferred context tail, terminal-row ownership and discontinuity rejection.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LineWrapEngine.kt` — converts one exact Compose `TextLayoutResult` into contiguous absolute-Long UTF-16 visual-line ranges and baseline/vertical geometry; rejects paragraph separators, stale text, split-surrogate windows and visual-line budget overflow.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/LineWrapEngineComposeTest.kt` — real Compose soft-wrap range coverage, empty-line behavior, text identity, paragraph separation and visual-line budget.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LongLineLayoutSegmenter.kt` — partitions one bounded source window into contiguous non-overlapping grapheme-safe core ranges with bounded overlapping context and exposes its configured budgets so tab-dense no-wrap windows can reduce source segment size before reversible expansion; accepts absolute Long offsets, caps the source window at 1 Mi UTF-16 units and each shaping context at the GlyphRunShaper 16 Ki budget; no document-wide read or Piece Tree duplication.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/NoWrapFragmentPositioner.kt` — joins no-wrap long-line segment geometry using measured core-start/core-end positions from each Compose paragraph; excludes overlapping context from accumulated advance, supports signed RTL progression and normalizes the final line extent.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/NoWrapFragmentPositionerTest.kt` — verifies LTR/RTL fragment seams, overlap exclusion, non-uniform measured advances and non-finite geometry rejection.

- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/VisualLineIndex.kt` — immutable viewport-snapshot index mapping visible logical lines to consecutive visual-row ranges and fragment indices; supports partially visible wrapped lines and fold-created logical-line gaps; preserves document version and caps the viewport index at 8,192 rows.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/VisualLineIndexTest.kt` — wrapped-line mapping, partial first fragment, folded-line gaps, empty snapshots, defensive copy/version retention, ordering/fragment validation and row-budget rejection.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutSnapshotCache.kt` — document-scoped LRU for immutable viewport layout snapshots; key includes document version, exact canonical byte range and all layout constraints; defensive copies nested visual-line/run lists; bounds entry count and aggregate visual rows; exposes hit/miss/eviction/invalidation statistics and range/version invalidation; pathological invalidation batches above 4,096 ranges fall back to clearing the bounded cache. It never retains document snapshots or source text.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutSnapshotCacheTest.kt` — exact-key isolation, defensive-copy behavior, entry/row-budget LRU eviction, half-open range invalidation, insertion-boundary invalidation and version retention.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutInvalidationPlanner.kt` — computes conservative viewport relayout ranges from post-commit UTF-8 byte ranges; changes before/inside/at the viewport end invalidate affected geometry, strictly later changes permit geometry reuse after version rebinding, and unknown/mismatched version data forces full viewport invalidation; edit batches above 4,096 ranges are bounded by a full-viewport fallback, and version regression is rejected.
- EXISTING / PARTIAL INTEGRATION: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TextLayoutEngine.kt` — implements the `EditorLayoutEngine` contract with Compose `TextMeasurer`; traverses logical lines from one immutable `DocumentSnapshot`, reads only bounded canonical UTF-8 viewport slices, maps line-local UTF-16 shaping ranges back through snapshot `offsetAt`, segments long lines, shapes bounded contexts, maps soft-wrap rows and BiDi runs, and caches text-free version/range/constraint snapshots. Limits one logical-line read to 1 MiB, aggregate viewport reads to 4 MiB, output to 8,192 rows and caret stops to 65,536 per viewport; does not own Piece Tree state or close the caller's snapshot. Current limitations: edit-range invalidation remains a separate planner and is not wired to the viewport/session coordinator; wrapped long-line segments resume from complete Compose visual-row boundaries but dedicated seam stress coverage remains pending; viewport windows beginning mid-logical-line still require stable preceding shaping/wrap context; tab display-column reconstruction for prefixes larger than 1 MiB requires a persistent sparse display-column index. No-wrap segments now share one vertical line box and are joined by measured core-boundary positions; hit testing resolves all fragments in that shared visual-row group.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/TextLayoutEngineComposeTest.kt` — exercises multi-line byte-range mapping, Compose soft wrapping and long-line segmentation using a bounded DocumentSnapshot fixture. Source presence is not execution evidence.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TextHitTester.kt` — resolves pointer coordinates against visual-row caret stops; binary-searches the vertical interval and searches every fragment sharing the same visual-row box, selecting the nearest Compose-measured grapheme-boundary x position while preserving BEFORE/AFTER affinity at BiDi boundaries. It does not estimate glyph widths or read document text.
- API CONTRACT: `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/layout/EditorLayoutContracts.kt` — `EditorLayoutSnapshot.documentId` binds immutable viewport geometry to its originating document; `TextCaretStopLayout` and `VisualLineLayout.caretStops` carry canonical byte-offset caret geometry.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/TextHitTesterTest.kt` — nearest-stop/affinity, visual-row selection, invalid coordinates, BiDi dual positions and empty geometry.
- CACHE: `LayoutSnapshotCache` defensively copies caret-stop collections together with runs and rows.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutInvalidationPlannerTest.kt` — initial/unchanged layout, constraint changes, edits before/inside/after viewport, viewport-end insertion and inconsistent/missing change-range handling.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/LongLineLayoutSegmenterTest.kt` — exact core coverage, context overlap, combining/surrogate boundaries, bounded slice extraction, empty windows and pathological cluster rejection.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/GlyphRunShaperComposeTest.kt` — mixed LTR/RTL run extraction, absolute offsets, paragraph-cache reuse and rejection of paragraph separators, oversized segments and windows split inside surrogate pairs. Device execution remains pending.
Viewport / host coordination [NEW]: EditorViewportState, VisibleRangeCalculator, ScrollAnchor, ViewportScrollController, ViewportPrefetchPlanner, StickyScrollModel, ViewportStateRestorer and a viewport/session coordinator for invalidation, layout request cancellation, frame generation and publication. Reuse existing `EditorMinimapViewportMapper`; do not create a duplicate `MinimapViewportMapper`.
Rendering — production source on main (SOURCE / TEST SOURCE; runtime verification pending):
- SOURCE BASIS: `docs/Development-Plan/editor/core/piecetable/src/main/java/x/github/module/piecetable/pieceTreeTextBufferBuilder.kt` documents the upstream builder's bounded 64 KiB chunking and carry of trailing CR / high-surrogate code units across input chunk boundaries. `editor-core/document-engine/.../PieceTreeDocumentSnapshot.kt` exposes the production `DocumentSnapshot.readBounded` UTF-8-byte-range contract over immutable Piece Tree snapshots. Renderer layout must consume these bounded snapshot windows; it must not clone Piece Tree or materialize full-document strings.
- BUILD CONFIG: `editor-core/editor-presentation/build.gradle.kts` — enables the Kotlin Compose compiler plugin and Android Compose test runner; declares `ui-test-junit4`/manifest test dependencies. `.github/workflows/editor-core-validation.yml` compiles `:editor-core:editor-presentation:compileDebugAndroidTestKotlin`; no device execution is implied.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawModel.kt` — immutable, version-bound visible frame; bounded visible line/run/marker/selection/caret/decoration payload, including 64K frame text runs, 16K gutter markers and 2 Mi UTF-16 text payload; defensive collection snapshots; document range and viewport geometry; rejects stale decoration versions.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssembler.kt` — assembles a draw frame from a version-matched `DocumentSnapshot` and `EditorLayoutSnapshot`; reads each visible visual-line range once, caps each line at 64 KiB and the frame at 4 MiB, maps run byte ranges through scalar-safe UTF-8 boundary indexes, rejects stale/incomplete/mismatched windows and never closes the caller's snapshot. It also requires exact `DocumentId` equality for layout and overlay snapshots, so equal numeric versions from different documents cannot be mixed; production `TextLayoutEngine` binds both normal and empty snapshots to the originating document.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderSurface.kt` — native Compose Canvas entry points for the main editor surface and separately optional minimap; remembers TextMeasurer/renderers and clears bounded text/font caches on surface disposal; no document I/O in draw.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssemblerTest.kt` — one read per visual line, Unicode supplementary scalar slicing, style resolution, overlay versioning, stale snapshot, same-version cross-document layout/overlay rejection, incomplete read, scalar-interior rejection, empty-line ownership and line-window budget.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderSurfaceComposeTest.kt` — verifies document/gutter background layers through a real Compose Canvas capture; source presence is not device execution evidence.
- NEW / PR #633 (not yet in main): `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssembler.kt` — production bridge from a document-identity- and version-matched `EditorLayoutSnapshot` and caller-owned immutable `DocumentSnapshot` to `EditorDrawFrame`; reads only measured visible glyph ranges through `readBounded`, validates UTF-8 byte/UTF-16 line ownership, enforces per-run/aggregate payload budgets, translates text x coordinates by gutter width, assigns logical line labels/markers and carries pre-resolved overlay geometry. It does not own/close snapshots or materialize full-document text; every glyph range is checked against its owning visual row, and gutter line labels/markers are emitted only on the first visible fragment of each logical line.
- TEST SOURCE / PR #633 (not yet in main): `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssemblerTest.kt` — exact-range reads, multi-line gutter mapping, generation propagation, RTL visual bounds, cross-document/stale-version rejection, oversized-run rejection, incomplete-read rejection and visual-row range ownership rejection. Exact-head execution remains pending.
- REFACTOR / PR #633: `EditorDrawTextRun` now carries an explicit LTR/RTL direction inferred from measured logical run edge order; `EditorTextRenderer` passes that direction to Compose `TextStyle`, preserving isolated RTL run shaping. The complete `TextStyle` remains part of the renderer layout-cache key. PR #633 adds the explicit direction field and Compose direction mapping.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextRenderer.kt` — Compose TextMeasurer glyph rendering and deterministic surface compositor. Layer order: document background → selection/decor backgrounds → indent guides → gutter → glyphs → whitespace marks → decoration foreground → inline widgets → carets → error stripe. Minimap remains a separately composed optional surface.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCache.kt` — renderer-local Compose `TextLayoutResult` LRU; key is TextMeasurer identity + visible run text + full TextStyle + width constraint; bounded to 2,048 entries / 512 Ki UTF-16 units; exposes hit/miss/eviction statistics and explicit clear.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorGutterRenderer.kt` — line numbers and breakpoint/execution/diagnostic/warning/bookmark marker rendering.
- REFACTOR / PR #633: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawScheduler.kt` — thread-safe dirty-region coalescing, bounded rectangle count, full-frame escalation, generation and cancellation. Failed frame-dispatch callbacks now retry the newest coalesced generation when a concurrent invalidation arrived, preventing pending work from remaining marked scheduled without a delivered request; persistent dispatcher failure is propagated and leaves the dirty state available for a later invalidation.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameGenerationGate.kt` — synchronized monotonic frame-generation acceptance; rejects duplicate/out-of-order frame publication, retains only the last accepted generation and resets explicitly on editor-session replacement. Producer generation assignment remains a host responsibility; the gate does not compare document versions.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameGenerationGateTest.kt` — JVM coverage for first/increasing frame acceptance, duplicate/stale rejection, reset/session sequence restart and concurrent duplicate publication (exact-head execution remains unverified).
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionRenderer.kt` — selection backgrounds and BAR/BLOCK/UNDERLINE caret painting; blink timing/visibility remains editor-runtime owned.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDecorationRenderer.kt` — background, solid/wavy/dotted underline and outline decoration painting; bounded path/dot work; layout supplies wrapped visual fragments.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRendererCoreTest.kt` — immutable frame snapshots, aggregate payload budgets, stale decoration/widget rejection, caret/whitespace viewport bounds, error-stripe ordering, invalidation coalescing/overflow/cancel.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCacheTest.kt` — cache budget defaults, invalid capacity rejection and safe pre-measurement clear; runtime measurement/eviction behavior still requires Compose-backed test coverage.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCacheComposeTest.kt` — real `rememberTextMeasurer()` paragraph measurement, exact-key reuse, TextStyle/width key isolation, entry/text-unit eviction and oversized-run non-retention. Execution on an Android test device is pending.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorWhitespaceRenderer.kt` — draws layout-resolved space/tab/line-break marks and indentation guides; no source scanning or tab-stop inference.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorErrorStripeRenderer.kt` — paints a bounded, pre-aggregated normalized overview track; document-to-track mapping and marker aggregation belong to viewport/model.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorInlineWidgetRenderer.kt` — paints layout-reserved Inlay Hint/Code Lens/parameter/inline-completion labels with bounded text payload; activation/hit testing/accessibility stay outside renderer.
- EXISTING: `EditorDrawModel.kt` also defines version-bound inline widget geometry, whitespace marks, indentation guides and bounded error-stripe markers; frame budgets are validated at construction.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapModel.kt` — immutable, version-bound overview sample model; bounded to 8K line buckets / 32K horizontal segments, ordered non-overlapping ranges, no document text ownership.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapViewportMapper.kt` — Double-intermediate logical-line ↔ minimap-track mapping for large line counts; minimum thumb sizing and end-of-document clamping.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapRenderer.kt` — draws pre-sampled buckets and viewport thumb with bounded work; no full-document scanning/layout. Minimap is composed as a separate optional surface, not unconditionally inside the text surface.
- TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRendererCoreTest.kt` — also covers minimap sample ordering/immutability, overlap rejection, large-document mapping and viewport clamping.
Folding: FoldingProviderRegistry, FoldingSnapshotMerger, FoldingRegionTree, FoldingRegionNormalizer, FoldingStateReconciler, FoldingEditRebaser, FoldingVisibilityIndex, FoldingCommandController, FoldingPersistenceAdapter.
Decoration: DecorationStore, DecorationRangeTransformer, DecorationMerger, VisibleDecorationQuery, DecorationInvalidationCoordinator; data contracts stay editor-api.
UX: EditorStickyLinesController, EditorBreadcrumbModel, EditorErrorStripeModel, EditorAccessibilitySemantics, EditorParameterHintRenderer, EditorInlineCompletionRenderer, EditorCodeVisionRenderer.
Tests: layout/BiDi/ZWJ/grapheme, soft-wrap navigation, long-line bounded memory, screenshot/instrumented, fold merge/nesting/crossing/rebase, decoration priority/stale invalidation, accessibility.



#### A6.1 Git Tree inventory — main baseline (2026-12-13)

The following lists are generated from the recursive Git Tree for main `2e862a70d85742c2a35b1fba9ff7daac42d0b08e`; they are not inferred from documentation. They supersede any earlier counts in this file.

#### Production Kotlin source (28)

- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/BidiResolver.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/GlyphRunShaper.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/GraphemeLayoutIndex.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutInvalidationPlanner.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutSnapshotCache.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LineWrapEngine.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/LongLineLayoutSegmenter.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/NoWrapFragmentPositioner.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TabExpansionMap.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TabStopCalculator.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TextHitTester.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/TextLayoutEngine.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/VisualLineIndex.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/WrappedFragmentSeamResolver.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDecorationRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawModel.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawScheduler.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorErrorStripeRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorGutterRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorInlineWidgetRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapModel.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapViewportMapper.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCache.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorWhitespaceRenderer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/FontMetricsCache.kt`

#### JVM test source (13)

- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/GraphemeLayoutIndexTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutInvalidationPlannerTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/LayoutSnapshotCacheTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/LongLineLayoutSegmenterTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/NoWrapFragmentPositionerTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/TabExpansionMapTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/TabStopCalculatorTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/TextHitTesterTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/VisualLineIndexTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/WrappedFragmentSeamResolverTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRendererCoreTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCacheTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/FontMetricsCacheTest.kt`

#### Android instrumentation source (6)

- `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/GlyphRunShaperComposeTest.kt`
- `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/LineWrapEngineComposeTest.kt`
- `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/MeasuredDisplayColumnResolverComposeTest.kt`
- `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/layout/TextLayoutEngineComposeTest.kt`
- `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCacheComposeTest.kt`
- `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/FontMetricsCacheComposeTest.kt`

#### A6.2 PR #633 pending-main source

PR #633 branch `feat/editor-renderer-production` adds six production files and six JVM test files beyond the main baseline (HEAD changes as commits land):
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssembler.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameGenerationGate.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapSampleProducer.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorViewportFrameCoordinator.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorFrameBudget.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRowCache.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssemblerTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameGenerationGateTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorMinimapSampleProducerTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorViewportFrameCoordinatorTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorFrameBudgetTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRowCacheTest.kt`

PR #633 also modifies `EditorLayoutContracts.kt`, `TextLayoutEngine.kt`, `EditorDrawModel.kt`, `EditorTextRenderer.kt`, `EditorDrawScheduler.kt`, `EditorMinimapModel.kt`, `EditorRendererCoreTest.kt` and both editor development documents. These changes are not main until the PR is merged.

#### A6.3 Explicit implementation gaps — source not present in main Git Tree

The following are planned production components, not implemented files. Do not mark them EXISTING or create placeholder classes.

**Viewport / host coordination (NEW):**
- API CONTRACT / EXISTING: `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/model/EditorTypes.kt` already defines `EditorViewportState`; do not create a duplicate presentation type.
- `VisibleRangeCalculator.kt`
- `ScrollAnchor.kt`
- `ViewportScrollController.kt`
- `ViewportPrefetchPlanner.kt`
- `StickyScrollModel.kt`
- `ViewportStateRestorer.kt`
- A concrete viewport/session coordinator that invokes `LayoutInvalidationPlanner`, manages viewport layout requests/cancellation, assigns monotonically increasing frame generations, calls `EditorDrawFrameAssembler`, and publishes only through `EditorDrawFrameGenerationGate` (integration owner/file name to be finalized against existing runtime contracts before creation).

**Folding (NEW):**
- `FoldingProviderRegistry.kt`
- `FoldingSnapshotMerger.kt`
- `FoldingRegionTree.kt`
- `FoldingRegionNormalizer.kt`
- `FoldingStateReconciler.kt`
- `FoldingEditRebaser.kt`
- `FoldingVisibilityIndex.kt`
- `FoldingCommandController.kt`
- `FoldingPersistenceAdapter.kt`

**Decoration data/query/invalidation pipeline (NEW; paint primitive already exists):**
- `DecorationStore.kt`
- `DecorationRangeTransformer.kt`
- `DecorationMerger.kt`
- `VisibleDecorationQuery.kt`
- `DecorationInvalidationCoordinator.kt`

**Presentation UX models/controllers (NEW):**
- `EditorStickyLinesController.kt`
- `EditorBreadcrumbModel.kt`
- `EditorErrorStripeModel.kt`
- `EditorAccessibilitySemantics.kt`
- `EditorParameterHintRenderer.kt`
- `EditorInlineCompletionRenderer.kt`
- `EditorCodeVisionRenderer.kt`

**Minimap sampling production (PR #633 / pending merge):** `EditorMinimapSampleProducer.kt` consumes an immutable `DocumentSnapshot`, samples at most 2,048 evenly distributed logical-line buckets by default, reads at most 256 UTF-8 bytes per sample and 2 MiB aggregate by default, caps aggregate color segments at 32,768, passes truncation state to an injected syntax-aware classifier, and emits the existing `EditorMinimapModel` bound to both DocumentId and DocumentVersion. It does not own/close the snapshot or scan every document line. `EditorMinimapSampleProducerTest.kt` covers even sampling, empty/trailing-empty lines, aggregate/per-sample read budgets, truncation, document identity, per-sample classifier limits and aggregate segment overflow. Main still lacks this producer until PR #633 merges.

#### A6.4 Integration and verification gaps (not source-file completion)

- `TextLayoutEngine` is bounded and implemented, but not a full viewport/session rendering host. Mid-logical-line viewport starts still lack persistent preceding shaping/wrap context; tab display-column reconstruction is capped by the current bounded prefix and needs a sparse index for larger prefixes.
- `LayoutInvalidationPlanner` exists with JVM tests but is not wired to post-commit document change delivery and viewport coordination.
- `EditorDrawFrameAssembler` and `EditorDrawFrameGenerationGate` are PR #633 only; until merge, main has no production layout-to-frame bridge or publication fence.
- Selection/decor/widget/caret/whitespace geometry has renderers and frame contracts, but a production host that assembles those overlays from authoritative runtime/document state is not present.
- Wrapped long-line seams, tab-heavy/BiDi/Unicode/CRLF edge combinations, cancellation, viewport-start context, 100 MiB and multi-million-line stress remain to be verified.
- JVM/Compose instrumentation source presence is not test execution. Exact-head build, JVM tests, Android instrumentation, supported-device matrix and measured performance gates remain separate acceptance criteria.
### A7. editor-tools — scaffold; target NEW
Search: SearchQuery, SearchRequest, SearchMatch, DocumentSearchEngine, RegexSearchEngine, TrigramIndex, WorkspaceSearchCoordinator, FuzzyFileSearch, FuzzySymbolSearch, SearchReplacePlanner, SearchResultStore.
Diff: DiffRequest, DiffHunk, LineDiffEngine, PatienceDiffEngine, HistogramDiffEngine, IntralineDiffEngine, ThreeWayMergeEngine, DiffCoordinateMapper, MergeConflictResolver, DiffApplyCoordinator.
Tests: cross-page search, regex time/result budgets, 100 MiB scan, replace preview/optimistic version, diff mapping, three-way conflict, atomic apply.

### A8. editor-language — EXISTING symbol router; target NEW
Existing: `editor-core/editor-language/src/main/kotlin/com/zerostudio/idea/editor/analysis/symbol/DocumentSymbolResolverImpl.kt`.
Grammar: LanguageProfile, GrammarDescriptor, GrammarRegistry, LanguageFeatureResolver.
Tree-sitter: TreeSitterRuntime, TreeSitterParserPool, TreeSitterDocumentSession, TreeSitterIncrementalParser, TreeSitterTextProvider, TreeSitterQueryCompiler/Executor, TreeSitterSyntaxErrorMapper, TreeSitterNativeResourceRegistry.
ATS/TSH: TshLanguageProfileRegistry, TshHighlightProvider, TshTextAccessAdapter, TshRangeMapper, TshCaptureNormalizer, TshStyleResolver, TshIncrementalInvalidation, TshParserSessionOwner, TshProviderDiagnostics.
Index/analysis: WorkspaceSymbolIndex, DocumentDeclarationIndex, ReferenceIndex, ImportDependencyIndex, CallHierarchyIndex, TypeHierarchyIndex, ProjectAnalysisCoordinator, IncrementalIndexUpdater, IndexPersistenceAdapter, IndexGenerationValidator.
Local fold providers: AtsFoldingProvider, TreeSitterFoldingProvider, SymbolRangeFoldingProvider, RegionMarkerFoldingProvider, IndentationFoldingProvider, SyntaxFoldingRangeExtractor.
Tests: grammar lifecycle, incremental parse equivalence, query budget, native close/cancel races, index consistency, confidence/incomplete states, bounded large-doc access.

### A9. editor-lsp — EXISTING LSP4J foundation; target NEW/WIRE
Physical package root: `editor-core/editor-lsp/src/main/kotlin/com/zerostudio/idea/editor/lsp/`; exact file list in audit.
NEW/WIRE core: LspFeatureCoordinator, LspCapabilityResolver, LspRequestContext/Scheduler, LspResultVersionValidator, LspProviderRegistry, LspWorkspaceLifecycleCoordinator, LspRestartPolicy.
Feature providers: completion/resolve, hover, signature help, navigation, references, document/workspace symbols, code action, rename, formatting, semantic tokens, inlay hints, code lens, document links, diagnostics, WorkspaceEdit.
Folding: LspFoldingCapabilityResolver, LspFoldingRangeProvider, LspFoldingRangeMapper, LspFoldingRequestCoordinator, LspFoldingRefreshHandler, LspFoldingResultValidator.
Tests: static/dynamic capability, feature resolve, cancellation/timeouts, stale document/workspace generations, restart, diagnostics order, WorkspaceEdit transaction, folding line encoding/Unicode/partial results/refresh/multi-server.

### A10. editor-core — transitional Sora host; native Compose target
Existing:
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/compose/SoraCodeEditor.kt`
- `SoraCodeEditorState.kt`
- `EditorLineIndex.kt`
NEW/REFACTOR: EditorRuntime, EditorModuleGraph, EditorDocumentSessionFactory, EditorFeatureCoordinator, EditorWorkspaceBinding, EditorToolWindowBridge, EditorHostConfiguration, EditorRuntimeDiagnostics. Native Compose host composes runtime/presentation/input; must not wrap Sora AndroidView.
Tests: composition graph, document factory, provider health, lifecycle, shared document/multi-pane, transition-host removal.

### A11. sora-editor — transitional isolation
Current large upstream module inventory and provenance are in audit. No new Editor Core feature should be implemented in this fork to meet native Compose goals. Do not flatten whole document for large-file mode. Retire/remove only after native editor feature and regression gates pass and upstream/consumer dependencies reviewed.

## B. Cross-subsystem architecture contracts

- Document truth: document-engine; bounded page cache/lease: document-paging; streaming persistence/recovery: document-io.
- Global canonical offset: UTF-8 byte Long. Piece Tree UTF-16 offsets require explicit version-bound bridge. LSP Position uses negotiated encoding and existing mapper.
- Separate byte, UTF-16, code point, grapheme, logical line/column, visual row/column and pixel coordinate spaces.
- Every async result identifies documentId/documentVersion and applicable workspace/provider/session generation. Old semantic LSP result is not blindly rebased.
- Provider snapshots independently track source/providerId, generation, version, computed range, completeness/status. Merger cannot replace full result with partial provider output.
- Edit delta policy defines range affinity/stickiness/overlap invalidation. Deterministic close/cancel/lease lifecycle; no callbacks while document mutation lock held.
- EventFlow reports committed facts outside locks; StateFlow/snapshot remains current-state authority.
- No full-file String/CharArray/ByteArray in 100 MiB large-file path.

## C. IDEA / Android Studio public editor parity checklist

| Domain | Scope | Owner |
|---|---|---|
| Editor actions | smart Home/End, logical/visual movement, word/subword, multi-caret, column selection, virtual space, structural selection, recent locations | editor-runtime |
| Presentation | shaping/fallback/ligature/BiDi, soft wrap, long line, sticky lines, breadcrumb, gutter, error stripe, minimap | editor-presentation |
| Code intelligence | completion/resolve, hover/signature, definition/references/implementation, symbols/hierarchy, code actions, rename, formatting, semantic tokens, inlay hints, code lens | editor-lsp + language + runtime |
| Search/refactor | fuzzy file/symbol, regex/structural search, replace preview, diff/three-way merge, safe transaction preview | editor-tools + language/LSP |
| Project index | declaration/reference/import/dependency/call/type hierarchy, incremental workspace updates | editor-language + editor-lsp |
| IDE host | build/test/debug/profile/Git/terminal/tool windows and project system | ZeroStudio host; editor-core bridge |
| Quality | accessibility, keymap profiles, provider lifecycle, stale results, cancellation, concurrency, performance budget | owning modules |

## D. Test evidence map

Unit/property tests by module: document-engine (Piece Tree/coordinates/transaction/revision/lease); paging (state/cache/dedup/cross-page); IO (encoding/roundtrip/recovery/fault); runtime (IME/keyboard/selection/commands/events); presentation (layout/shaping/folding/decorations); tools (search/regex/diff/merge); language (grammar/incremental parse/index); LSP (capabilities/features/WorkspaceEdit/folding); core (composition/host wiring).

Device/instrumented: Android API/device RAM tiers, density/font scaling, IME and hardware keyboard. Data fixtures 1/10/100 MiB, millions of lines, very long single line, no newline, CRLF-heavy, Unicode/ZWJ/BiDi. Measure typing-to-frame, first visible frame, scroll, jump, incremental layout/parse, search/save, Java/native heap, PSS/RSS and per-cache budgets; report P50/P95/P99 with SHA/device/OS/run id. Add property/fuzz, concurrency, cancellation and fault-injection tests.

## E. Priority and exit evidence

| Priority | Work | Exit evidence |
|---|---|---|
| P0 | plans/maps/settings/dependency inventory consistent | current Git Tree + Gradle project inventory match |
| P1 | unique document owner/mutation gateway/snapshot leases | unit/property/concurrency tests; no bypass mutation |
| P1 | page cache/fragment lease consolidation | single cache owner; cross-page/budget/lease tests |
| P2 | streaming IO/external change/recovery | byte-preserving roundtrip and fault injection |
| P2 | runtime/session/command/IME/input | IME/device interaction and event lifecycle tests |
| P2 | native Compose presentation/folding/decorations | screenshot/instrumented/performance evidence; Sora host retired only after parity |
| P2 | language grammar/Tree-sitter/ATS/index | incremental parse/index consistency |
| P2 | LSP features/WorkspaceEdit/folding | LSP4J loopback + real server integration |
| P3 | search/diff/merge | cross-page budgets/mapping/transaction tests |
| P3 | host integration/accessibility/desktop editor interactions | capability matrix and device evidence |
| P4 | 100 MiB performance/reliability | defined device budgets + byte integrity all pass |

Supporting docs planned: EDITOR_ENGINE_MASTER_PLAN.md, EDITOR_SUBSYSTEM_CONSISTENCY_PROTOCOL.md, EDITOR_PERFORMANCE_BUDGET.md, EDITOR_INTEGRATION_TEST_MATRIX.md, and renderer/interaction/IME/document/decoration/folding ARCHITECTURE/DEVELOPMENT_PLAN/SOURCE_FILE_MAP/TEST_PLAN. Do not mark these as present unless Git Tree confirms.


#### A6.5 Viewport-to-frame coordinator — PR #633 follow-up (2026-12-13)

- NEW production source: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorViewportFrameCoordinator.kt`.
- The coordinator is the presentation owner for one viewport request transaction: it invokes `LayoutInvalidationPlanner`, reuses geometry only when the edit is proven to be strictly after the previous visible range and the requested range/constraints remain compatible, otherwise calls the existing `EditorLayoutEngine`; it then assembles the bounded draw payload and publishes only through `EditorDrawFrameGenerationGate`.
- A newer request cancels the previous request Job. Detach cancels in-flight work and resets the publication gate; frame generations remain monotonic across detach/reattach for the coordinator lifetime. Close is terminal.
- `EditorViewportFrameRequest` defensively snapshots all overlay and marker collections before any suspending work. The supplied `DocumentSnapshot` remains caller-owned and must remain open until `render` returns.
- NEW JVM test source: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorViewportFrameCoordinatorTest.kt`. Coverage includes initial layout/publication, safe post-viewport geometry reuse, in-viewport edit invalidation, constraint invalidation, superseding cancellation, detach/reset and foreign-document layout rejection.
- This is the first concrete viewport-to-frame coordinator, not completion of viewport/session integration. Scroll-anchor calculation, visible-range calculation, scroll-controller/prefetch, state restoration, document-change subscription wiring and Android device/performance validation remain open.


#### A6.6 Reusable source implementation traceability — `docs/Development-Plan/editor/core`

The checked-in reference sources are implementation references, not a second runtime module. Port their proven algorithms and state transitions into the active `:editor-core:editor-presentation` architecture; preserve their license headers and record any required attribution when code is actually ported.

| Reference source | Reusable production behavior | Required adaptation in editor-presentation |
|---|---|---|
| `core/editor/.../render/FrameBudget.kt` | Per-frame elapsed-time budget, guaranteed first unit of work, deferred-work signal | Integrate with `EditorDrawScheduler`; deferred work must re-arm a later frame and never replace already-visible styled text with a plain frame |
| `core/editor/.../render/RowCache.kt` | NEW/PLAIN/CURRENT/STALE_STYLES/STALE_TEXT state machine; distinguish record, urgent re-record and deferred restyle; reuse row recordings when rows shift | Use Long logical-line/version-aware identities and document edit transforms; retain bounded cache state only, not document snapshots or a duplicate text buffer |
| `core/editor/.../render/TextRenderer.kt` | One visible-row traversal; cached row replay versus direct draw fallback; keep expensive styling out of scroll hot path | Replace Android View/Canvas RenderNode ownership with supported Compose drawing/layer primitives and the existing TextMeasurer pipeline; retain bounded long-row fallback |
| `core/editor/.../render/StyledTextPainter.kt` | Split text by style boundaries and paint only the required styled runs; isolate mutable paint state | Resolve immutable Compose TextStyle/TextPaint payloads per run; no shared mutable Paint in concurrent layout/draw work |
| `core/editor/.../render/Gutter.kt`, `LineStyler.kt` | Gutter metrics and line-number rendering; readiness-aware styling | Keep gutter geometry in the same viewport/layout coordinate system; syntax readiness is version-bound and must not flicker |
| `core/editor/.../layout/LayoutCoordinator.kt` | Supersede obsolete background relayouts and publish a complete replacement layout atomically | Use coroutine cancellation, immutable snapshots and request/document generation fencing; do not block document edits behind a whole-document relayout lock |
| `core/editor/.../layout/TextLayout.kt`, `TextMetrics.kt`, `TabStops.kt`, `UnwrappedLayout.kt`, `WordwrapLayout.kt`, `FoldedLayout.kt` | Logical/visual row mapping, line metrics, tab stops, wrapping and folded-row semantics | Preserve the current UTF-8 Long public coordinate contract and reuse current `TextLayoutEngine` / `EditorLayoutSnapshot` rather than adding a second layout model |
| `core/piecetable/.../pieceTreeTextBuffer.kt`, `pieceTreeSnapshot.kt`, `pieceTreeTextBufferBuilder.kt`, `textSlice.kt` | Piece Tree balancing/edit/snapshot/slice-backed history implementation reference | Piece Tree remains owned by `document-engine`; presentation reads only `DocumentSnapshot` and must never fork or copy the Piece Tree |

The source map remains the current module/path authority. The reference tree is not included as a Gradle dependency and its Android View implementation is not copied wholesale into the Compose renderer.


#### A6.7 Frame-budgeted row-recording cache — PR #633 pending main

| Path | State | Production responsibility |
|---|---|---|
| `rendering/EditorFrameBudget.kt` | NEW / SOURCE | Monotonic nanosecond accounting for optional frame work; always admits the first work unit; exposes deferred-work state and requests a continuation frame without forcing a full viewport invalidation. |
| `rendering/EditorRowCache.kt` | NEW / SOURCE | Compose-backend-neutral recording-handle cache with NEW/PLAIN/CURRENT/STALE_STYLES/STALE_TEXT states, RECORD/RECORD_STYLED/RESTYLE/NONE actions, Long zero-based row identity, farthest-offscreen reuse, edit-row rebasing and a capacity-bounded spare pool with an explicit handle-release callback. |
| `rendering/EditorDrawScheduler.kt` | MODIFIED / SOURCE | Adds `requestDeferredFrame()`; continuation requests coalesce with pending invalidations and do not set `fullFrameDirty`. |
| `rendering/EditorFrameBudgetTest.kt` | TEST / SOURCE | First-work guarantee, deadline accounting, reset, saturation, invalid inputs and deferred scheduler coalescing. |
| `rendering/EditorRowCacheTest.kt` | TEST / SOURCE | State transitions, no-flicker style invalidation, urgent edit redraw, insertion/deletion row movement, offscreen reuse, owner isolation and viewport/capacity bounds. |

Reference provenance: the state/action semantics and row movement strategy are adapted from `docs/Development-Plan/editor/core/editor/src/main/java/x/github/module/editor/render/RowCache.kt`; time-budget behavior is adapted from the adjacent `FrameBudget.kt`. The port intentionally changes 1-based Int rows to zero-based Long rows and keeps recording handles abstract: it has no Android `RenderNode`, View, Canvas, text buffer or snapshot dependency.

Integration boundary: these files establish the budget and row-cache production primitives. `EditorSurfaceRenderer` does not yet own a recording backend or a visible-row recording traversal; that is the next renderer integration step. A host must call `EditorFrameBudget.scheduleDeferredFrame` after a frame that deferred optional work and must call `EditorRowCache.endFrame` only after the frame completes.
