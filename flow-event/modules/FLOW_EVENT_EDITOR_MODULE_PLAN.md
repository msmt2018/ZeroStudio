# Flow Event Editor — 编辑器增量事件、版本、事务与 Journal 开发计划 / 源码地图

> 规范来源：父计划第 3 节 02 Editor、03 File/Workspace 边缘情况、11 LSP、16 Preview、18 Collaboration；以及第 4–7、10–14 节。
> 状态：P5 Editor 设计阶段；Gradle 模块已注册不代表增量协议、Journal 或 Sora adapter 已实现。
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
