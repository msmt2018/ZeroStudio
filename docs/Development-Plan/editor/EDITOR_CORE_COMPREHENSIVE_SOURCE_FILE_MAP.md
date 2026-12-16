> **LEGACY SOURCE MAP NOTICE — 2026-12-12**  
> 当前 main 已将原 27 个 Gradle project 收敛为 11 个模块。下方旧模块章节属于迁移前路径的历史来源地图，**不作为当前 project path 或实施入口**。文末新增「当前 11 模块权威地图」才是开发入口；当前实际文件计数、真实 main 路径和 exact-head CI 以 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 为准。

# ZeroStudio Editor Core 全面源码文件地图

> 更新：2026-12-12（main HEAD 审计修订）。审计基准：main 分支 Git Tree；本文件以实际生产/测试路径为准。
> 本地图同时记录真实存在文件和未来生产文件。文件名为规划项不代表源码已经创建。
> 状态标记：EXISTING=main 已存在；PR SOURCE=已在当前开发 PR 分支实现、尚未合并 main；PR TEST SOURCE=已在当前开发 PR 分支添加测试源码、执行状态另行标记；MOVE=计划迁移 owner；REFACTOR=计划拆分/替换；NEW=尚未实现；TEST=测试计划；RETIRED=退役。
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
`:editor-core:editor-presentation` 已包含 Compose 原生可见帧模型、文本与 Gutter 绘制、选择/多光标、装饰、空白符、行内 Widget、Error Stripe、Minimap、文本测量缓存和脏区帧调度。该模块不是独立的 `:editor-renderer` Gradle project；渲染职责统一归属 editor-presentation。

### 已有生产源码
- `EditorDrawModel.kt`：有界、不可变、同时绑定 DocumentId 与 DocumentVersion 的可见帧模型；禁止全文件文本载荷。
- `EditorTextRenderer.kt`：Compose TextMeasurer 字形绘制与确定性 Surface 合成。
- `EditorGutterRenderer.kt`、`EditorSelectionRenderer.kt`、`EditorDecorationRenderer.kt`、`EditorWhitespaceRenderer.kt`、`EditorInlineWidgetRenderer.kt`、`EditorErrorStripeRenderer.kt`：各自消费布局已解析的可见几何，不负责文本坐标换算。
- `EditorMinimapModel.kt`、`EditorMinimapRenderer.kt`、`EditorMinimapViewportMapper.kt`、`EditorMinimapSampleCache.kt`：仅使用有界预采样，不扫描/布局整个文档。
- `EditorTextLayoutCache.kt`、`FontMetricsCache.kt`：有界 Compose 测量缓存。
- `EditorDrawScheduler.kt`：脏区合并、矩形上限、整帧升级、generation 与取消。

### 本轮新增生产源码
- `EditorFrameWorkBudget.kt`：可延后绘制工作的帧时间预算；第一项延后工作保证推进，超预算后返回明确的延后信号。
- `EditorRenderFrameStore.kt`：单编辑器会话的最新帧存储；帧自身携带 DocumentId，并与活动会话 DocumentId、会话代次、文档版本和帧 generation 一并校验，拒绝跨文档及陈旧异步结果。
- `EditorRenderFramePipeline.kt`：将脏区调度、帧预算和最新帧发布串成真实渲染帧协调流程，校验帧 generation 并为延后工作请求下一帧。

### 测试与验证
- JVM 测试：EditorRendererCoreTest、EditorTextLayoutCacheTest、EditorFrameWorkBudgetTest、EditorRenderFrameStoreTest。
- Compose instrumentation 源码覆盖实际 TextMeasurer/布局行为；设备执行仍须以精确提交 SHA 的 CI/测试报告为准。
- 当前新增测试仅标记 TEST SOURCE；没有真实 Gradle 执行结果前，不得标记 BUILD、UNIT_TEST、DEVICE 或 PERF。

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

Verified current event sources: `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/` — `EditorDomainEvent.kt`, `EditorEventBus.kt`, `EditorEventHub.kt`, `EditorTextEvent.kt`, `EditorFileEvent.kt`, `AndroidEditorLifecycleEvents.kt`, `EditorDocumentEventBinding.kt`, and `EditorEventSubscriptions.kt`.
- `EditorEventSubscriptions.kt` [SOURCE] adds typed cold Flow views for committed text transactions, coarse document changes, workspace/file resource events and Android host lifecycle events. It also adds managed text/file/host subscriptions that preserve original `EventMetadata` and use the existing hub subscription registry. The API now also exposes envelope-preserving cold streams for text, document, file and host facts, plus document-scoped session lifecycle streams and managed document/session subscriptions.
- `EditorEventSubscriptionsTest.kt` [TEST SOURCE] verifies typed payload filtering, document/workspace/host routing and independent workspace/file scopes.
- Typed subscription APIs do not imply producer readiness: rich text transaction receipts and provider/watch file producers remain pending until authoritative source facts exist. No event payload contains document text, file bytes, Android Context or UI objects.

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
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawModel.kt` — immutable, DocumentId- and DocumentVersion-bound visible frame; bounded visible line/run/marker/selection/caret/decoration payload, including 64K frame text runs, 16K gutter markers and 2 Mi UTF-16 text payload; defensive collection snapshots; document range and viewport geometry; rejects stale decoration versions.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextRenderer.kt` — Compose TextMeasurer glyph rendering and deterministic surface compositor. Layer order: document background → selection/decor backgrounds → indent guides → gutter → glyphs → whitespace marks → decoration foreground → inline widgets → carets → error stripe. Minimap remains a separately composed optional surface.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorTextLayoutCache.kt` — renderer-local Compose `TextLayoutResult` LRU; key is TextMeasurer identity + visible run text + full TextStyle + width constraint; bounded to 2,048 entries / 512 Ki UTF-16 units; exposes hit/miss/eviction statistics and explicit clear.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorGutterRenderer.kt` — line numbers and breakpoint/execution/diagnostic/warning/bookmark marker rendering.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawScheduler.kt` — thread-safe dirty-region coalescing, bounded rectangle count, full-frame escalation, generation and cancellation.

- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorFrameWorkBudget.kt` — frame-thread-confined monotonic time budget; mandatory work is never skipped, first frame work guarantees progress, and exhausted budget reports deferred work without owning scheduling.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFrameStore.kt` — retains one immutable frame per exact render-session token; rejects frame/session DocumentId mismatch, stale session, regressing document version and non-increasing same-version frame generation; clears on replacement/detach.
- EXISTING: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFramePipeline.kt` — coordinates scheduler invalidation, bounded frame building, budget completion and frame publication; verifies the consumed invalidation generation, serializes session invalidation/detach and schedules continuation when work is deferred.

- PR SOURCE: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssembler.kt` — converts one version-matched `EditorLayoutSnapshot` plus the same leased `DocumentSnapshot` into the immutable `EditorDrawFrame`; reads only individual visible `TextRunLayout.range` windows through `readBounded`, enforces per-run/aggregate UTF-8 source budgets, resolves style IDs and visible gutter markers, and fails closed on stale versions or incomplete reads. It does not read Piece Tree internals or retain a document-wide string.
- PR SOURCE: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorLayoutGeometryMapper.kt` — resolves selection rectangles and caret geometry only from exact measured grapheme-safe `TextCaretStopLayout` offsets; request DocumentVersion must equal the layout version; preserves BiDi affinity, clips geometry to the text viewport, and supports multi-row wrapped selections without width estimation.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorLayoutGeometryMapperTest.kt` — wrapped multi-row selections, gutter clipping, BiDi affinity, measured caret geometry and rejection of endpoints without exact grapheme stops.
- PR SOURCE: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionAnchorGeometryMapper.kt` — derives a root-local bounding rectangle from exact document-ID/version-matched selection fragments and viewport origin; returns null for collapsed or unmeasurable selections.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionAnchorGeometryMapperTest.kt` — wrapped multi-row union, root-origin translation, collapsed/unmeasured selection and stale document-version rejection.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDrawFrameAssemblerTest.kt` — visible-range-only reads, style/gutter mapping, version mismatch rejection, incomplete read rejection and actual per-run source byte budget.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorFrameWorkBudgetTest.kt` — fake-clock mandatory/deferred work, progress guarantee, frame reset and exception accounting.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFrameStoreTest.kt` — attachment identity, mismatched frame DocumentId rejection, stale producer rejection, version/generation ordering and detach.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFramePipelineTest.kt` — first frame, publication generation, deferred rescheduling, document switch during frame building, stale-session rejection and preservation of the new session's pending invalidation.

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
Folding production sources:
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/folding/FoldingProviderRegistry.kt` [SOURCE] — thread-safe provider registration, stable priority ordering, immutable registry snapshots and idempotent token-fenced registration handles. Provider execution and coroutine ownership remain with the host.
- `.../FoldingRegionNormalizer.kt` [SOURCE] — bounded canonical ordering, duplicate ID/range rejection, crossing-range rejection, explicit parent validation and nearest-geometric-parent normalization over UTF-8 half-open ranges.
- `.../FoldingRegionTree.kt` [SOURCE] — immutable nested interval tree, iterative construction safe for deep nesting, binary-search point lookup, containing path and ancestor queries; version/document pinned.
- `.../FoldingSnapshotMerger.kt` [SOURCE] — exact document/version/scope validation, provider ID namespacing, deterministic priority resolution for duplicate ranges, bounded merge input and fail-closed crossing-range validation.
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/folding/FoldingPipelineTest.kt` [TEST SOURCE] — provider lifecycle/order, stale handle safety, normalization, deep nesting, half-open interval lookup, duplicate-range priority and cross-provider conflict validation.
Folding state/rebase/visibility/command/persistence owners are implemented on the active PR branch. Remaining integration owners: fold-placeholder draw-frame/gutter/selection/accessibility wiring, provider invalidation and syntax/LSP provider adapters.
Decoration: DecorationStore [PR SOURCE], DecorationRangeTransformer [PR SOURCE], DecorationMerger [PR SOURCE], VisibleDecorationQuery [PR SOURCE], DecorationInvalidationCoordinator [PR SOURCE]; data contracts stay editor-api.
Decoration production sources:
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/DecorationStore.kt` [SOURCE] — document/version-fenced provider snapshots; source-local generation ordering; complete full-document replacement; complete range-scoped replacement preserving entries outside the computed range; immutable snapshots; source and aggregate capacity limits.
- `.../DecorationRangeTransformer.kt` [PR SOURCE] — explicit old/new canonical UTF-8 range mapping; Long-safe shifts; invalidation for edits touching decorated text; stable insertion affinity at decoration boundaries. Does not infer edit deltas from post-commit changed ranges.
- `.../DecorationMerger.kt` [PR SOURCE] — deterministic priority/range ordering with provider-ID namespaces and half-open range coalescing.
- `.../VisibleDecorationQuery.kt` [PR SOURCE] — bounded half-open viewport range selection using the immutable snapshot's start-sorted entries and prefix-maximum-end candidate index; no pixel mapping or text reads.
- `.../DecorationInvalidationCoordinator.kt` [PR SOURCE] — applies contiguous committed edit mappings, rebases unaffected annotations, returns dirty UTF-8 ranges and provider refresh requirements.
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDecorationFrameAssembler.kt` [PR SOURCE] — consumes a version-matched `DecorationStoreSnapshot`, performs a bounded visible-range query, resolves provider style through an injected policy and maps decoration ranges only through exact layout caret stops into clipped wrapped-row fragments. It does not read document text or infer glyph widths.
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDecorationFrameAssemblerTest.kt` [PR TEST SOURCE] — wrapped multi-fragment geometry, viewport clipping, document/version fences, unsupported style filtering, exact caret-stop rejection and visible-range containment.
- `EditorDrawFrameAssembler.kt` [PR SOURCE / INTEGRATED] — accepts an optional version-matched decoration store snapshot and delegates paint geometry to `EditorDecorationFrameAssembler`; the resulting geometry is stored in the immutable `EditorDrawFrame` and consumed by the existing Compose surface compositor.
- `EditorDrawFrameAssemblerTest.kt` [PR TEST SOURCE] — verifies that provider decoration snapshots reach the immutable draw frame.
- PR TEST SOURCE: `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/DecorationPipelineTest.kt` — partial replacement, source/version/generation fences, incomplete-result retention, insertion affinity, edit rebase/invalidation, half-open viewport query, provider namespace, range coalescing and concurrent generation fencing.
UX: EditorStickyLinesController, EditorBreadcrumbModel, EditorErrorStripeModel, EditorAccessibilitySemantics, EditorParameterHintRenderer, EditorInlineCompletionRenderer, EditorCodeVisionRenderer.
Tests: layout/BiDi/ZWJ/grapheme, soft-wrap navigation, long-line bounded memory, screenshot/instrumented, fold merge/nesting/crossing/rebase, decoration priority/stale invalidation, accessibility.

#### Authoritative document-to-render invalidation binding — SOURCE / TEST SOURCE

- `EditorDocumentRenderBinding.kt` [SOURCE] subscribes to the public `EditorDocument.addChangeListener` contract and invalidates the exact attached `EditorRenderSession` only after committed document changes. It does not publish speculative edit requests or create another event bus.
- Listener registration is followed by a version baseline read. Notifications racing that read are coalesced by version and reconciled against the baseline, preventing a lost commit or duplicate initial invalidation.
- Document identity is checked before admission; duplicate/regressing versions are ignored. The binding owns only its listener subscription and must be closed before its render session is detached.
- Pixel dirty-rectangle mapping remains with the layout/viewport coordinator. This adapter deliberately requests a full-frame invalidation because UTF-8 document ranges are not pixel geometry.
- `EditorDocumentRenderBindingTest.kt` [TEST SOURCE] covers committed invalidation, duplicate/regressing notifications, registration/baseline race, foreign document identity and mismatched initial attachment.
- BUILD / UNIT_TEST remain pending exact-head CI; source presence is not a test pass.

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
- PR SOURCE: `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorFloatingSelectionToolbar.kt` — `EditorSelectionAnchorSnapshot`, revision-safe `EditorSelectionAnchorState`, and `EditorFloatingSelectionToolbar` binding the canonical selection ActionTree to `EditorActionSurfaceHost` / `ComposeActionHost`.
- PR TEST SOURCE: `editor-core/editor-core/src/test/kotlin/com/zerostudio/idea/editorcore/actions/EditorSelectionAnchorSnapshotTest.kt` — exact context/document/directional-selection fencing and stale anchor publication rejection.
NEW/REFACTOR: EditorRuntime, EditorModuleGraph, EditorDocumentSessionFactory, EditorFeatureCoordinator, EditorWorkspaceBinding, EditorToolWindowBridge, EditorHostConfiguration, EditorRuntimeDiagnostics. Native Compose host composes runtime/presentation/input; must not wrap Sora AndroidView. The live renderer must publish geometry through `EditorSelectionAnchorState`; the toolbar is not automatically mounted until the native Compose editor owner wires that publisher.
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


## 20. 2026-12-13 production increment — editor-domain events and renderer cache

### 20.1 Editor-domain event extensions (inside :editor-core:editor-runtime)

| File | Status | Responsibility / contract |
|---|---|---|
| `event/EditorTextEvent.kt` | NEW / SOURCE | `TransactionCommitted` carries transaction ID, document ID/version, sorted immutable canonical UTF-8 changed ranges, edit count, inserted/deleted byte counts and edit origin. It never embeds text. Empty ranges are legal only for full replacement; ranges must be ordered and non-overlapping. |
| `event/EditorFileEvent.kt` | NEW / SOURCE | `ResourceChanged` and `OperationCompleted` cover URI-backed file/provider changes and copy/move/delete/import/export outcomes. URIs must be absolute; affected URI lists are copied and capped; failure/cancel outcomes require a stable failure code. No file bytes, file descriptors or Android Context are retained. |
| `event/AndroidEditorLifecycleEvents.kt` | NEW / SOURCE | Android lifecycle event payload, synchronous `LifecycleEventObserver` → shared Flow Event `tryPublish` adapter with explicit admission-result callback, and `subscribeWhileStarted` helper that joins managed subscriptions on stop. Host identity is an opaque ID; Activity/Fragment/View/Context are never retained. |
| `event/EditorEventHub.kt` | EXISTING / MODIFIED | Adds isolated workspace, opaque file and host scopes; domain topic schema version advances to 2 for the added payload variants. No second event bus is introduced. |
| `editor-runtime/build.gradle.kts` | EXISTING / MODIFIED | Adds the catalogued `androidx.lifecycle.runtime.ktx` dependency for lifecycle-aware Android subscription integration. |

Tests:
- `event/EditorDomainEventContractTest.kt` [NEW / TEST SOURCE]: immutable/sorted text ranges, overlap rejection, URI validation, file-operation failure contracts and Android host lifecycle payload.
- Existing `event/EditorEventHubTest.kt` remains the core publisher/subscriber scope and lifecycle-independent contract suite.

**Integration boundary:** event payloads and Android subscription adapters now exist, but authoritative producers are not yet connected. The next producer work is to publish `EditorTextEvent.TransactionCommitted` only after successful document transaction commit and lock release; connect file-provider/watch events at the document-io/workspace boundary; and register/remove Android lifecycle observers at actual host attachment boundaries. A present event type is not proof of end-to-end event delivery.

### 20.2 Renderer increment (inside :editor-core:editor-presentation)

| File | Status | Responsibility / contract |
|---|---|---|
| `rendering/EditorMinimapSampleCache.kt` | NEW / SOURCE | Thread-safe, version-fenced LRU for pre-aggregated minimap samples. Default 2,048 samples; hard bound is configurable up to the existing model cap. Replaces overlapping sample ranges atomically, invalidates changed line ranges, clears on document-version transition and returns immutable model snapshots. It never reads text or scans document lines. |
| `rendering/EditorMinimapSampleCacheTest.kt` | NEW / TEST SOURCE | Covers version rejection, overlap replacement, bounded eviction, range invalidation and reset semantics. |

The cache is a renderer-side retention component, not a minimap sampler. Sample generation remains owned by document/layout indexes and must publish bounded `EditorMinimapSample` values; it must not flatten or traverse the full document. Existing `EditorMinimapModel` and `EditorMinimapRenderer` remain the source of sample geometry and Compose drawing.

- `rendering/EditorFrameWorkBudget.kt` | NEW / SOURCE | Frame-thread-confined nanosecond budget for deferrable renderer work. Guarantees the first unit of frame work makes progress, counts mandatory work, reports deferred work at frame completion and leaves scheduling to the host. Adapted from legacy editor-core FrameBudget semantics without Android Canvas or View dependencies.
- `rendering/EditorRenderFrameStore.kt` | NEW / SOURCE | One-frame bounded hand-off store per attached editor session. Fences stale asynchronous producers by the frame's DocumentId, active session DocumentId and session generation, rejects document-version regressions and non-increasing frame generations, and releases the retained immutable frame on document switch/detach.
- `rendering/EditorRenderFramePipeline.kt` | NEW / SOURCE | Coordinates EditorDrawScheduler invalidation consumption, frame-thread budget execution and EditorRenderFrameStore publication. Requires the produced frame generation to equal the consumed invalidation generation; requests another frame when deferrable work remains.
- TEST SOURCE: `rendering/EditorRenderFramePipelineTest.kt` | verifies initial frame request/publication, deferred-work rescheduling, stale-session rejection, detach and invalidation-generation consistency.
- TEST SOURCE: `rendering/EditorFrameWorkBudgetTest.kt` | deterministic fake-clock coverage for mandatory/deferred work, first-operation progress, frame reset and exceptional work accounting.
- TEST SOURCE: `rendering/EditorRenderFrameStoreTest.kt` | session replacement/detach races, stale producer rejection, monotonic document versions and frame-generation fencing.


### 20.3 Verification state

- SOURCE: added in this increment.
- TEST SOURCE: added in this increment.
- BUILD / UNIT_TEST / ANDROID_INSTRUMENTED / DEVICE / PERF: NOT VERIFIED in this increment.
- Flow Event Core currently has a separately documented compile blocker on main; editor-domain integration verification must not be marked green until that blocker is repaired and exact-head validation completes.


### 20.4 Post-commit document event producer

| File | Status | Responsibility / contract |
|---|---|---|
| `event/EditorDocumentEventBinding.kt` | NEW / SOURCE | Attaches to the public `EditorDocument.addChangeListener` contract and publishes `EditorDomainEvent.DocumentChanged` through the shared editor topic. The document contract guarantees post-commit, outside-lock listener delivery. The binding carries only document ID/version/changed ranges, surfaces `DeliveryResult` and callback failures, and has idempotent subscription teardown. |
| `event/EditorDocumentEventBindingTest.kt` | NEW / TEST SOURCE | Uses the production PieceTree document owner to assert a successful mutation emits the committed version/range and an accepted Flow Event admission. |

This wires the coarse post-commit document-change fact. It does **not** yet publish the richer `EditorTextEvent.TransactionCommitted` because the current `EditResult` contract does not expose transaction ID, byte deltas or the original edit origin. Do not synthesize those values. Failed/conflicted transactions do not reach the document change listener and therefore publish no change event.


### 20.5 Invariant hardening

- `EditorDomainEvent.DocumentChanged` now defensively snapshots and sorts changed ranges and rejects overlaps, preventing a mutable producer list from changing an already-published event.
- `EditorMinimapSampleCache.reset` now rejects document-version regression and rejects two different line extents for one version. Its tests cover both cases.



### 20.6 Scoped file-event publication gateway

| File | Status | Responsibility / contract |
|---|---|---|
| `event/EditorFileEventPublisher.kt` | NEW / SOURCE | Routes authoritative `EditorFileEvent` facts through the existing `EditorEventHub` to either a workspace scope or one opaque file scope. Exposes suspending backpressure-aware and non-blocking `tryPublish` entry points and returns the original `DeliveryResult`; it does not observe filesystems or synthesize events from UI requests. |
| `event/EditorFileEventPublicationTest.kt` | UPDATED / TEST SOURCE | Exercises workspace-scoped resource and operation publication through the new gateway, including both `tryPublish` and suspending publish paths. |

The storage provider, workspace watcher or completed file-operation owner remains responsible for constructing the event only after the real outcome is known. Workspace and file subscriptions are deliberately isolated; a caller must choose the scope that owns the authoritative event. No file bytes, descriptors, Android Context or raw URI-derived scope token are retained.

### 20.7 Renderer retry after frame-build failure

- `rendering/EditorRenderFramePipeline.kt` | UPDATED / SOURCE | If a frame builder throws after the scheduler has consumed its invalidation, the pipeline re-arms one invalidation for the still-current session before propagating the original failure. If retry scheduling also fails, that failure is attached as suppressed; a replaced/detached session is never re-armed.
- `rendering/EditorRenderFramePipelineTest.kt` | UPDATED / TEST SOURCE | Verifies the failed frame is not published, the dirty work is re-requested with a newer generation, the subsequent frame publishes successfully, and no duplicate pending work remains.

The pipeline intentionally does not spin when a builder returns `null` without reporting deferred work: a producer that is temporarily unable to assemble a frame must wait for a concrete later invalidation/readiness signal.


### 20.8 Suspendable snapshot-to-frame preparation

| File | Status | Responsibility / contract |
|---|---|---|
| `rendering/EditorRenderFramePipeline.kt` | UPDATED / SOURCE | Adds `prepareNextFrame`, a suspendable preparation path separate from the frame-thread-confined synchronous budget path. It consumes one invalidation, accepts suspendable bounded preparation, validates generation, publishes through the existing session/version-fenced store and re-arms the same current session after failures. |
| `rendering/EditorRenderFramePreparer.kt` | NEW / SOURCE | Connects `EditorDocument`, `EditorLayoutEngine`, `EditorDrawFrameAssembler` and `EditorRenderFramePipeline`. It acquires one immutable document snapshot, computes layout and visible glyph payload against that same version, closes the snapshot lease in `finally`, and discards/re-invalidates if a document commit races frame assembly. |
| `rendering/EditorRenderFramePipelineTest.kt` | UPDATED / TEST SOURCE | Covers suspended asynchronous preparation, no premature frame publication, successful generation-matched publication and retry after a suspendable preparation failure. |
| `rendering/EditorRenderFramePreparerTest.kt` | NEW / TEST SOURCE | Verifies snapshot lease closure after frame assembly and stale-candidate discard/re-invalidation when the live document commits during layout. |

This separates expensive suspendable document/layout work from the Compose `DrawScope` callback. The draw callback must read the already-published immutable frame and paint it through `EditorSurfaceRenderer`; it must not acquire snapshots, read document text or run layout. The preparer intentionally does not own a CoroutineScope, host lifecycle, document or layout engine lifetime. The caller controls cancellation and invokes it from its renderer preparation scope. A null result does not spin; producers must issue a later readiness/invalidation signal. Exact-head BUILD / UNIT_TEST remains pending.


### 20.9 Compose immutable-frame paint boundary

| File | Status | Responsibility / contract |
|---|---|---|
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderSurface.kt` | NEW / SOURCE | Terminal Compose paint component. Consumes the host's latest immutable `EditorDrawFrame` and invokes `EditorSurfaceRenderer` through `Modifier.drawBehind`. Does not read document data, perform layout, collect events, launch coroutines or schedule frames. Renderer and TextMeasurer are retained at the composable surface lifetime. |
| `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderSurfaceComposeTest.kt` | NEW / INSTRUMENTATION SOURCE | Verifies actual Compose background painting, recomposition to a newer immutable frame and clearing when the host supplies a null frame. Execution remains pending. |

The host owns session lifecycle, input/scroll/IME and accessibility semantics. The surface remains a paint-only boundary and does not poll the store.

### 20.10 Push-based frame publication observation

| File | Status | Responsibility / contract |
|---|---|---|
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFrameStore.kt` | UPDATED / SOURCE | Adds revisioned `Snapshot` state and atomic observe-registration/initial-snapshot capture. Attach, publish and detach notify observers outside the store lock. Per-observer delivery is serialized and revision-fenced; stale sessions explicitly receive `isCurrentSession=false` and `frame=null`. Closing an observation is idempotent. |
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFramePipeline.kt` | UPDATED / SOURCE | Exposes store state snapshots and push-based observation without exposing store internals or adding a second frame owner. |
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFrameState.kt` | NEW / SOURCE | `rememberEditorRenderFrameState` bridges pipeline notifications to Compose `State`, subscribes with `DisposableEffect`, rejects older revisions and closes the subscription on composition disposal/session replacement. It retains no Activity, Fragment, View or Context. |
| `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFrameStoreTest.kt` | UPDATED / TEST SOURCE | Covers atomic initial state, publication notifications, replacement/detach invalidation, idempotent close, observer removal and monotonically increasing delivered revisions. |
| `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderSurfaceComposeTest.kt` | UPDATED / INSTRUMENTATION SOURCE | Exercises end-to-end pipeline publication → Compose-observable frame state → paint, a second frame update, and transparent clearing after session detach. |

The observer is a latest-state subscription, not a durable event stream: under contention intermediate frame states may be coalesced, but revisions never move backwards and a publication cannot be missed between registration and initial-state capture. Notifications run on the thread performing the store mutation; callbacks must remain short and must not perform layout or drawing. The Compose adapter writes only Compose state and the render surface remains the sole paint consumer. JVM/Android instrumentation execution remains subject to exact-head CI; source presence is not a passing test claim.


### 20.11 Version-aware viewport layout invalidation

| File | Status | Responsibility / contract |
|---|---|---|
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/layout/EditorViewportLayoutCoordinator.kt` | NEW / SOURCE | Owns one immutable visible `EditorLayoutSnapshot` and its document-version fence. Integrates `LayoutInvalidationPlanner` with committed `EditResult` receipts. Reuses geometry only for contiguous changes strictly after the half-open visible range, rebinding the immutable layout to the new document version. Visible changes, unknown/missed commit versions and viewport-constraint changes discard cached geometry. Older asynchronous layouts cannot replace newer state. |
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDocumentRenderBinding.kt` | UPDATED / SOURCE | Optionally forwards accepted committed receipts to `EditorViewportLayoutCoordinator` and emits its decision to the host callback while preserving the existing session invalidation path. Registration-race buffering now retains a complete highest-version receipt, allowing missing version links to fail closed instead of silently reusing geometry. |
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFramePreparer.kt` | UPDATED / PR SOURCE | Accepts an optional version-rebound layout snapshot and reports successfully prepared layout geometry through a host callback. It also obtains an optional `DecorationStoreSnapshot` through a `(DocumentId, DocumentVersion)` provider and passes that exact-version snapshot into `EditorDrawFrameAssembler`; stale document commits still discard/re-invalidate the candidate. |
| `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/layout/EditorViewportLayoutCoordinatorTest.kt` | NEW / TEST SOURCE | Covers post-viewport reuse, visible-change invalidation, missed-version fail-closed behavior, duplicate/regressing receipts, constraint invalidation and stale asynchronous layout rejection. |
| `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorDocumentRenderBindingTest.kt` | UPDATED / TEST SOURCE | Verifies committed document changes are forwarded into viewport planning, a retained frame behind the baseline is invalidated when binding starts after an unobserved commit, and reusable-layout decisions are delivered without bypassing frame invalidation. |
| `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFramePreparerTest.kt` | UPDATED / TEST SOURCE | Verifies a proven version-rebound layout is reused without invoking the layout engine again, while frame text is still assembled from the current document snapshot and its lease is closed. |
| `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderFramePreparerTest.kt` | PR TEST SOURCE | Also verifies the current document/version is supplied to the decoration snapshot provider and the resulting decoration geometry is published in the immutable frame. |

The coordinator is a bounded geometry owner, not a document-text cache or scheduler. The host must install a layout only after successful preparation and pass `Decision.reusableLayout` back to the preparer for the matching visible range. The binding callback runs on the document listener thread and must remain non-blocking. A version gap always forces a full visible-layout rebuild; no missing edit range is inferred.

### 20.12 Compose render-session attachment lifecycle

| File | Status | Responsibility / contract |
|---|---|---|
| `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorRenderSessionEffect.kt` | NEW / SOURCE | `EditorRenderSessionEffect` binds one `EditorRenderSession` to the keyed Compose host effect lifecycle. It attaches on effect entry, detaches the exact session token on disposal/document or pipeline key change, and emits nullable session changes through a lightweight callback. It does not own frame preparation, observation, coroutine scope, document state, or Android host objects. |

Host integration guidance: use this effect for session attachment, `rememberEditorRenderFrameState` for push observation, `EditorRenderFramePreparer` from a caller-owned preparation coroutine, and `EditorRenderSurface` for terminal paint. These boundaries intentionally remain separate; source integration does not claim end-to-end host/device verification.


### 20.13 Compose frame-clock request bridge
- NEW SOURCE: `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorComposeFrameClockEffect.kt` — `EditorComposeFrameRequestQueue` is a single-consumer conflated queue that safely accepts positive frame generations from any producer thread; `EditorComposeFrameClockEffect` dispatches the latest pending generation at Compose `withFrameNanos` boundary. The consumer loop handles disposal and callback exceptions, propagates coroutine cancellation, and bounds queued requests to one. It deliberately does not own document reads, layout, session attachment or painting; callback is frame-thread bounded or must hand preparation to a caller-owned coroutine.
- INSTRUMENTATION SOURCE: `editor-core/editor-presentation/src/androidTest/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorComposeFrameClockEffectTest.kt` — covers frame-boundary dispatch, conflation/close behavior and recovery after callback failure. Instrumentation execution remains pending.
- Integration contract: construct the pipeline with `queue::requestFrame`, keep the queue alive for the attached Compose surface, and consume frame ticks via this effect. On composition disposal the queue closes; a later independently attached host must use a fresh queue.
- Verification status: source/tests added, but no exact-head CI/device execution is claimed.


#### A6.5 Folding edit rebasing and user-state reconciliation — PR #634 continuation

Production source added on the persistent renderer branch:

- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/folding/FoldingEditRebaser.kt` — `FoldingEditDelta` and `FoldingEditBatch` represent exact simultaneous old/new UTF-8 byte-range mappings bound to one document/version transition. Batch validation enforces strictly ordered, non-overlapping ranges and verifies each new range start against the cumulative prior byte delta. The rebaser shifts untouched folds after edits, preserves folds before edits, drops folds touched by edits, recomputes nearest parent IDs, and rejects stale snapshots. A range-scoped provider snapshot is rejected if an edit intersects its computation scope; no partial-completeness claim is carried across a touched scope.
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/folding/FoldingStateReconciler.kt` — reconciles user-owned collapsed IDs independently from provider-owned ranges. Complete document snapshots prune removed IDs; same-version partial refreshes prune only IDs previously intersecting the refreshed scope; newer partial snapshots preserve prior IDs unless an exact edit rebase has already supplied a trustworthy coordinate mapping. Newly discovered `collapsedByDefault` regions are applied once and do not override a prior explicit expansion.

JVM test source:
- `FoldingEditRebaserTest.kt` — multi-edit cumulative mapping, nested parent recomputation, touched-fold invalidation, insertion affinity at both half-open boundaries, range-scope invalidation, Long offsets, stale versions and malformed edit maps.
- `FoldingStateReconcilerTest.kt` — full-snapshot pruning, same-version scoped pruning, newer partial conservatism, one-time default collapse and document/version fencing.

Reference adaptation: the legacy `FoldingModel.onTextChanged` rule (move folds after an edit, preserve folds before it, open folds touched by the edit) is retained, but the new implementation uses exact canonical UTF-8 Long byte ranges and immutable versioned snapshots rather than 1-based line/Int offsets or mutable main-thread state.

Next A6 folding owners remain `FoldingVisibilityIndex`, command/state controller and persistence adapter. This increment does not claim those integrations are complete.

Status: 2 production SOURCE files and 2 JVM TEST SOURCE files added. BUILD / UNIT_TEST / Android instrumentation / DEVICE / PERF require exact-head evidence and are not inferred from source presence.


#### A6.6 Folding visibility, commands and durable state — PR #634 continuation

Production sources added under `:editor-core:editor-presentation`:

- `folding/FoldingVisibilityIndex.kt` — converts collapsed UTF-8 fold ranges to logical hidden-line intervals through an injected exact-snapshot `FoldingLineResolver`; merges nested/adjacent hidden intervals; maps viewport unfolded visual rows to folded visible rows and back with binary-search run tables; retains the fold-start logical line, all of its wrapped fragments and a placeholder anchor on its final visible fragment. It rejects document/state/layout version mismatches and does not read text or mutate the layout.
- `folding/FoldingCommandController.kt` — thread-safe owner for one active immutable provider snapshot and user state; implements fold/unfold/toggle, recursive fold/unfold, fold-all/unfold-all and reveal-at-byte-offset. Commands update a monotonic generation only when state changes. Provider refresh uses the reconciler and rejects document/version regression.
- `folding/FoldingStateCodec.kt` — deterministic schema-versioned binary persistence record. Stores known region IDs separately from collapsed IDs to preserve explicit expansion across sessions; enforces byte/count budgets, strict UTF-8, unique IDs, collapsed-subset invariants, no trailing bytes and CRC32 integrity.
- `folding/FoldingPersistenceAdapter.kt` — storage-port adapter with serialized suspend I/O, atomic-store contract, complete-vs-range snapshot reconciliation, one-time defaults for newly discovered IDs, corruption reporting without destructive deletion, and full/partial save behavior.

JVM tests:
- `FoldingVisibilityIndexTest.kt` — wrapped start lines, nested/adjacent collapse union, placeholder suppression under a collapsed ancestor, bidirectional row mapping, half-open end-line semantics and stale version rejection.
- `FoldingCommandControllerTest.kt` — command generation, recursive commands, all-fold operations, reveal semantics and provider version fencing.
- `FoldingStateCodecTest.kt` — deterministic Unicode round-trip, checksum corruption, malformed/oversized records, duplicate and subset rejection.
- `FoldingPersistenceAdapterTest.kt` — missing/corrupt records, full-snapshot pruning, explicit expansion preservation and partial-snapshot ID retention.

Reference adaptation: `docs/Development-Plan/editor/core/editor/src/main/java/x/github/module/editor/structure/FoldingModel.kt` supplies user-state separation and reveal/edit behavior; `.../layout/FoldedLayout.kt` supplies hidden-row run mapping and placeholder-row affinity. The implementation uses canonical UTF-8 Long byte ranges, zero-based Long logical lines, immutable versioned snapshots and Compose `VisualLineIndex`; it does not import legacy View, Canvas or mutable line-based storage.

The `FoldingStateReconciler` invariant was corrected: a newer partial snapshot may carry forward collapsed IDs outside the previous provider snapshot's computed range, so those retained user-state IDs are no longer incorrectly rejected on the next reconciliation.

Status: 4 production Kotlin files and 4 JVM test files added; one existing production reconciler corrected; presentation module declares its coroutine Mutex dependency explicitly. Placeholder painting/interaction wiring into draw-frame, gutter, selection and accessibility surfaces remains a separate integration task. Exact-head BUILD / UNIT_TEST / Android instrumentation / DEVICE / PERF are not inferred from source presence.


A6.6 follow-up invariants: a viewport wholly inside a collapsed body has zero visible rows and hidden-row-to-visible mapping returns null when no preceding row exists; no synthetic row index is invented. Partial provider snapshots may omit previously collapsed out-of-scope IDs: visibility mapping ignores those IDs for the current viewport while retaining them in user state, and `foldAll` adds current regions without discarding retained out-of-scope collapse choices. Persistence encoding preflights the aggregate encoded byte budget before allocating the record body.


The byte-offset-to-logical-position resolver is itself fenced by DocumentId and DocumentVersion. A layout cannot be combined with a coordinate resolver sampled from another document revision.


## A6 viewport state/anchor production increment (PR #634 continuation)

Implemented under the authoritative consolidated module `:editor-core:editor-presentation` (package `com.zerostudio.idea.editor.presentation.viewport`):
- `ScrollAnchor.kt` [SOURCE]: revision-bound canonical UTF-8 byte bookmark with viewport-relative Y and BiDi hit-test affinity.
- `ScrollAnchorResolver.kt` [SOURCE]: resolves only when the host-supplied DocumentId and layout DocumentVersion both match; layout API currently lacks DocumentId, so identity is not inferred.
- `VisibleRangeCalculator.kt` [SOURCE]: intersects measured visual rows with viewport bounds and returns a half-open document byte range plus visual-row interval; empty intersection remains explicit.
- `ViewportStateRestorer.kt` [SOURCE]: restores scroll and row bounds with clamp against current viewport snapshot; preserves horizontal/vertical coordinates.
- `ViewportScrollStateController.kt` [SOURCE]: synchronized immutable state snapshots, delta scrolling with origin clamp, update and reset.
- TEST SOURCE: `VisibleRangeCalculatorTest.kt`, `ViewportScrollStateControllerTest.kt`, `ScrollAnchorResolverTest.kt`.

Status: SOURCE and TEST SOURCE committed on the persistent PR branch. Exact-head Gradle/CI validation is required before BUILD/UNIT_TEST status can be raised. This slice does not yet claim viewport integration with Compose host scroll callbacks or per-document persistence.


## A6 viewport scroll/layout coordination increment (PR #634 continuation)

Implemented in the existing `:editor-core:editor-presentation` owner; no duplicate API viewport model or new Gradle module was introduced:

- `viewport/ViewportScrollBounds.kt` [SOURCE] derives finite horizontal/vertical maximum offsets from measured content and viewport dimensions; smaller-than-viewport content has zero scroll range.
- `viewport/ViewportScrollController.kt` [SOURCE] applies absolute/relative scroll requests against replaceable measured bounds and clamps existing offsets immediately after resize/content shrink.
- `viewport/ViewportPrefetchPlanner.kt` [SOURCE] turns signed scroll velocity plus a caller-measured byte-per-viewport estimate into one direction-aware UTF-8 byte range; velocity amplification and requested bytes are independently capped, and document boundaries are respected.
- `viewport/ViewportAnchorCapture.kt` [SOURCE] captures the visual row intersecting the viewport top into a document/version-bound canonical byte anchor using actual measured row geometry.
- `viewport/ViewportLayoutCoordinator.kt` [SOURCE] connects `LayoutInvalidationPlanner` to `EditorLayoutEngine`: it rejects cross-document geometry reuse, reuses geometry only for proven after-viewport changes, measures the invalidated range otherwise, clamps ranges to snapshot byte length and rejects stale engine output. It does not own or close the caller's snapshot.

JVM TEST SOURCE:
- `ViewportScrollBoundsTest.kt`: content/viewport extents, zero-scroll content and axis clamps.
- `ViewportScrollControllerTest.kt`: absolute/relative bounds, immediate clamp after content shrink.
- `ViewportPrefetchPlannerTest.kt`: direction, velocity amplification, byte budget and document edges.
- `ViewportAnchorCaptureTest.kt`: measured row anchor, document revision metadata and empty layout.
- `ViewportLayoutCoordinatorTest.kt`: same-document after-viewport reuse, foreign-document rejection and post-commit invalidation layout.

Status: 5 production Kotlin files + 5 JVM test files committed. These are SOURCE / TEST SOURCE only until exact-head Gradle jobs execute successfully. Compose host callback integration, request cancellation/frame-generation publication, per-document durable viewport state and device/performance acceptance remain open; this increment does not mark them WIRED.


Viewport restoration correction (same PR): `ViewportStateRestorer` no longer clamps a document-global visual-row index to `layout.visualLines.lastIndex`. The layout snapshot is a bounded viewport window and cannot establish the document-global final row. Restore now preserves saved row indices unless the caller supplies an authoritative `maxVisualLineIndex` from a document-wide visual-line index. Added `ViewportStateRestorerTest.kt` for large global row preservation, explicit maximum clamping and invalid maximum rejection.


## A6 decoration data/query/invalidation increment (PR #634 continuation)

Implemented the decoration data pipeline in the existing `:editor-core:editor-presentation` module; public `EditorDecoration` / `DecorationKind` contracts remain owned by `:editor-core:editor-api`:

- `decoration/DecorationBatch.kt` [SOURCE] binds provider output to DocumentId, DocumentVersion, source identity/priority and optional non-empty partial-computation range. Input lists are immutable and batch IDs/version/scope are validated.
- `decoration/DecorationStore.kt` [SOURCE] owns complete provider snapshots or independently replaceable partial range shards, rejects stale versions and mixed complete/partial source modes, enforces source/batch/decoration budgets, and exposes immutable snapshots with a monotonic store generation. Failed budget/scope updates do not mutate the current revision.
- `decoration/DecorationRangeTransformer.kt` [SOURCE] validates exact old/new UTF-8 Long edit mappings, rebases untouched decoration ranges through cumulative insert/delete deltas, drops touched decorations and invalidates partial shards whose computation scope intersects an edit.
- `decoration/DecorationMerger.kt` [SOURCE] deduplicates source-scoped identities and applies deterministic decoration/provider priority and stable ordering.
- `decoration/VisibleDecorationQuery.kt` [SOURCE] builds a reusable version-filtered interval index with prefix maximum end offsets; viewport queries use binary search, half-open overlap semantics and result limits.
- `decoration/DecorationInvalidationCoordinator.kt` [SOURCE] advances stored batches after committed edits. It uses both document version and store generation as an optimistic fence, preventing an in-flight rebase from overwriting a concurrent same-version provider update.

JVM TEST SOURCE:
- `DecorationStoreTest.kt`: complete-source replacement, partial shards, scope-mode conflicts, stale versions and atomic budget failure.
- `DecorationRangeTransformerTest.kt`: insert/delete delta rebasing, touched-range removal, partial-scope invalidation and foreign revision rejection.
- `DecorationMergerTest.kt`: source-scoped deduplication and deterministic priority.
- `VisibleDecorationQueryTest.kt`: long-range overlap, stale-version filtering, half-open boundaries and result limits.
- `DecorationInvalidationCoordinatorTest.kt`: revision advance, stale event rejection, partial shard invalidation and same-version concurrent-update fencing.

Status: 6 production Kotlin files + 5 JVM test files committed. SOURCE / TEST SOURCE only. Remaining integration is to feed these immutable query results into draw-frame assembly and renderer overlays, and to connect diagnostics/search/diff/LSP providers. BUILD / UNIT_TEST / INSTRUMENTED / DEVICE / PERF remain separate gates.


Decoration pipeline hardening (same PR): the store now exposes a monotonic per-document generation in every snapshot. The invalidation coordinator supplies both expected document version and expected store generation to the atomic advance, so same-version provider writes cannot be lost to a concurrent rebase. Partial shards from one provider may not overlap; empty scopes and ambiguous multiple insertions at one old byte offset are rejected. Signed cumulative deltas now explicitly support deletions as well as insertions, with overflow and negative resulting offsets rejected.


Viewport layout reuse correction (same PR): `ViewportLayoutCoordinator` now requires the exact requested byte window to equal the prior layout's `visibleRange` before considering geometry reuse. A moved viewport always performs a fresh layout for its requested range, even when the document edits themselves occurred after the old viewport. Added a regression test for this case.


## A7 document-paging long-offset cache increment (PR #634 continuation)

Implemented a revision-bound page metadata and residency/cache layer in the authoritative consolidated module `:editor-core:document-paging`:

- `DocumentPageDescriptor.kt` [PR SOURCE]: immutable page identity using DocumentId, DocumentVersion, dense Long page index and canonical UTF-8 byte range; optional logical-line boundary metadata is validated.
- `DocumentPageIndex.kt` [PR SOURCE]: immutable complete byte-extent index; validates dense order, contiguous/non-overlapping ranges, exact document coverage, document/version identity and page-count budget. Long byte-offset lookup uses binary search; range lookup is half-open and result-bounded. It intentionally receives already boundary-safe descriptors from a page producer rather than pretending arbitrary byte cuts are UTF-8/CRLF safe.
- `PageCacheBudget.kt` [PR SOURCE]: overflow-safe byte admission check.
- `PageEvictionPolicy.kt` [PR SOURCE]: metadata-only eviction contract and deterministic LRU policy that excludes pinned entries.
- `DocumentPageLease.kt` [PR SOURCE]: resident page payload model with explicit resident-byte accounting and idempotent thread-safe lease close.
- `DocumentPageCache.kt` [PR SOURCE]: synchronized revision-bound cache, pin-aware replacement/invalidation, LRU eviction, exact byte budget and cache statistics. Document/version switch is rejected while leases are active rather than silently releasing pinned page references.

JVM TEST SOURCE:
- `DocumentPageIndexTest.kt`: Long (>Int) offsets, page half-open boundary lookup, bounded range queries, invalid gap/extent/version, empty document.
- `PageCacheBudgetTest.kt`: exact budget edge and overflow-safe arithmetic.
- `PageEvictionPolicyTest.kt`: LRU deterministic tie break and pinned exclusion.
- `DocumentPageCacheTest.kt`: document/version fencing, budget eviction, lease pin, revision switch, invalidate and replacement accounting.
- `DocumentPageLeaseTest.kt`: idempotent release and page lease identity.

This increment does not yet replace or migrate `PieceTreePageCache.kt` or `PieceTreeDocumentFragmentServer.kt`; those legacy adapters remain the currently used paths until a source-reader/lease adapter and migration tests are implemented. SOURCE / TEST SOURCE only; BUILD, UNIT_TEST, integration, stress, device and performance gates are not claimed.


### A7 paging reader and boundary alignment follow-up — 2026-12-14 (PR #634 continuation)

- `PageBoundaryResolver.kt` [PR SOURCE]: resolves requested byte windows against an explicitly supplied contiguous byte window, avoiding UTF-8 continuation-byte cuts and CRLF splits. It does not claim to infer a safe boundary outside supplied overlap bytes.
- `DocumentFragmentReader.kt` [PR SOURCE]: reads an exact page descriptor through the immutable revision-bound `DocumentSnapshot.readBounded` API, verifies document/version/range/completeness and creates a resident payload with UTF-16 heap-byte accounting. Snapshot lifecycle remains caller-owned.
- `PageBoundaryResolverTest.kt` and `DocumentFragmentReaderTest.kt` [PR TEST SOURCE]: cover scalar and CRLF endpoints, invalid windows, exact bounded read, stale revisions and incomplete chunk rejection.
- `DocumentPageCache.kt` [PR SOURCE hardening]: admission now updates projected resident bytes after each eviction; previously a static projection could over-evict and reject an otherwise admissible insert/replacement. Cache tests include LRU fit and replacement accounting; the test's touch lease is closed.

Status: 2 new production files + 2 new JVM tests and 2 modified cache sources/tests. This is source-level work only; no Gradle build/test evidence is asserted. The page producer's safe-boundary construction, prefetch scheduling/deduplication, and consolidation with legacy PieceTree caches remain open map items.


### A7 prefetch coordination increment — 2026-12-14 (PR #634)

- `PagePrefetchDemand.kt` [PR SOURCE]: immutable document/version/generation keyed demand; validates bounded unique page indices and explicit directional priority order.
- `PagePrefetchPolicy.kt` [PR SOURCE]: derives a bounded page window from the visible anchor, scroll direction and page-count extent; handles edges and neutral alternating priority.
- `PagePrefetchScheduler.kt` [PR SOURCE]: coroutine-based bounded concurrent page load coordinator using a Semaphore and in-flight CompletableDeferred sharing keyed by DocumentId/version/generation/page. Generation demand can be cancelled; close prevents further admission.
- `PagePrefetchDemandTest.kt`, `PagePrefetchPolicyTest.kt`, `PagePrefetchSchedulerTest.kt` [PR TEST SOURCE]: validate request ordering/budget, edge clamps and concurrency cap.

Status: 3 production sources + 3 JVM test sources added. Prefetch is not yet wired to viewport demand, page cache admission or the PDE state machine; no build/test execution evidence is claimed. Remaining issues include byte-reservation accounting, cancellation/refcount stress, generation-wide cancellation of unshared flights, starvation policy, diagnostics and legacy cache consolidation.


### A7 bounded long-line and cross-page continuation primitives — 2026-12-14 (PR #634 continuation)

- `LongLineWindowPlanner.kt` [PR SOURCE]: plans a bounded UTF-8 byte window around a target byte offset for a logical line whose extent may exceed a page. It uses Long offsets and checked extent arithmetic, handles caret-at-line-end and empty lines, and does not materialize line text. Window edges are explicitly not declared UTF-8/CRLF-safe; callers must pass through `PageBoundaryResolver` with actual overlap bytes before decode.
- `CrossPageCarryState.kt` [PR SOURCE]: carries a bounded incomplete UTF-8 scalar prefix (0–3 bytes), pending CR state, and caller-bounded opaque parser/token continuation payloads. It rejects invalid, complete, overlong, surrogate and out-of-range UTF-8 prefixes; continuation payload bounds are validated at construction. A defensive next-page copy prevents array alias mutation.
- `LongLineWindowPlannerTest.kt` and `CrossPageCarryStateTest.kt` [PR TEST SOURCE]: cover window center/edge behavior, empty lines, Long offsets, extent overflow, UTF-8 prefix classes, continuation limits and invalid prefixes.

Status: 2 production files + 2 JVM test sources. This increment is not wired to a line reader, tokenizer/parser carry producer, or paged editor viewport. Tests are source-present only; exact-head BUILD / UNIT_TEST / integration / device / PERF remain unverified. The comprehensive development plan now records the boundary and next wiring tasks.


### A7 neutral-direction prefetch Long-boundary hardening — 2026-12-14 (PR #634)

- `PagePrefetchPolicy.kt` [PR SOURCE MODIFIED]: neutral-direction planning now computes remaining left/right distances before offset addition, avoiding signed Long overflow near the maximum page extent; initial list capacity is capped to avoid allocating the entire configured demand budget eagerly.
- `PagePrefetchPolicyTest.kt` [PR TEST SOURCE MODIFIED]: added a near-`Long.MAX_VALUE` regression case for alternating neutral-direction prefetch.

SOURCE / TEST SOURCE only; no exact-head build/test run is returned yet.


### A7 cancellation-safe page request deduplication and viewport demand ownership — PR #634 continuation

Production sources added under the existing `:editor-core:document-paging` module:

- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PageRequestKey.kt` [PR SOURCE]: immutable page-content identity using DocumentId, DocumentVersion and Long page index. Generation is excluded so identical committed page reads can be shared by overlapping viewport generations.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchDemandKey.kt` [PR SOURCE]: demand ownership identity using DocumentId, DocumentVersion and generation; prevents cross-document/version generation collisions.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PageRequestDeduplicator.kt` [PR SOURCE]: reference-counted in-flight request registry; one waiter cancellation does not cancel other waiters; final waiter cancellation cancels the loader; failures are removed for retry; close synchronously cancels all flights without closing the caller scope.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchScheduler.kt` [PR SOURCE MODIFIED]: delegates in-flight deduplication to PageRequestDeduplicator; retains semaphore concurrency bound; cancellation is scoped by document/version/generation; loader failures reach the caller; close is synchronous.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchSchedulerStatistics.kt` [PR SOURCE]: immutable demand/flight/waiter/closed diagnostics.

JVM test sources added:

- `PageRequestKeyTest.kt`: page identity and invalid negative page index.
- `PagePrefetchDemandKeyTest.kt`: demand identity and invalid generation.
- `PageRequestDeduplicatorTest.kt`: shared loads, waiter reference accounting, cancellation, close, failure cleanup and retry.
- `PagePrefetchSchedulerTest.kt`: concurrent-load bound and same-page sharing across viewport generations.
- `PagePrefetchSchedulerCancellationTest.kt`: final-waiter cancellation and synchronous close behavior.
- `PagePrefetchSchedulerFailureTest.kt`: failure propagation and retry after a failed page read.

Total increment: 5 production Kotlin files (4 new + 1 modified) and 6 JVM test files. SOURCE / TEST SOURCE only; exact-head BUILD / UNIT_TEST, PDE lifecycle wiring, cache reservation, DEVICE and PERF remain unverified.


A7 cancellation ownership correction (same PR #634): `PagePrefetchScheduler.prefetch` now passes the full `PageRequestKey` to the loader. The loader contract requires acquiring/releasing its own version-bound snapshot lease, so a shared read cannot depend on a snapshot lease owned by an older viewport demand. Added exact `cancelGeneration(DocumentId, DocumentVersion, generation)`; the generation-only method remains deprecated for compatibility. `PagePrefetchSchedulerCancellationTest` covers same-generation isolation across different documents.


## A7 viewport prefetch/cache integration — PR #634 continuation (2026-12-14)

Added production paths under `:editor-core:document-paging`:

- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchDemandFactory.kt` [PR SOURCE]: derives immutable demand from page index revision, anchor, direction and generation; validates anchor extent; normalizes neutral-direction priority order.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchCacheCoordinator.kt` [PR SOURCE]: bridges demand scheduler → cache hit/admission → exact page descriptor → bounded snapshot reader. Each page load owns a closeable snapshot lease and closes it even on cancellation, read failure or admission failure. Revision fences and admission outcomes are surfaced.
- `src/test/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchDemandFactoryTest.kt` [PR TEST SOURCE]: forward/backward order, neutral-order contract, empty extent and invalid anchor.
- `src/test/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchCacheCoordinatorContractTest.kt` [PR TEST SOURCE]: cache binds to the exact index revision and rejects a nonpositive read budget.

Current status: SOURCE / TEST SOURCE only. Compose viewport and PDE lifecycle callbacks are not wired yet. Legacy cache/fragment-server consolidation remains pending; this bridge does not declare the new cache the sole authority. Exact-head BUILD / UNIT_TEST / INSTRUMENTED / DEVICE / PERF are unverified.


### A7 viewport demand replacement and in-flight byte budget — PR #634 continuation

Under `:editor-core:document-paging`:

- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PageLoadReservation.kt` [PR SOURCE] — idempotent reservation for transient page-load decoded heap.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PageLoadByteBudget.kt` [PR SOURCE] — FIFO weighted in-flight memory admission, cancellation-safe queued reservations, terminal close and immutable statistics.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/ViewportPageDemandAdapter.kt` [PR SOURCE] — measured viewport byte range to revision-bound prefetch demand; excludes every visible page and handles EOF/empty documents.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchDemandController.kt` [PR SOURCE] — per-session latest-demand ownership and monotonic generation replacement.
- `src/main/kotlin/com/zerostudio/idea/editor/document/paging/PagePrefetchCacheCoordinator.kt` [PR SOURCE MODIFIED] — reserves a conservative 2× UTF-8 extent for decoded UTF-16 heap before snapshot acquisition/read; releases reservation on success, cancellation and failure; exposes reservation diagnostics.

JVM TEST SOURCE:
- `PageLoadByteBudgetTest.kt`
- `ViewportPageDemandAdapterTest.kt`
- `PagePrefetchDemandControllerTest.kt`

Status: SOURCE / TEST SOURCE only. Real Compose viewport callbacks and full PDE session orchestration remain not WIRED. Legacy fragment-server/page-cache consolidation remains pending. Exact-head BUILD / UNIT_TEST / INTEGRATION / DEVICE / PERF are not inferred.


Bounded-admission hardening: `PageLoadByteBudget` has a configurable hard queue cap (default 1,024); `PagePrefetchPolicy.MAXIMUM_PREFETCH_PAGES` caps a single demand at 4,096. `PageLoadByteBudgetTest` and `PagePrefetchPolicyTest` include hard-limit regression coverage. SOURCE / TEST SOURCE only.

Demand replacement race hardening: `PagePrefetchDemandController` requests cancellation of the prior Job before starting the replacement lazy Job and joins it before new work. The rapid-generation regression is in `PagePrefetchDemandControllerTest`; still SOURCE / TEST SOURCE.
