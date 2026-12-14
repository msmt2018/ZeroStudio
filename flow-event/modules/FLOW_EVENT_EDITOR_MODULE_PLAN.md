# Flow Event Editor — 编辑器增量事件、版本、事务与 Journal 开发计划 / 源码地图

> 规范来源：父计划第 3 节 02 Editor、03 File/Workspace 边缘情况、11 LSP、16 Preview、18 Collaboration；以及第 4–7、10–14 节。
> 状态（2026-12-15 分支复核）：main 上模块仅注册 Gradle project、尚无 Editor 生产源码；PR #639 分支已提交 114 个 Kotlin 生产源码文件，均为 PRESENT_UNVERIFIED，尚未合并且未通过精确 head 验收。测试源码阶段仍按约束延后。
> Gradle project：`:flow-event:flow-event-editor`；Package：`com.zerostudio.idea.flow.event.editor`。
> 依赖：Core + Contracts；核心模型优先 Kotlin/JVM。Android/Sora 依赖仅在 adapter 边界，必要时由 Android 集成层承接。

## 1. 模块目标与边界

Editor 是文档内容变更的高频、有序、可恢复专用协议，不是通用 EventBus 的一组普通事件类。它负责 DocumentChange、transaction、revision/version、sequencing、batch/merge、snapshot/resync、Journal、EditorInstance-local state，以及 Sora/DocumentProvider/FileWatcher adapter。

必须区分：
- Document 是共享内容资源；多个 EditorInstance 共享同一 Document revision。
- EditorInstance 各自拥有 Cursor、Selection、Viewport、VisibleRange、Scroll、Focus 等视图状态。
- DocumentChange 是有序增量；不得以 conflate、debounce 或 DROP_OLDEST 丢弃必要编辑操作。
- Cursor/Selection/Viewport 是当前状态，可 StateFlow/conflate。
- Completion/analysis/search 等最新请求可 flatMapLatest；不可逆编辑命令不可随意取消。
- Undo/Redo/Transaction 是内容历史协议；Journal 不等于 Core SharedFlow replay。
- 慢消费者出现 revision/sequence gap 时必须 resync/snapshot，不允许静默继续。

## 2. Editor 域事件全覆盖

对应父计划 02 Editor 的每类事件：

| 子域 | 事件/状态 | 模型与流策略 |
|---|---|---|
| Document lifecycle | Created/Opened/Closed/Renamed/Deleted/DirtyChanged/ReadOnlyChanged | DocumentId + State snapshot/Fact；生命周期操作关联 operationId |
| Content | Insert/Delete/Replace/BatchChange/TransactionCommitted | DocumentChange + transactionId + before/after revision；有序增量流 |
| History | Undo/Redo/HistoryChanged | transaction/history cursor；与内容 revision 对齐 |
| Cursor/Selection | CursorMoved/SelectionChanged/SelectionCleared | EditorInstanceId + StateFlow/conflate；不污染 Document 内容版本 |
| Viewport | ViewportChanged/VisibleRangeChanged/ScrollChanged | EditorInstance-local state；允许合并 |
| Editor Instance | Created/Disposed/Focused/Blurred | EditorInstance scope 和生命周期 |
| Language | LanguageChanged/SyntaxModeChanged/EncodingChanged/LineEndingChanged | Document language/config state；修改是否影响内容 revision 需明确 |
| Editing Features | Format/Search/Replace/Completion/Folding/CodeAction | requestId/documentVersion；查询型 latest request 可 flatMapLatest |
| Diagnostics | DiagnosticAdded/Removed/Updated | documentVersion 关联，过期结果丢弃 |
| Save | Requested/Started/Completed/Failed | 保存目标 revision、结果 revision、operationId；dirty state 按 revision 比较 |

## 3. 与其余 17 业务域的协作

| 域 | Editor 参与点 | 责任归属边界 |
|---|---|---|
| 01 IDE Interaction | editor focus、selection、tab navigation | Android/UI callback 与全局导航归 Android/Contracts/feature |
| 03 File/Workspace | File rename/delete/external modification、workspace switch | File watcher 和文件操作归 File owner；Editor 做文档映射、冲突与 resync |
| 04 Project/Build | build 使用当前 document revision、build result 关联源文件版本 | Build 执行归业务 owner；Editor 提供版本快照/映射 |
| 05 Terminal | 无直接文档内容流；Terminal 可将文件位置链接到 editor | PTY/输出归 Terminal owner |
| 06 Debugger | breakpoint/source location 与 document version/source map 关联 | Debug protocol、Profiler sample 归 Debugger |
| 07 Network | remote document fetch/save 结果与 document revision 关联 | HTTP/retry/transport 归 Network owner |
| 08 Storage | Journal/snapshot persistence adapter 的接口边界 | 数据库事务/Repository 归 Storage owner；Editor 定义逻辑记录 |
| 09 Settings | editor appearance/language/config changes；影响解析的设置版本 | 配置权威状态归 Settings Repository |
| 10 Plugin | language provider/plugin unload 时取消 editor-side request/collector | plugin registry/classloader 清理归 Runtime |
| 11 LSP | requestId/documentId/documentVersion；stale diagnostics/completion/semantic token gate | LSP transport/protocol 归 LSP owner |
| 12 Git | diff/status/merge conflict 映射到 document revision | Git 操作归 Git owner；Editor 应用冲突/重载策略 |
| 13 Search/Index | search range/result 与 document version 关联；编辑后索引失效通知 | Index 数据与分页归 Search owner |
| 14 AI/Agent | AI patch/replace 必须基于 expected revision；patch preview/accept/reject | Agent/tool approval 归 AI/Security owner；Editor 做原子应用和冲突拒绝 |
| 15 Security | read-only/permission/trust state 限制编辑操作 | 授权判断归 security owner；Editor 执行时重新校验 |
| 16 Preview/Design | preview source revision、design component edit 反映为 transaction | renderer/WebView 归 Preview owner |
| 17 Lifecycle/Resource | Document/EditorInstance dispose、resource lease、save operation teardown | Android lifecycle adapter 与 Runtime domain close 协作 |
| 18 Collaboration/Sync | actor/source ID、remote operation ID、revision/conflict/resolution hook | 不自行实现 CRDT/OT；算法由协作引擎 owner 提供 |

## 4. 关键数据模型与协议

DocumentChange 至少携带：documentId、projectId、source/editorInstanceId、beforeVersion、afterVersion、sequence/operationId（适用时）、transactionId、编辑范围、删除长度、插入内容或不可变 TextEdit 列表。大文本场景避免复制整份文档；可使用 range/chunk/resource handle。

必须明确：
- TextRange 的坐标基准（UTF-16 code unit / code point / byte offset）与行列转换规则；
- 多 TextEdit 同一 transaction 的坐标基准（原始文档坐标或逐项应用坐标）；
- beforeVersion/afterVersion 单调性与分支/undo 语义；
- 同一 Document 多 EditorInstance 的内容 revision 共享，光标/视图状态隔离；
- merge/batch 是否保留原始操作顺序与 transaction boundary；
- UTF-8/UTF-16、CRLF/LF、encoding/line ending 修改如何影响 snapshot；
- 取消发生在 transaction 中途时是原子回滚、部分应用还是完成后报告，不能模糊。

版本缺口处理：detect gap → pause incremental apply → request snapshot/checkpoint → validate snapshot revision → replace/rebase state → resume from cursor。Resync 本身需要 correlation ID、timeout/cancel、stale snapshot rejection 和失败后的显式 DocumentOutOfSync 状态。

## 5. 目标源码地图

```text
flow-event-editor/src/main/kotlin/com/zerostudio/idea/flow/event/editor/
├── api/          DocumentEventPublisher.kt, DocumentEventSubscriber.kt, EditorEventAdapter.kt
├── model/        DocumentChange.kt, DocumentSnapshot.kt, DocumentRevision.kt,
│                 DocumentVersion.kt, DocumentTransaction.kt, TextRange.kt,
│                 TextEdit.kt, CursorPosition.kt, SelectionRange.kt
├── change/       IncrementalChangeStream.kt, DocumentChangeProcessor.kt,
│                 DocumentChangeMerger.kt, DocumentVersionValidator.kt,
│                 DocumentResyncController.kt, DocumentChangeSequencer.kt,
│                 DocumentTransactionValidator.kt, DocumentConflictResolver.kt
├── state/        DocumentStateStore.kt, EditorStateStore.kt, CursorStateStore.kt,
│                 SelectionStateStore.kt, DocumentDirtyStateTracker.kt,
│                 DocumentSaveStateStore.kt
├── journal/      DocumentChangeJournal.kt, InMemoryChangeJournal.kt, JournalEntry.kt,
│                 JournalCursor.kt, JournalReplay.kt, JournalRetentionPolicy.kt,
│                 JournalIntegrityVerifier.kt
├── recovery/     DocumentSnapshotProvider.kt, DocumentResyncSession.kt,
│                 ExternalModificationReconciler.kt
├── adapter/      SoraEditorEventAdapter.kt, DocumentProviderAdapter.kt,
│                 FileWatcherDocumentAdapter.kt, EditorInstanceRegistry.kt
├── isolation/    DocumentEventScope.kt, EditorInstanceScope.kt, DocumentScopeRegistry.kt
├── interaction/  EditorInteractionEvents.kt, EditorViewportEvents.kt
├── language/     LanguageModeEvents.kt, SyntaxHighlightEvents.kt, CodeAnalysisEvents.kt
├── search/       EditorSearchEvents.kt, EditorReplaceEvents.kt
└── formatting/   EditorFormatEvents.kt
```

## 6. L1–L4 与 Flow 原语选型

- L1：EditorInstance-local cursor/selection/viewport state 以 StateFlow 暴露。
- L2：Document opened/closed/dirty/save outcome 等跨模块事实使用 Core Topic/Scope。
- L3：DocumentChange/transaction 用有序增量流 + bounded buffer + sequence/revision validation；Terminal/Build/LSP 自己的流不复制进 Editor。
- L4：Journal durability/replay 只有接入真实 storage adapter 并定义 commit/retention/integrity 后才可声明；InMemoryChangeJournal 仅进程内。

SharedFlow 不作为编辑操作日志；Channel 只在单消费者 worker/processor 适合时使用。conflate/debounce 仅用于视图状态/查询触发，不用于文本修改。buffer 满时采取 SUSPEND/REJECT 或显式 snapshot resync，不能静默丢编辑增量。

## 7. 与其他模块协作

- Core：提供 Topic/Scope/sequence/Channel 等基础；不把 Core sequence 当 Document revision。
- Contracts：提供 DocumentId/ProjectId 和粗粒度事实；避免重复定义 ID。
- Android：提供 Sora/IME/window/lifecycle adapter 边界；不泄漏平台对象。
- Runtime：管理 Document/EditorInstance scope、订阅 owner、shutdown；Editor 控制 revision/resync。
- Testing：提供 fake document source、revision fixture、journal fault injection、property tests。
- Benchmark：测 delta batch apply、merge、revision gate、Journal append/replay、resync 大小和分配。
- Diagnostics：只记录 revision gap/lag/Journal status/冲突计数，不采集正文。

## 8. 测试与验收

必须覆盖单 edit、multi-edit transaction、重叠范围、逆序坐标、undo/redo、批量合并、重复/丢失/乱序 sequence、revision gap、stale snapshot、慢消费者、取消中途 transaction、save 与编辑并发、外部文件修改/删除/rename、watcher disconnect/reconnect、LSP stale response、AI patch expectedRevision conflict、Git merge conflict、multi-editor shared content/local view state、Journal truncation/corruption/retention/replay、encoding/line ending、超大文件 payload boundedness。

所有并发测试使用 virtual clock/barrier，不使用固定 sleep。Acceptance：必要编辑操作无静默丢失；gap 必须进入 resync；snapshot 版本验证；transaction 语义明确；exact-head CI + consumer integration tests。


## 9. Production design reconciliation — 2026-12-15

### 9.1 Existing editor contracts that must be reused

The repository already has an editor API in `:editor-core:editor-api` with canonical `DocumentId`, `DocumentVersion`, `TextOffset`, `TextRange`, `TextEdit`, `EditTransaction`, `EditResult`, `DocumentSnapshot`, `EditorDocument`, `SaveResult`, `EditorState`, and `EditorSession.stateFlow`. The editor API currently defines offsets as canonical UTF-8 byte offsets backed by `Long`; ranges are half-open. Multi-edit transactions are sorted by byte offset, reject overlapping/ambiguous starts, and expose reverse application order. Document edits are serialized by the authoritative document owner and publish only after commit.

The Flow Event Editor module MUST NOT create competing definitions for those same public editor API concepts. It also MUST NOT depend on the Android Library `:editor-core:editor-api` merely to import these models: that would pull Android/LSP API surface into an otherwise Kotlin/JVM event infrastructure module and invert ownership. The module uses Contracts' stable `DocumentId`/`ProjectId` identities and defines only event-protocol-specific wrappers where the semantics differ (for example `DocumentRevision`/journal cursor/sequence gap). The integration adapter maps the existing editor-api identity/version/range values at the boundary and validates them; it does not duplicate document storage or transaction application.

The repository also already has `:editor-core:editor-runtime` editor-domain Flow Event facade files (`EditorDomainEvent`, `EditorEventBus`, `EditorEventHub`) with a single coarse `DocumentChanged` fact and session lifecycle events. They are not the incremental protocol. The Flow Event Editor implementation must integrate with and progressively narrow/replace that coarse bridge without creating a second global bus, second event identity system, or second editor hub. Preserve its ownership rule: facade close releases only its own subscriptions and never closes the application Core bus or caller-owned scope.

### 9.2 Canonical coordinate and revision contract

- Public document positions in the current editor API are UTF-8 byte offsets represented by `Long`; all ranges are half-open `[start,end)`. UTF-16 columns are a boundary conversion format, not the canonical edit coordinate.
- A Document revision identifies committed content state. It is distinct from Core `EventSequence`, event schema version, journal ordinal, and editor-session state revision.
- A normal committed edit advances the document revision exactly once per committed transaction, regardless of the number of TextEdits in that transaction. Undo/redo are new committed transitions and must advance revision; they do not rewind the revision counter.
- A transaction's edit ranges are interpreted against its declared base revision. The adapter preserves the editor API's non-overlap and reverse application order; the event protocol records canonical before/after ranges explicitly and does not silently reinterpret coordinates.
- Metadata-only changes (encoding/output encoding/line ending/read-only/language configuration) are separate metadata/configuration revisions unless they actually rewrite document bytes. A byte rewrite is a content transaction.
- A published event is a post-commit fact. It cannot roll back the authoritative transaction. Publication failure must be surfaced to the document event coordinator and trigger gap/reconciliation policy; it must not report the already committed edit as uncommitted.

### 9.3 Payload and boundedness contract

A change event contains stable IDs, base/committed revisions, transaction/operation identity, sequence where assigned by the Editor stream, source/editor instance, immutable edit descriptors, and optional bounded text payload handles. The default event does not carry a full DocumentSnapshot, mutable PieceTree/rope/page buffer, Android object, provider, or arbitrary callback. Inline replacement text is subject to an explicit byte budget; edits above the budget use an immutable chunk/resource handle whose lifetime is leased and released by the event consumer protocol. The journal stores the logical edit record and resource reference, not a second full document copy.

### 9.4 Required protocol state machines

- Transaction: Created → Validated → Applying → Committed | Rejected | RolledBack | Failed. A cancellation boundary must be decided by the authoritative document owner; the event layer only publishes the final outcome.
- Consumer: Synchronized → Applying(sequence, revision) → Synchronized | GapDetected → Paused → SnapshotRequested → SnapshotValidated → Rebased → Synchronized | OutOfSync.
- Save: Requested(targetRevision) → Writing(targetRevision) → Saved(targetRevision) | Conflict | Failed. Dirty is computed by comparing current content revision with last durably saved revision, not by a boolean event toggle.
- Resync: one active session per document/consumer generation; correlated request ID, bounded timeout, cancellation, stale snapshot rejection, snapshot lease closure and explicit terminal result.
- Journal: append only committed transitions; cursor/retention/checkpoint metadata is independent from Core event sequence. In-memory journal is not durable.

### 9.5 Full production source map and ownership

The authoritative detailed tree is in `modules/editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md`. The source files are grouped by protocol responsibility, not by event-name count. No test source is included in this map until the complete production source map and implementation plan have been finalized.

### 9.6 Delivery plan status

- [x] Existing Core/Contracts APIs and Editor API boundary audited.
- [x] Existing coarse editor-domain adapter identified; duplicate hub prohibited.
- [x] UTF-8 byte-offset / Long / half-open range convention recorded.
- [x] Revision, sequence, schema-version and journal-cursor separation recorded.
- [x] Production package/file responsibility map expanded.
- [ ] Production Editor API and identity bridge implemented.
- [ ] Ordered transaction change protocol implemented.
- [ ] Consumer processor, bounded backpressure and gap state machine implemented.
- [ ] Snapshot/resync and external-change reconciliation implemented.
- [ ] Editor-local state and rendering/language/save adapters implemented.
- [ ] Journal and retention implementation implemented.
- [ ] Full production source map reviewed against actual tree and marked implemented.
- [ ] Only after the preceding source-map/production-plan gate: test source planning and implementation.

No Editor tests are added in this planning increment. This status is a source/plan milestone, not module completion or verification.


## 10. E1 production source increment — 2026-12-15

Committed to `feat/flow-event-editor-production` (PR #639):
- `identity/DocumentRevision.kt`, `DocumentSequence.kt`, `StreamGeneration.kt`, `TransactionId.kt`, `EditorProtocolIdentityMapper.kt`;
- `model/TextByteRange.kt`, `ChangePayloadReference.kt`, `TextEditDescriptor.kt`, `CommitOrigin.kt`, `DocumentChange.kt`;
- `api/EditorEventTopics.kt`.

This is E1's first production slice. The sources establish typed protocol identities, the UTF-8 byte range contract, bounded inline/reference replacement descriptors and the immutable post-commit DocumentChange event. They are committed but not yet compile-verified. No test source was added. The next production increment must add transaction mapping/validation and a bounded stream contract before any Editor test source is eligible.


### E1 payload-boundary refinement — 2026-12-15

The initial inline replacement representation now has a hard 64 KiB UTF-8 ceiling. Larger replacements must use an immutable payload reference. UTF-8 byte length is counted without allocating an intermediate ByteArray; malformed unpaired UTF-16 surrogates follow the JDK UTF-8 encoder's one-byte replacement behavior. Committed changed ranges are validated as sorted and non-overlapping. Added `model/EditorPayloadLimits.kt` and `model/Utf8ByteLength.kt`, and tightened `TextEditDescriptor` / `DocumentChange`. This is a boundedness contract, not a measured performance claim.


### E1 transaction mapping and batch increment — 2026-12-15

Added production sources: `CommittedTransactionInput`, `CommittedTransactionMapper`, `TransactionRecordValidator`, `TransactionOrdering`, `TransactionPayloadBudget`, and `DocumentChangeBatch`. A batch preserves each committed transaction boundary and validates document/generation identity, contiguous document sequence and revision chain. The event payload now supports a referenced EDIT_BATCH representation for large edit sets; inline descriptors and changed ranges have explicit count limits, and transaction/batch inline bytes are bounded independently. The production source map tracks these files as committed but unverified. No Editor tests were added.


Batch-bound refinement: DocumentChangeBatch now enforces aggregate limits of 256 committed transactions, 16,384 edit descriptors, 16,384 changed ranges and 256 KiB inline UTF-8 payload. Per-transaction limits remain independently enforced. These are explicit admission ceilings, not measured optimal capacities; production tuning remains a later benchmark decision.


## 11. Integration boundary correction — 2026-12-15

The authoritative `:flow-event:flow-event-editor` module remains pure Kotlin/JVM and depends only on Core + Contracts. It must not contain Sora, Android framework, editor-api Android Library, DocumentProvider or FileWatcher implementations. The earlier `adapter/` subtree in the target map is superseded: concrete adapters belong to their owning integration modules.

- `:editor-core:editor-runtime`: EditorDocument post-commit listener bridge, EditorSession state bridge, existing EditorEventHub evolution and EditorInstance registry integration. This module can depend on editor-api and Flow Event Editor.
- File/workspace owner: DocumentProvider and FileWatcher adapters, external rename/delete/change reconciliation.
- Android/Sora integration owner: IME/Sora callback bridge; platform resources remain outside the protocol core.

Flow Event Editor exposes only immutable protocol models, mapper inputs, Core publisher/subscriber adapters and lifecycle scope identity. This avoids dependency inversion and prevents the event infrastructure from becoming a second editor runtime.


## 12. Consumer continuity processor increment — 2026-12-15

Added `ConsumerRevisionState`, `RevisionGapDetector`, `DuplicateChangeGuard`, `ChangeContinuityValidator`, `ChangeApplyResult`, `DocumentChangeApplier` and `DocumentChangeProcessor`. The processor serializes one consumer projection, advances its cursor only after atomic apply, rejects wrong document/generation and out-of-order events, and pauses on revision/sequence gaps. Projection cancellation or exception fails closed to OUT_OF_SYNC. Recovery snapshot installation must match the document, use a non-older stream generation, and cover the highest observed gap revision/sequence. Sources are committed but unverified; no Editor tests were added.


## 13. Snapshot recovery increment — 2026-12-15

Added snapshot descriptor/lease/provider/installer contracts, correlated `DocumentResyncRequest`, validation, explicit resync state machine/result, coordinator and consumer recovery requirement. Snapshot reads enforce a caller byte budget and must return caller-owned bounded bytes; the coordinator owns lease closure and applies a positive timeout. Same-generation snapshots must cover the requested revision/sequence; older generations are rejected. A new generation is accepted only for the same document and is then installed through the processor's validated snapshot gate. All sources remain unverified; no Editor tests were added.


## 14. Interaction and rendering contract increment — 2026-12-15

Added per-instance `EditorViewRevision`; typed cursor, multi-selection, viewport, visible-range, scroll and IME composition event contracts; interaction topic; typed layout/render event roots/topics; layout revision and render generation; lock-free render revision gate; range-aware render invalidation coalescer; and viewport-to-visible-range Flow projection.

Latest cursor/selection/viewport state remains owned by existing `EditorSession.stateFlow`; these events are ephemeral facts and must not become a duplicate state store or durable journal. Cursor/selection counts and IME inline text are bounded. Render invalidation coalesces only within the same document/content/layout revision; otherwise it promotes to full invalidation. Stale frame results are rejected by exact revision token. Sources are committed but unverified; no tests were added.


## 15. Language, search, history, save and file event increment — 2026-12-15

Added language/configuration revisions and typed lexer/parser/highlight/semantic-token/diagnostic event contracts with latest-request revision gating; search lifecycle events that intentionally omit query text; replace-committed and index invalidation facts; undo/redo/history/checkpoint events; revision-specific save lifecycle and dirty tracker with serialized save coordinator; formatting transaction facts; and file association/external modification/rename/delete/reconciliation facts.

Save state is derived from current committed revision versus last saved revision. Save coordinator serializes physical writes and validates the exact target revision. External file and search events do not carry file contents or raw query text. All new files are committed but unverified; no Editor tests were added.


## 16. Generic scoped subscription API increment — 2026-12-15

Added `EditorEventPublisher` and `EditorEventSubscriber` as generic typed wrappers over Core EventPublisher/EventSubscriber, plus `EditorInstanceEventScope`. Document-specific change publisher/subscriber now delegate to the generic adapters. Callers can bind any Editor topic to an explicit ScopeId and receive Core delivery/backpressure/managed-subscription semantics without creating a second bus. Document events use Document scope; view-local interaction/render events use EditorInstance scope. Sources are committed but unverified.


## 17. Code intelligence, folding and navigation increment — 2026-12-15

Added completion/hover/definition/references/code-action request/result events, explicit intelligence cancellation/failure facts, and transaction-correlated completion/code-action application results. Added folding region/state, symbol outline/breadcrumb and jump/navigation history events with typed topics. All async result facts carry request and content/configuration revision where applicable. Request Job ownership, timeout and pending-request lifecycle remain with the existing Flow Event Runtime PendingRequestRegistry; the Editor module does not duplicate it. Sources are committed but unverified.


## 18. Bounded per-document delta stream increment — 2026-12-15

Added `DocumentStreamConfig`, `DocumentStreamState`, consumer cursor/registration, close policy, `DocumentChangeStream`, dispatcher and registry. The stream uses one bounded SharedFlow buffer shared by all collectors, with SUSPEND and non-blocking tryPublish admission; batch count and inline byte limits are enforced. New collectors must register from a snapshot cursor equal to the stream head. Consumers acknowledge only contiguous applied transactions; lag is observable. Snapshot recovery now rebases the active stream registration only when the installed snapshot exactly matches the stream head. No per-subscriber unbounded queues are created. Sources are committed but unverified.


## 19. Journal/replay increment — 2026-12-15

Added independent `JournalCursor`, immutable `JournalEntry`, SHA-256 integrity metadata, bounded retention policy, atomic batch append result, cursor replay pages, checkpoint contract, `DocumentChangeJournal` SPI, bounded `InMemoryDocumentChangeJournal` and durable `JournalStorageAdapter` SPI. The dispatcher appends to a configured journal before live dispatch. Journal admission failure is fail-closed: the stream cursor advances as committed-but-undelivered, consumers become snapshot-required, and the dispatcher stops trusting that journal instance. **Important:** the in-memory journal is volatile; the durable storage SPI has no production backend yet. Sources are committed but unverified.

## 9. 2026-12-15 main 与并行分支复核

本专项计划的原始源码地图属于目标职责地图，不能作为已实现文件清单。当前准确文件清单与逐文件状态见 editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md，分支审计见 editor/BRANCH_AUDIT_2026-12-15.md。

- main：:flow-event:flow-event-editor 已在 settings 中注册，模块目录目前只有 build.gradle.kts，没有 src/main 生产源码。
- feat/flow-event-editor-production / PR #639：114 个 Kotlin 生产源码文件已提交，全部标记 PRESENT_UNVERIFIED；PR 未合并，最新可核对的模块验证运行被取消。
- feat/editor-renderer-flow-event-expansion：该分支 flow-event/ 树包含 Core、Android、audit、总体计划与 README；未发现 Editor Gradle 模块、Editor module plan 或 Editor 生产源码。其 Editor/Renderer 内容是计划材料，不计入实现。
- PR #638 已合入 Runtime、Android 与 app bridge 工作，但不代表 Editor module 已实现。

### 9.1 PR #639 源码能力与未完成责任

114 个文件覆盖 typed API、identity、UTF-8 byte range、bounded payload、DocumentChange stream、consumer continuity、snapshot resync、in-memory Journal、interaction、render/layout、language/analysis、search、history/save、formatting/file、completion/code action、folding/navigation 等。

仍需补齐真实 editor-api transaction producer、Sora/DocumentProvider/FileWatcher adapters、EditorInstance 与 Document scope registry/owner lifecycle、权威状态 store、durable Journal Storage adapter、外部文件冲突接线、renderer visible-range 真实消费和 parser/LSP 请求取消接线。事件类存在不等于真实业务闭环完成。

### 9.2 验收门槛

- 所有当前与新增生产源码必须完成 API/语义核对和精确 head 编译。
- 事务坐标基准、batch edit 坐标、序列/版本推进、stream overflow、consumer cursor/ack、snapshot lease 与 Journal durability 语义必须明确。
- 只有生产源码地图与专项计划全部实现并复核后，才开始 Editor 测试源码规划和开发。
- CI cancelled 不得标记通过；InMemory Journal 不得标记 durable；rendering contracts 不得标记 renderer integration 或性能提升。
## 20. Integrity-checked journal replay increment — 2026-12-15

Added bounded `JournalReplayRequest`, explicit replay outcomes and `JournalReplayCoordinator`. Replay verifies journal cursor continuity and SHA-256 integrity before applying entries through `DocumentChangeProcessor.acceptFromJournal`; the processor allows replay only from GAP_DETECTED, never from OUT_OF_SYNC. Completion requires an exact match with the live stream head and clears the pending recovery requirement. If retention expired, integrity/continuity failed or journal is behind the stream, the coordinator requests snapshot recovery. Live stream collection must be paused and a fresh registration created after replay. Sources are committed but unverified.

## 21. Editor adapter and lifecycle integration increment — 2026-12-15

Added immutable runtime protocol capability declarations, a bounded transaction batcher, committed editor-api transaction source adapter, lifecycle-owned stream collector, external file snapshot reconciliation orchestration, explicit undo/redo commit bridge, revision-specific save event bridge, and independent document metadata revision. The editor adapter consumes committed records only; stream handles acknowledge only applied contiguous deltas; save-start is emitted after acquiring the serialized write slot. Sources are committed but unverified.
