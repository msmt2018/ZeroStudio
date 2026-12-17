# Flow Event Editor — 编辑器增量事件、版本、事务与 Journal 开发计划 / 源码地图

> 规范来源：父计划第 3 节 02 Editor、03 File/Workspace 边缘情况、11 LSP、16 Preview、18 Collaboration；以及第 4–7、10–14 节。
> 状态（2026-12-15，PR #644 mainline audit）：PR #640 已合并。:flow-event:flow-event-editor main 基线 Git Tree 有 140 个 Kotlin 生产源码文件；PR #644 清理 12 个无生产调用点的过期/重复源码后，当前 PR head 有 129 个生产源码文件，与 129 条实现台账一一对应。完整 tree/blob inventory 见 `modules/editor/EDITOR_PRODUCTION_GIT_TREE_INVENTORY_2026-12-15.md`。editor-api committed transaction callback、PieceTree post-commit publisher、editor-runtime producer source/binding、StreamGeneration allocator、DocumentStreamRegistry producer lifecycle，以及通用 consumer registration/replay/snapshot recovery orchestration 已有生产源码。仍未完成 durable Journal/payload retention、具体 renderer/LSP/search/save/file-provider projection adapters、Sora/DocumentProvider/FileWatcher 实际生产者和旧 EventBus 调用点迁移。Editor test-source gate 继续关闭；不得规划或新增 Editor 测试源码，直到生产源码地图和本计划全部实现并复核。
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

# **ZeroStudio Editor Flow Event 开发方向**



新增并行开发方向

详细规划阶段



本方向正式作为 ZeroStudio 编辑器开发的前置基础设施任务进行规划。

**首先开发 Editor Flow 事件订阅相关源码，不先开发编辑器 UI，也不先开发语法高亮、补全等编辑功能。**

目标是在编辑器核心之上建立一套高性能、强类型、有序、可恢复、可组合、可观测的 Kotlin Flow 事件订阅体系，为后续完整编辑器提供统一的事件通信机制。

- 主项目：[msmt2018/ZeroStudio](https://github.com/msmt2018/ZeroStudio?utm_source=chatgpt.com)
- 总体计划：[flow-event/DEVELOPMENT_PLAN.md](https://github.com/msmt2018/ZeroStudio/blob/main/flow-event/DEVELOPMENT_PLAN.md?utm_source=chatgpt.com)
- Editor 专项计划：[FLOW_EVENT_EDITOR_MODULE_PLAN.md](https://github.com/msmt2018/ZeroStudio/blob/main/flow-event/modules/FLOW_EVENT_EDITOR_MODULE_PLAN.md?utm_source=chatgpt.com)
- Gradle 模块：`:flow-event:flow-event-editor`
- 包名：`com.zerostudio.idea.flow.event.editor`

我已经读取了上述两份 GitHub 计划文档。后续必须以它们的模块约束、Editor 事件分类、L1–L4、Flow 原语、可靠性等级、作用域、生命周期和验收标准为依据。

特别注意：已有 Editor 专项计划中的 Document 增量、Revision、Transaction、Journal、Resync 等核心协议不能被简化；本次还需要把文件、代码、渲染和未来编辑器各类场景进一步完整映射到源码地图。

## **一、总体架构目标**

[What It Takes to Build a Google Docs–Like Editor (Frontend Deep Dive) | by Ankit Gupta | Mar, 2026 | Medium](https://images.openai.com/static-rsc-4/RbutKsLAo0iDVy1OVf-oyJoA4paAvoglklxuzP0jcKNpHILjoaUY2yhjd9g_dB-QcT9mYIG3zhZIaVzrOTBJa5HSMutgDY1b_mTp03GnSmutpc3cGoxabIBhkMIy9pPCJWacXNNy_chH2gNM--dwa8StmPjQFUMv3mOeCcUYBZw?purpose=inline)

[Ace API Reference](https://images.openai.com/static-rsc-4/HPoZoO3s0-bYh_yV6cAUxhGFo19F702MZ5SzSptyrgpKjNcGBsqbHSA5Y1wD99WHN9UAjU2FbIAFMBoO38To19WIGdgtksKoM3oPJhIPHhGb6oaO0spH-kbKGIR-mwY59xXSXimN2lTQpPyvfUjUDEgXdBGE8shjarYizBTQP68?purpose=inline)

[Architecture of Rendering Engine](https://images.openai.com/static-rsc-4/00W0jofHGN_9R8_WNC1nfARb55f4MM0yqxZZsCxMjNCj7ZvSqvd3bWmXPKojNrSp3_nYk3M0jvCHIlj7AryMIQrwbqE8IESsBI5MwET4lFz4Y1hq8J6bAytEgX_z1682YCG-NGHQIUgmPrQxpS2sgky3QuxcBZnBvsBQ8mMQC4c?purpose=inline)

14

编辑器事件订阅的架构原则：

1. Document 内容事件与 EditorInstance 视图事件彻底分离。
2. 高频编辑事件不能依赖通用 SharedFlow 的默认行为。
3. 任何必要的文本修改事件不得被静默丢弃。
4. 所有跨模块事件必须有明确的类型、作用域和生命周期。
5. 事件订阅者不能直接控制 Document 的权威状态。
6. 事件系统不能替代 Document Transaction、Repository 或数据库事务。
7. 大文件编辑不能因为事件广播产生整份文本复制。
8. 渲染只消费可见窗口及必要的 overscan 数据，不订阅整份文件内容快照。
9. 事件版本不一致时，必须提供确定性恢复机制。
10. 所有核心能力均需通过生产级测试，而不是仅以 Demo 验证。

### **核心数据流**

\#chatgpt-mermaid-\_r_3v\_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(13, 13, 13);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-\_r_3v\_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_3v\_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_3v\_ .error-icon{fill:rgb(243, 243, 243);}#chatgpt-mermaid-\_r_3v\_ .error-text{fill:rgb(13, 13, 13);stroke:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-\_r_3v\_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-\_r_3v\_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-\_r_3v\_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-\_r_3v\_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-\_r_3v\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_3v\_ .marker.cross{stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_3v\_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-\_r_3v\_ p{margin:0;}#chatgpt-mermaid-\_r_3v\_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ .cluster-label text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ .cluster-label span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-\_r_3v\_ .label text,#chatgpt-mermaid-\_r_3v\_ span{fill:rgb(13, 13, 13);color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ .node rect,#chatgpt-mermaid-\_r_3v\_ .node circle,#chatgpt-mermaid-\_r_3v\_ .node ellipse,#chatgpt-mermaid-\_r_3v\_ .node polygon,#chatgpt-mermaid-\_r_3v\_ .node path{fill:rgb(222, 234, 251);stroke:rgb(83, 154, 248);stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .rough-node .label text,#chatgpt-mermaid-\_r_3v\_ .node .label text,#chatgpt-mermaid-\_r_3v\_ .image-shape .label,#chatgpt-mermaid-\_r_3v\_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-\_r_3v\_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .rough-node .label,#chatgpt-mermaid-\_r_3v\_ .node .label,#chatgpt-mermaid-\_r_3v\_ .image-shape .label,#chatgpt-mermaid-\_r_3v\_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-\_r_3v\_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-\_r_3v\_ .root .anchor path{fill:rgb(143, 143, 143)!important;stroke-width:0;stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_3v\_ .arrowheadPath{fill:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_3v\_ .edgePath .path{stroke:rgb(143, 143, 143);stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .flowchart-link{stroke:rgb(143, 143, 143);fill:none;}#chatgpt-mermaid-\_r_3v\_ .edgeLabel{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_3v\_ .edgeLabel p{background-color:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_3v\_ .edgeLabel rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_3v\_ .labelBkg{background-color:rgba(252, 252, 252, 0.5);}#chatgpt-mermaid-\_r_3v\_ .cluster rect{fill:rgb(243, 243, 243);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .cluster text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ .cluster span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(243, 243, 243);border:1px solid rgba(0, 0, 0, 0.1);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-\_r_3v\_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_3v\_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-\_r_3v\_ .icon-shape,#chatgpt-mermaid-\_r_3v\_ .image-shape{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_3v\_ .icon-shape p,#chatgpt-mermaid-\_r_3v\_ .image-shape p{background-color:rgb(252, 252, 252);padding:2px;}#chatgpt-mermaid-\_r_3v\_ .icon-shape .label rect,#chatgpt-mermaid-\_r_3v\_ .image-shape .label rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_3v\_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-\_r_3v\_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-\_r_3v\_ .node .neo-node{stroke:rgb(83, 154, 248);}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node rect,#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].cluster rect,#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-\_r_3v\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-\_r_3v\_-gradient);stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node .neo-line path{stroke:rgb(83, 154, 248);filter:none;}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-\_r_3v\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-\_r_3v\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_3v\_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-\_r_3v\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_3v\_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_3v\_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_3v\_ .node tspan[font-weight="normal"],#chatgpt-mermaid-\_r_3v\_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-\_r_3v\_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .node rect,#chatgpt-mermaid-\_r_3v\_ .node circle,#chatgpt-mermaid-\_r_3v\_ .node ellipse,#chatgpt-mermaid-\_r_3v\_ .node polygon,#chatgpt-mermaid-\_r_3v\_ .node path{fill:rgb(229, 243, 255);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_3v\_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-\_r_3v\_ .mermaid-decision .label-container{fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-dasharray:2,2;}#chatgpt-mermaid-\_r_3v\_ .edgePaths .flowchart-link{stroke:rgb(143, 143, 143);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-\_r_3v\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_3v\_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Editor Input / IME / KeyboardDocument TransactionEngineDocument Revision &SequenceEditor Flow Event PublisherIncremental Change StreamVersion ValidationJournal / Change HistoryEditor State StoreViewport / Cursor / SelectionStateRenderer / Layout EngineSyntax / LSP / Search /DiagnosticsSave / File / WorkspaceSnapshot / Resync /Recovery

这里有一条必须明确的边界：

**Flow Event 是编辑器状态变化的传播与订阅层，不是编辑器的文本存储层。**

例如，100 MiB 文本文件的 Insert/Delete/Replace 事件只携带增量操作、范围、版本和必要的文本片段，不携带完整 Document。

## **二、编辑器事件领域全覆盖规划**

下面是必须纳入 Editor Flow 的领域范围。它不是要求一次创建所有事件类，而是作为完整的领域覆盖和源码设计清单。

### **1. Document 生命周期事件**

| 事件                        | 作用       |
| ------------------------- | -------- |
| DocumentCreated           | 文档创建     |
| DocumentOpened            | 文档打开     |
| DocumentLoaded            | 文档加载完成   |
| DocumentClosed            | 文档关闭     |
| DocumentDisposed          | 文档资源释放   |
| DocumentRenamed           | 文档重命名    |
| DocumentDeleted           | 文档删除     |
| DocumentDirtyChanged      | 文档脏状态变化  |
| DocumentReadOnlyChanged   | 只读状态变化   |
| DocumentEncodingChanged   | 编码变化     |
| DocumentLineEndingChanged | 行结束符变化   |
| DocumentOutOfSync         | 文档版本失去同步 |
| DocumentResynchronized    | 文档恢复同步   |

事件应关联 DocumentId、WorkspaceId、ProjectId，以及适用时的 OperationId。

### **2. Content / Text Change 事件**

高频有序事件核心

- TextInserted
- TextDeleted
- TextReplaced
- TextBatchChanged
- DocumentChangeCommitted
- DocumentTransactionStarted
- DocumentTransactionCommitted
- DocumentTransactionRolledBack
- DocumentChangeMerged
- DocumentChangeRejected
- DocumentRevisionAdvanced
- DocumentSequenceAdvanced

核心能力：

- 单次编辑增量。
- 多次编辑合并为 Transaction。
- 多范围修改。
- 批量编辑。
- 原子提交。
- 逆序坐标操作处理。
- 重叠范围验证。
- 版本单调性校验。
- 重复事件识别。
- 乱序事件识别。
- Sequence Gap 检测。
- Revision Gap 恢复。
- Change Batch 分批传播。
- 不可变增量快照。
- 大文本片段资源化。
- Transaction 与 Undo/Redo 关联。

重要约束：必要文本修改事件采用有序增量流，不能使用 `conflate()` 或 `DROP_OLDEST` 直接丢弃编辑操作。

### **3. History / Undo / Redo**

- UndoRequested
- UndoStarted
- UndoCompleted
- UndoFailed
- RedoRequested
- RedoStarted
- RedoCompleted
- RedoFailed
- HistoryChanged
- HistoryCheckpointCreated
- HistoryTruncated
- HistoryRestored
- HistoryConflictDetected

需要关联：

- TransactionId
- Revision
- JournalCursor
- Undo/Redo Stack 状态
- History Owner
- 操作取消和失败恢复策略

Undo/Redo 不应只是普通事件通知，而是与实际 Document Transaction 绑定的历史协议。

### **4. Cursor / Selection / Input**

- CursorMoved
- CursorPositionChanged
- CursorBatchChanged
- SelectionChanged
- SelectionExtended
- SelectionCleared
- MultiSelectionChanged
- SelectionRangeChanged
- CaretVisibilityChanged
- InputCompositionStarted
- InputCompositionUpdated
- InputCompositionCommitted
- InputCompositionCancelled
- InputRejected

Cursor、Selection、Composition 等状态与 Document 内容 revision 分离。

高频光标变化优先使用 StateFlow 或可合并状态流。不能将每次光标移动都当作需要永久保存的 Document Change。

### **5. Viewport / Scroll / Visible Range**

- ViewportChanged
- ViewportResized
- ScrollStarted
- ScrollChanged
- ScrollCompleted
- VisibleRangeChanged
- VisibleLinesChanged
- OverscanRangeChanged
- LayoutViewportChanged
- EditorContentOffsetChanged
- ViewportRestored

必须支持：

- 可见区域变化。
- 大文件分页缓冲区变化。
- 局部滚动。
- 快速滚动。
- 自动滚动。
- 横向滚动。
- 视口尺寸变化。
- 屏幕旋转和窗口变化。
- 视口恢复。
- 视口与 Document Revision 关联。

Scroll/Viewport 允许合并最新状态，不允许造成不必要的全文件重新布局。

### **6. Renderer / Layout / Rendering 事件**

编辑器渲染专项

- RenderRequested
- RenderStarted
- RenderCompleted
- RenderFailed
- RenderCancelled
- RenderFrameInvalidated
- RenderFrameCommitted
- LayoutRequested
- LayoutCompleted
- LayoutInvalidated
- LayoutRevisionChanged
- VisibleContentChanged
- VisibleLineLayoutChanged
- TextMeasurementRequested
- TextMeasurementCompleted
- GlyphLayoutChanged
- LineWrapChanged
- LineHeightChanged
- DecorationLayerChanged
- RendererResourceReleased
- RenderBackpressureDetected

架构上需要区分：

| 事件层                     | 主要责任         |
| ----------------------- | ------------ |
| Document Change         | 内容变化事实       |
| Layout Event            | 文本布局与尺寸变化    |
| Render Event            | 帧绘制及绘制任务     |
| Decoration Event        | 高亮、诊断、选区等装饰层 |
| Viewport Event          | 当前可见范围       |
| Renderer Resource Event | 缓存、资源分配与释放   |

Renderer 不应直接持有全局事件总线来接收所有 IDE 事件。

应建立局部、版本化、可取消的渲染订阅链路，并支持：

- 最新 Viewport 状态合并。
- Document Revision 版本门控。
- Layout Revision 版本门控。
- Frame Invalidation 合并。
- 渲染任务取消。
- 过期渲染结果拒绝。
- 渲染资源释放。
- 高负载降级。
- 可见范围优先。
- Overscan 范围控制。

### **7. Syntax Highlight / Language / Lexer / Parser**

- LanguageChanged
- SyntaxModeChanged
- LexerRequested
- LexerCompleted
- LexerFailed
- ParserRequested
- ParserCompleted
- ParserFailed
- SyntaxTokensChanged
- SyntaxHighlightRequested
- SyntaxHighlightCompleted
- HighlightRangeChanged
- HighlightInvalidated
- HighlightBatchCommitted
- SemanticTokensChanged
- FoldingRegionsChanged

必须关联 DocumentId、DocumentRevision、LanguageId、RequestId。

过期 Lexer/Parser/Highlight 结果不能覆盖最新版本的内容。

### **8. Code Intelligence / LSP / Completion**

- CompletionRequested
- CompletionReceived
- CompletionCancelled
- CompletionApplied
- HoverRequested
- HoverReceived
- DefinitionRequested
- DefinitionReceived
- ReferencesRequested
- ReferencesReceived
- RenameRequested
- RenameCompleted
- CodeActionRequested
- CodeActionReceived
- DiagnosticsPublished
- DiagnosticsUpdated
- DiagnosticsCleared
- SemanticTokensUpdated

查询类请求适合 `flatMapLatest`。

但是，已经提交的不可逆文本修改不能随意因为新的请求而被取消。

### **9. Search / Replace / Index**

- EditorSearchRequested
- EditorSearchProgress
- EditorSearchCompleted
- EditorSearchFailed
- EditorSearchCancelled
- SearchResultsChanged
- SearchMatchAdded
- SearchMatchRemoved
- ReplaceRequested
- ReplaceCompleted
- ReplaceAllTransactionCommitted
- IndexInvalidated
- IndexUpdated
- SymbolIndexUpdated

Search 与 Replace 必须明确版本关系。ReplaceAll 应以 Document Transaction 为单位进行提交。

### **10. Save / Persistence / External File**

- SaveRequested
- SaveStarted
- SaveProgress
- SaveCompleted
- SaveFailed
- SaveCancelled
- SaveRevisionCaptured
- SaveRevisionCommitted
- SaveConflictDetected
- ExternalFileModified
- ExternalFileDeleted
- ExternalFileRenamed
- ExternalFileReloadRequested
- ExternalModificationReconciled
- FileWatcherDisconnected
- FileWatcherReconnected

Save 事件必须区分：

- 当前 Document Revision。
- 保存请求 Revision。
- 实际写入 Revision。
- 保存完成后当前 Revision。
- Dirty 状态是否仍然成立。

例如，Revision 10 正在保存，用户又编辑到 Revision 11。保存 Revision 10 成功不能错误地把 Revision 11 标记为 Clean。

### **11. Folding / Code Structure / Navigation**

- FoldingRegionAdded
- FoldingRegionRemoved
- FoldingRegionChanged
- FoldingStateChanged
- CodeStructureChanged
- SymbolTreeChanged
- OutlineUpdated
- JumpToLocationRequested
- NavigationHistoryChanged
- BreadcrumbsChanged

### **12. EditorInstance / Lifecycle / Resource**

- EditorInstanceCreated
- EditorInstanceDisposed
- EditorInstanceFocused
- EditorInstanceBlurred
- EditorInstanceStateRestored
- EditorSubscriptionAttached
- EditorSubscriptionDetached
- EditorResourceAcquired
- EditorResourceReleased
- EditorLifecycleCancelled

一个 Document 可以被多个 EditorInstance 同时打开。

\#chatgpt-mermaid-\_r_40\_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(13, 13, 13);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-\_r_40\_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_40\_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-\_r_40\_ .error-icon{fill:rgb(243, 243, 243);}#chatgpt-mermaid-\_r_40\_ .error-text{fill:rgb(13, 13, 13);stroke:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-\_r_40\_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-\_r_40\_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-\_r_40\_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-\_r_40\_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-\_r_40\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_40\_ .marker.cross{stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_40\_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-\_r_40\_ p{margin:0;}#chatgpt-mermaid-\_r_40\_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ .cluster-label text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ .cluster-label span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-\_r_40\_ .label text,#chatgpt-mermaid-\_r_40\_ span{fill:rgb(13, 13, 13);color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ .node rect,#chatgpt-mermaid-\_r_40\_ .node circle,#chatgpt-mermaid-\_r_40\_ .node ellipse,#chatgpt-mermaid-\_r_40\_ .node polygon,#chatgpt-mermaid-\_r_40\_ .node path{fill:rgb(222, 234, 251);stroke:rgb(83, 154, 248);stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .rough-node .label text,#chatgpt-mermaid-\_r_40\_ .node .label text,#chatgpt-mermaid-\_r_40\_ .image-shape .label,#chatgpt-mermaid-\_r_40\_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-\_r_40\_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .rough-node .label,#chatgpt-mermaid-\_r_40\_ .node .label,#chatgpt-mermaid-\_r_40\_ .image-shape .label,#chatgpt-mermaid-\_r_40\_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-\_r_40\_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-\_r_40\_ .root .anchor path{fill:rgb(143, 143, 143)!important;stroke-width:0;stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_40\_ .arrowheadPath{fill:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_40\_ .edgePath .path{stroke:rgb(143, 143, 143);stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .flowchart-link{stroke:rgb(143, 143, 143);fill:none;}#chatgpt-mermaid-\_r_40\_ .edgeLabel{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_40\_ .edgeLabel p{background-color:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_40\_ .edgeLabel rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_40\_ .labelBkg{background-color:rgba(252, 252, 252, 0.5);}#chatgpt-mermaid-\_r_40\_ .cluster rect{fill:rgb(243, 243, 243);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .cluster text{fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ .cluster span{color:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(243, 243, 243);border:1px solid rgba(0, 0, 0, 0.1);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-\_r_40\_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(13, 13, 13);}#chatgpt-mermaid-\_r_40\_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-\_r_40\_ .icon-shape,#chatgpt-mermaid-\_r_40\_ .image-shape{background-color:rgb(252, 252, 252);text-align:center;}#chatgpt-mermaid-\_r_40\_ .icon-shape p,#chatgpt-mermaid-\_r_40\_ .image-shape p{background-color:rgb(252, 252, 252);padding:2px;}#chatgpt-mermaid-\_r_40\_ .icon-shape .label rect,#chatgpt-mermaid-\_r_40\_ .image-shape .label rect{opacity:0.5;background-color:rgb(252, 252, 252);fill:rgb(252, 252, 252);}#chatgpt-mermaid-\_r_40\_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-\_r_40\_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-\_r_40\_ .node .neo-node{stroke:rgb(83, 154, 248);}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node rect,#chatgpt-mermaid-\_r_40\_ [data-look="neo"].cluster rect,#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-\_r_40\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-\_r_40\_-gradient);stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node .neo-line path{stroke:rgb(83, 154, 248);filter:none;}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-\_r_40\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-\_r_40\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_40\_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-\_r_40\_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-\_r_40\_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_40\_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(0, 79, 153);}#chatgpt-mermaid-\_r_40\_ .node tspan[font-weight="normal"],#chatgpt-mermaid-\_r_40\_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-\_r_40\_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .node rect,#chatgpt-mermaid-\_r_40\_ .node circle,#chatgpt-mermaid-\_r_40\_ .node ellipse,#chatgpt-mermaid-\_r_40\_ .node polygon,#chatgpt-mermaid-\_r_40\_ .node path{fill:rgb(229, 243, 255);stroke:rgba(0, 0, 0, 0.1);stroke-width:1px;}#chatgpt-mermaid-\_r_40\_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-\_r_40\_ .mermaid-decision .label-container{fill:rgb(245, 250, 255);stroke:rgb(206, 219, 229);stroke-dasharray:2,2;}#chatgpt-mermaid-\_r_40\_ .edgePaths .flowchart-link{stroke:rgb(143, 143, 143);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-\_r_40\_ .marker{fill:rgb(143, 143, 143);stroke:rgb(143, 143, 143);}#chatgpt-mermaid-\_r_40\_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Shared DocumentDocument RevisionEditorInstance AEditorInstance BCursor / Selection ACursor / Selection BViewport AViewport BRenderer ARenderer B

两个 EditorInstance 共享文档内容版本，但是各自独立管理光标、选区、视口、焦点、渲染器和生命周期。

### **13. 与其他 IDE 领域协作**

必须将父计划第 16.4 节的 18 个业务域完整纳入 Editor 的协作映射：

- IDE Interaction
- Editor
- File / Directory / FileTree / Workspace
- Project / Module / Gradle / Build
- Terminal / Shell / ADB / Fastboot
- Debugger / Profiler / Runtime
- Network / HTTP / WebSocket
- Database / Storage / Persistence
- Settings / Configuration / Theme
- Plugin / Extension / Service
- LSP / Language Server
- Git / Version Control
- Search / Index / Symbol
- AI Assistant / Agent / Tool
- Notification / Permission / Auth / Security
- Preview / WebView / Design / Layout
- Application / Lifecycle / Resource
- Collaboration / Remote / Sync

Editor 模块不负责实现这些领域本身，但必须提供它们和编辑器进行版本关联、操作关联、状态订阅与资源释放的接口。

## **三、Flow 原语与订阅模型设计**

不能把所有编辑器事件都使用一个 SharedFlow。

必须根据事件语义建立分层模型。

| 层级 | 语义        | 推荐原语                                  | 可靠性                  |
| -- | --------- | ------------------------------------- | -------------------- |
| L1 | 局部交互      | Callback / StateFlow                  | Ephemeral / State    |
| L2 | 跨模块业务事件   | Core Topic / SharedFlow               | Ordered 或 Ephemeral  |
| L3 | 高频、有序增量流  | Bounded Flow / Channel / 专用 Processor | Ordered              |
| L4 | 可恢复、可重放事件 | Journal + Storage Adapter             | Durable / Replayable |

### **核心订阅能力**

需要具备以下能力：

- Typed Event Subscription
- Typed Topic Subscription
- Scoped Subscription
- Document Subscription
- EditorInstance Subscription
- Lifecycle-aware Subscription
- Managed SubscriptionHandle
- Subscription Group
- Batch Subscription Registration
- Subscription Cancellation
- Subscription Owner
- Subscription Error Isolation
- Subscription Backpressure
- Subscription Replay
- Subscription Recovery
- Subscription Diagnostics

这里必须遵循现有八模块规划，不创建第九个 Gradle 模块，也不创建 `flow-event-compat`。

## **四、详细源码地图**

以下是本轮需要补充、细化的 Editor 源码地图。

```

flow-event/
├── flow-event-core/
├── flow-event-contracts/
├── flow-event-android/
├── flow-event-editor/
│   └── src/
│       ├── main/
│       │   └── kotlin/
│       │       └── com/zerostudio/idea/flow/event/editor/
│       │           │
│       │           ├── api/
│       │           │   ├── DocumentEventPublisher.kt
│       │           │   ├── DocumentEventSubscriber.kt
│       │           │   ├── EditorEventAdapter.kt
│       │           │   ├── EditorEventSubscription.kt
│       │           │   └── EditorSubscriptionHandle.kt
│       │           │
│       │           ├── model/
│       │           │   ├── DocumentChange.kt
│       │           │   ├── DocumentSnapshot.kt
│       │           │   ├── DocumentRevision.kt
│       │           │   ├── DocumentVersion.kt
│       │           │   ├── DocumentTransaction.kt
│       │           │   ├── DocumentSequence.kt
│       │           │   ├── TextRange.kt
│       │           │   ├── TextEdit.kt
│       │           │   ├── CursorPosition.kt
│       │           │   ├── SelectionRange.kt
│       │           │   └── EditorViewportState.kt
│       │           │
│       │           ├── change/
│       │           │   ├── IncrementalChangeStream.kt
│       │           │   ├── DocumentChangeProcessor.kt
│       │           │   ├── DocumentChangeMerger.kt
│       │           │   ├── DocumentVersionValidator.kt
│       │           │   ├── DocumentResyncController.kt
│       │           │   ├── DocumentChangeSequencer.kt
│       │           │   ├── DocumentTransactionValidator.kt
│       │           │   ├── DocumentConflictResolver.kt
│       │           │   ├── DocumentChangeBatch.kt
│       │           │   └── DocumentChangeBuffer.kt
│       │           │
│       │           ├── state/
│       │           │   ├── DocumentStateStore.kt
│       │           │   ├── EditorStateStore.kt
│       │           │   ├── CursorStateStore.kt
│       │           │   ├── SelectionStateStore.kt
│       │           │   ├── EditorViewportStateStore.kt
│       │           │   ├── DocumentDirtyStateTracker.kt
│       │           │   ├── DocumentSaveStateStore.kt
│       │           │   └── EditorLifecycleStateStore.kt
│       │           │
│       │           ├── journal/
│       │           │   ├── DocumentChangeJournal.kt
│       │           │   ├── InMemoryChangeJournal.kt
│       │           │   ├── JournalEntry.kt
│       │           │   ├── JournalCursor.kt
│       │           │   ├── JournalReplay.kt
│       │           │   ├── JournalRetentionPolicy.kt
│       │           │   ├── JournalIntegrityVerifier.kt
│       │           │   ├── JournalCheckpoint.kt
│       │           │   └── JournalRecovery.kt
│       │           │
│       │           ├── recovery/
│       │           │   ├── DocumentSnapshotProvider.kt
│       │           │   ├── DocumentResyncSession.kt
│       │           │   ├── ExternalModificationReconciler.kt
│       │           │   ├── RevisionGapDetector.kt
│       │           │   ├── SnapshotRevisionValidator.kt
│       │           │   └── DocumentRecoveryState.kt
│       │           │
│       │           ├── adapter/
│       │           │   ├── SoraEditorEventAdapter.kt
│       │           │   ├── DocumentProviderAdapter.kt
│       │           │   ├── FileWatcherDocumentAdapter.kt
│       │           │   ├── EditorInstanceRegistry.kt
│       │           │   └── DocumentTransactionAdapter.kt
│       │           │
│       │           ├── isolation/
│       │           │   ├── DocumentEventScope.kt
│       │           │   ├── EditorInstanceScope.kt
│       │           │   ├── DocumentScopeRegistry.kt
│       │           │   ├── EditorSubscriptionOwner.kt
│       │           │   └── EditorScopeLifecycle.kt
│       │           │
│       │           ├── interaction/
│       │           │   ├── EditorInteractionEvents.kt
│       │           │   ├── EditorCursorEvents.kt
│       │           │   ├── EditorSelectionEvents.kt
│       │           │   └── EditorViewportEvents.kt
│       │           │
│       │           ├── rendering/
│       │           │   ├── EditorRenderEvents.kt
│       │           │   ├── EditorLayoutEvents.kt
│       │           │   ├── EditorFrameInvalidation.kt
│       │           │   ├── VisibleRangeEvents.kt
│       │           │   ├── RenderRevisionGate.kt
│       │           │   └── RenderSubscriptionController.kt
│       │           │
│       │           ├── language/
│       │           │   ├── LanguageModeEvents.kt
│       │           │   ├── SyntaxHighlightEvents.kt
│       │           │   ├── LexerEvents.kt
│       │           │   ├── ParserEvents.kt
│       │           │   └── CodeAnalysisEvents.kt
│       │           │
│       │           ├── search/
│       │           │   ├── EditorSearchEvents.kt
│       │           │   ├── EditorReplaceEvents.kt
│       │           │   └── EditorIndexEvents.kt
│       │           │
│       │           ├── formatting/
│       │           │   └── EditorFormatEvents.kt
│       │           │
│       │           ├── history/
│       │           │   ├── EditorHistoryEvents.kt
│       │           │   ├── UndoRedoController.kt
│       │           │   └── HistoryRevisionValidator.kt
│       │           │
│       │           └── save/
│       │               ├── EditorSaveEvents.kt
│       │               ├── DocumentSaveCoordinator.kt
│       │               └── SaveRevisionValidator.kt
│       │
│       └── test/
│           └── kotlin/
│               └── com/zerostudio/idea/flow/event/editor/
│                   ├── change/
│                   ├── state/
│                   ├── journal/
│                   ├── recovery/
│                   ├── rendering/
│                   ├── history/
│                   ├── save/
│                   ├── isolation/
│                   └── integration/
│
├── flow-event-testing/
├── flow-event-benchmark/
├── flow-event-diagnostics/
└── DEVELOPMENT_PLAN.md

```

说明：这是职责级源码地图。具体文件是否创建，以实际 API 审核和调用闭环为准。不能为了填满目录而创建空类、空接口或 Demo 文件。

## **五、完整开发实施阶段**

建议严格分阶段验收

**阶段 P1：Editor Event API 基础**

Editor 的统一订阅与事件身份

优先

- DocumentEventPublisher
- DocumentEventSubscriber
- EditorEventSubscription
- EditorSubscriptionHandle
- DocumentEventScope
- EditorInstanceScope
- Event type / Topic / Revision 基础关联
- 与 Core、Contracts 的边界
- 基础订阅取消、错误隔离、owner 生命周期测试

  **验收：** API 类型稳定，订阅与取消行为明确，没有未管理的长期 collector。

**阶段 P2：Document Incremental Change Protocol**

- DocumentChange
- DocumentTransaction
- DocumentRevision
- DocumentSequence
- IncrementalChangeStream
- DocumentChangeProcessor
- DocumentChangeSequencer
- DocumentChangeMerger
- DocumentVersionValidator
- DocumentTransactionValidator

  **验收：** 有序编辑、事务边界、版本推进、并发提交语义确定。

**阶段 P3：Backpressure / Gap / Resync**

- Bounded Buffer
- Slow Consumer Handling
- Sequence Gap Detection
- Revision Gap Detection
- Snapshot Provider
- DocumentResyncSession
- Stale Snapshot Rejection
- Recovery State

  **验收：** 必要编辑增量无静默丢失；发生 gap 时暂停增量消费并进入恢复。

**阶段 P4：Editor State Subscriptions**

- CursorStateStore
- SelectionStateStore
- ViewportStateStore
- DirtyStateTracker
- SaveStateStore
- EditorInstanceLifecycle

  **验收：** 多 EditorInstance 状态隔离，状态订阅无不必要高频更新。

**阶段 P5：History / Journal**

- DocumentChangeJournal
- JournalEntry
- JournalCursor
- JournalReplay
- JournalRetentionPolicy
- UndoRedoController
- Integrity Verification

  **验收：** History 与 Document Revision 一致；明确 InMemory 与 Durable 的能力差异。

**阶段 P6：Rendering / Layout Events**

- EditorRenderEvents
- EditorLayoutEvents
- RenderRevisionGate
- VisibleRangeEvents
- RenderSubscriptionController
- Frame Invalidation
- Render Backpressure

  **验收：** 过期渲染结果拒绝，视口驱动渲染，避免全文件布局和重绘。

**阶段 P7：Language / Search / Save / File Adapter**

- Lexer / Parser / Syntax Highlight
- LSP Version Gate
- Search / Replace
- Save Revision
- External File Modification
- Sora / DocumentProvider Adapter

  **验收：** 真实 producer/consumer 闭环，外部文件变更与编辑冲突处理明确。

**阶段 P8：Testing / Benchmark / Diagnostics**

- Contract Tests
- Property Tests
- Concurrency Stress Tests
- Lifecycle Leak Tests
- JMH Benchmark
- Revision Lag / Gap Diagnostics
- Memory / Allocation Profiling

  **验收：** Exact-head CI，实际性能数据，资源生命周期与恢复行为证据齐全。

## **六、高性能与可靠性验收标准**

不能仅以“使用 Kotlin Flow”作为高性能的依据。

需要建立实际测量。

| 指标                   | 测量范围                            |
| -------------------- | ------------------------------- |
| Dispatch Latency     | 单事件与批量事件投递                      |
| Subscription Latency | 订阅创建、注册、取消                      |
| P50 / P95 / P99      | 高频事件分发延迟                        |
| Allocation Rate      | 单事件、单 Transaction 分配量           |
| GC Pressure          | 高频修改和渲染场景                       |
| Throughput           | 单 Document 多消费者                 |
| Backpressure         | 慢消费者、满缓冲区                       |
| Revision Lag         | 消费者与生产者版本差                      |
| Recovery Latency     | Gap → Snapshot → Resync         |
| Journal Throughput   | Append、Replay、Checkpoint        |
| Lifecycle Retention  | Document/EditorInstance 释放后资源回收 |
| Render Throughput    | 可见范围布局与帧失效传播                    |

基准场景至少包括：

- 单 Document、单 EditorInstance。
- 单 Document、多 EditorInstance。
- 多 Document 并发。
- 1 / 8 / 32 / 128 个订阅者。
- 单字符编辑与批量修改。
- 高频输入。
- 大文件修改。
- 快速滚动。
- 慢消费者。
- 消费者中途取消。
- Journal 重放。
- 版本缺口恢复。
- Renderer 过期任务取消。
- Save 与编辑并发。

性能门槛必须基于目标设备、实际 workload 和基线测量制定。没有实测之前不能宣称性能提升。

## **七、开发规范与边界约束**

必须遵循：

- 只使用现有八模块。
- Editor 核心模型优先纯 Kotlin/JVM。
- Android/Sora 依赖仅在 Adapter 边界。
- Core 不引入 Editor 业务类型。
- Contracts 不承载具体编辑器实现。
- Runtime 管理 Scope 与 Owner。
- Editor 管理 Revision、Transaction、Journal、Resync。
- Testing 不进入生产 APK。
- Benchmark 不进入生产 APK。
- Diagnostics 默认关闭且不得采集正文。
- 不引入空壳 API。
- 不重复定义已有 DocumentId、ProjectId。
- 不将 Document Revision 与 Core Event Sequence 混淆。
- 不将 SharedFlow replay 当成 Journal。
- 不将 InMemory Journal 声称为 Durable。
- 不将 ACK、事件接收、业务执行完成混为一谈。
- 不以固定 sleep 实现并发测试。

## **八、后续源码推进方式**

本方向按照既定持续开发规范推进：

1. 首先同步 `flow-event/DEVELOPMENT_PLAN.md` 和 `FLOW_EVENT_EDITOR_MODULE_PLAN.md` 的 Editor 领域计划、源码地图。
2. 审计当前 Core、Contracts、Runtime 的可用 API，确认依赖关系，不重复开发基础设施。
3. 先完成 Editor Event API 和订阅生命周期。
4. 再完成有序增量协议、Revision、Transaction。
5. 再完成 Backpressure、Gap Detection、Resync。
6. 每批完成 1–20 个生产级源码文件。
7. 每批同步源码地图、README、测试和验收记录。
8. 模块验收后再推进下一阶段。
9. 沿用现有 Flow Event 的持续开发分支和 PR，不另建重复 PR。
10. 最终通过真实编辑器 Document Transaction 和 EditorInstance 消费者完成集成验证。

**当前标记：Editor Flow Event 是 ZeroStudio 编辑器方向的首要基础开发任务。**

计划已明确。后续实际推进时，第一步应当是检查现有 Flow Event Core、Contracts、Runtime 的最新源码和编译状态，再开始 Editor 模块的第一批生产源码，避免架构重复与依赖错位。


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

This is E1's first production slice. The sources establish typed protocol identities, the UTF-8 byte range contract, bounded inline/reference replacement descriptors and the immutable post-commit DocumentChange event. They are committed but not yet compile-verified. No test source was added in that historical increment. Transaction mapping/validation and bounded stream work were subsequently merged through PR #639/#640; current outstanding integration is recorded in §28–§29. Editor test-source planning remains gated.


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

本专项计划的原始源码地图包含目标职责与历史规划项；当前实现台账必须以 exact Git Tree 与 `editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md` 为准，主线审计见 `editor/MAINLINE_AUDIT_2026-12-15.md`。

- main：PR #639、PR #640 已合并；PR #640 merge commit 为 `b167544a4b1ad455c397de64dcc17a0f67358f3f`。main 审计基线有 140 个 Editor Kotlin source blobs。
- PR #644：当前指定开发分支删除 12 个无生产调用点的重复/过期源码，保留 128 个与实现台账匹配的 Kotlin 生产源码文件；PR 为 Open/Draft，exact-head compile 尚未验证。
- feat/editor-renderer-flow-event-expansion：该分支 flow-event/ 树包含 Core、Android、audit、总体计划与 README；未发现 Editor Gradle 模块、Editor module plan 或 Editor 生产源码。其 Editor/Renderer 内容是计划材料，不计入实现。
- PR #638 已合入 Runtime、Android 与 app bridge 工作，但不代表 Editor module 已实现。

### 9.1 PR #639 历史源码能力与当前未完成责任

PR #639 合并的历史实现覆盖 typed API、identity、UTF-8 byte range、bounded payload、DocumentChange stream、consumer continuity、snapshot resync、in-memory Journal、interaction、render/layout、language/analysis、search、history/save、formatting/file、completion/code action、folding/navigation 等。PR #644 当前 128 文件清单以源码地图为准，12 个重复/过期文件已从该分支删除。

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


## 22. Stream gap monitor and snapshot handoff — 2026-12-15

EditorStreamHandle now observes both the ordered delta Flow and DocumentStreamState. A committed-but-undelivered cursor advance (including tryPublish backpressure, journal failure, or cancelled emit) triggers a stream-level recovery result even if no later delta arrives. Change application and recovery callbacks are serialized; after snapshot recovery, the handle verifies processor/registration cursor equality. The stream filters buffered changes already included by the newly installed snapshot. This closes the silent-gap path without adding per-consumer queues. Sources are committed but unverified.


## 23. Document stream generation replacement — 2026-12-15

DocumentStreamRegistry now supports explicit stream replacement for a logical DocumentId. Replacement requires a strictly newer StreamGeneration and a runtime owner callback that retires old collector/subscription jobs before closing and swapping the old stream. This separates same-generation gap recovery from producer-lifetime replacement and prevents old-generation events from being accepted by a new stream. Sources are committed but unverified.


## 24. Consumer-to-journal cursor resolution — 2026-12-15

Added `DocumentChangeJournal.cursorAt(revision, sequence)` and the matching storage-adapter contract. `JournalReplayCoordinator.replayFromCurrentProcessorCursor` now resolves the consumer's last applied document position to the retained journal cursor, avoiding a second persisted cursor in each EditorInstance. If the position is no longer retained, it requests snapshot recovery. Sources are committed but unverified.

## 25. External payload integrity and bounded leases — 2026-12-15

Every `ChangePayloadReference` now requires a SHA-256 digest of the complete immutable payload. Added `ChangePayloadStore`/`ChangePayloadLease` contracts for bounded range reads, explicit lease release and full-content verification. `JournalIntegrity` binds the content digest reference into the event digest; the projection applier must verify the actual external bytes through the payload store before applying. Journal record quotas and external payload storage quotas remain separate. Sources are committed but unverified.


## 26. Structural memory budgets — 2026-12-15

DocumentStreamConfig now bounds both aggregate inline payload bytes and structural items (edit descriptors + committed ranges) per batch and across the shared buffer. TransactionBatcher flushes on either threshold, and DocumentChangeStream rejects batches above the configured per-stream limits. EditorProtocolCapabilities validates the aggregate products instead of advertising only a text-byte budget. Sources are committed but unverified.


## 27. Android committed-callback and lifecycle adapter increment — 2026-12-15

Added Android integration sources in `:flow-event:flow-event-android`: `CommittedTransactionCallbackSource` adapts only complete authoritative post-commit `CommittedTransactionInput` records to bounded cold Flow; `LifecycleCommittedTransactionAdapter` creates a fresh single-use EditorEventAdapter/TransactionBatcher per active lifecycle interval; `LifecycleEditorSessionProjection` gates read-only EditorSession StateFlow projection attachment and teardown. Android module exposes the Editor protocol dependency. Callback buffer overflow terminates explicitly; Lifecycle stop cancels active collection and EditorEventAdapter attempts bounded final tail flush.

Important boundary: Sora ContentListener's beforeReplace/afterInsert/afterDelete notifications are not themselves the committed transaction source because they lack protocol transaction ID, before/after DocumentRevision, DocumentSequence, StreamGeneration and operation correlation. They must be consumed by an authoritative editor-api transaction owner, not independently translated into committed protocol records.

Detailed Android source map: `modules/editor/EDITOR_ANDROID_INTEGRATION_SOURCE_MAP.md`. These sources remain unverified. No Editor test source or test planning was added.


## Mainline audit checkpoint — 2026-12-15 (PR #640 merged)

PR #640 (`feat/flow-event-editor-foundation`) merged at `b167544a4b1ad455c397de64dcc17a0f67358f3f`. Its 15-file Editor production tranche and associated build repairs are now mainline. The prior header stating that Editor has only 15 newly added files and that the module previously lacked `src/main` is retained as a historical snapshot, not a current tree inventory.

Current audit base: main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`. The exact PR #644 Editor subtree is now reconciled: 128 Git Tree blobs, 128 unique target-tree entries and 128 unique implementation-ledger rows, with zero path mismatches. The next production increment is Runtime stream registry create/replace/close orchestration, durable Journal/payload retention, snapshot/resync and concrete consumer integration. No Editor tests are to be planned or authored until these production responsibilities are implemented and reviewed. CI status is not implied by merge.


## 28. Mainline Git Tree reconciliation — 2026-12-15

### 28.1 Exact inventory

- Main/base commit: `d40762ae98356eecf7f81cf79d2f54a6780157fb`.
- Editor Kotlin subtree SHA: `051479ed5a98e23a811332370ab1d11595ed7c70`.
- Git Trees API returned `truncated=false`; exact source blob count: **140**.
- Existing implementation ledger: **128** entries; every ledger path exists in the tree.
- Additional tree paths not represented in the 128-row ledger: **12**. These are not automatically accepted as canonical new features.

### 28.2 Twelve superseded paths removed in PR #644

| Path | Initial audit finding | Required disposition |
|---|---|---|
| `api/DocumentEventPublisher.kt` | Document-specific Core publisher overlaps generic Editor publisher API | Inspect callers; select one canonical public publishing surface |
| `api/DocumentEventSubscriber.kt` | Document-specific subscriber overlaps generic Editor subscriber API | Inspect callers; remove or justify duplicate surface |
| `change/DocumentChangeBatch.kt` | Same class name as bounded `model/DocumentChangeBatch.kt`; legacy batch semantics differ | Migrate callers to canonical bounded transaction-preserving batch, then retire duplicate |
| `change/DocumentChangeProcessor.kt` | Same class name as `processor/DocumentChangeProcessor.kt`; older cursor/applier implementation | Keep one continuity/recovery-aware processor |
| `change/DocumentChangeSequencer.kt` | Separate atomic sequence allocator | Verify whether producer path needs it or stream generation/sequence owner supersedes it |
| `change/DocumentVersionValidator.kt` | Overlaps processor continuity/revision gate | Consolidate validation contract; avoid two acceptance authorities |
| `journal/JournalModels.kt` | Re-declares JournalCursor, JournalEntry and JournalRetentionPolicy already represented by dedicated files | Consolidate into dedicated canonical models |
| `model/DocumentTransaction.kt` | Competes with editor-api EditTransaction and committed-input boundary | Keep editor-api authoritative; map to protocol input without a second transaction owner |
| `model/DocumentVersion.kt` | Re-declares DocumentRevision and DocumentSequence from identity package | Retain one canonical identity definition |
| `model/TextEdit.kt` | Defines UTF-16 Int TextRange while editor-api canonical document ranges are UTF-8 byte offsets backed by Long | Do not pass through as canonical offsets; remove or explicitly isolate as a conversion-only type |
| `state/EditorInstanceState.kt` | Duplicates view-state fields owned by editor-api EditorSession | Do not create a second authoritative state model |
| `state/EditorStateStore.kt` | Creates a second StateFlow store contrary to the single EditorSession state-owner rule | Replace with read-only EditorSession projection or retire after caller migration |

The twelve paths were removed from the PR #644 branch after source inspection and repository code search found no production consumers outside the obsolete self-contained cluster. The old change processor/batch only referenced each other; current stream/recovery/journal consumers use model.DocumentChangeBatch and processor.DocumentChangeProcessor. No external imports were found for the duplicate document transaction/version/text-edit/state-store models. Their replacement/authoritative owners are listed above. The main branch remains unchanged until PR merge.

### 28.3 Canonical ownership decisions

1. `:editor-core:editor-api` remains the authority for document mutation, UTF-8 byte offsets, EditTransaction, committed result, snapshots and EditorSession state.
2. `:flow-event:flow-event-editor` owns protocol identities, committed event records, bounded streams, continuity checks, recovery coordination and journal contracts; it does not own document storage or a second editor state store.
3. The canonical batch/processor/revision types are the ones consumed by the current stream, dispatcher, journal and recovery path. The same-named `change/*` implementations must be treated as legacy candidates until references are migrated.
4. The exact source inventory records presence only. No path is marked compile-verified, integration-complete or test-verified by this audit.

### 28.4 Required next production work

- Verify the PR head tree remains exactly 128 Kotlin production files and the 128 ledger rows remain one-to-one.
- Keep absent Runtime owner classes represented as integration responsibilities, not fictitious Editor module files.
- Complete actual transaction producer wiring from editor-api commit results.
- Complete Runtime-owned Document/EditorInstance scope and subscription teardown.
- Complete durable Journal storage and payload retention.
- Complete Sora/DocumentProvider/FileWatcher reconciliation and save conflict wiring.
- Complete renderer visible-range consumption and parser/LSP cancellation propagation.
- Update the overall plan, this module plan, source map and README after each production batch.

### 28.5 Test-source gate

Editor test-source planning and implementation remain prohibited until all production paths have an explicit canonical/legacy/external disposition, all production responsibilities above are implemented, and the plan/source map are reviewed against the exact Git Tree. Build workflow repairs may continue independently when needed; they do not open the Editor test-source gate.


### 28.6 PR #644 cleanup result

The PR branch removes the twelve superseded paths from the 140-file main baseline. This leaves 128 Kotlin production files in the PR head. No test source was added. This cleanup does not establish build success; exact-head compilation remains pending and may only be run as build verification without creating Editor test sources.


## 29. Authoritative EditorDocument commit callback — 2026-12-15

The first production integration boundary has been added outside the Flow Event module:

- `EditorDocument.addCommittedTransactionListener` exposes an immutable `CommittedDocumentTransaction` after successful commit.
- `PieceTreeEditorDocument` publishes ordinary edit transactions with base-version UTF-8 byte edits and post-commit UTF-8 byte ranges.
- `EditTransaction` accepts optional transaction ID, operation ID and source EditorInstance ID. The document owner supplies a transaction ID when the caller does not.
- Undo/redo publish explicit full-replacement records because the current storage history API does not expose inverse edit payloads. Consumers must acquire a version-matched snapshot to resynchronize.
- The compact legacy `addChangeListener(EditResult)` remains for compatibility and must not be used as the authoritative Flow Event transaction source.

### Remaining work

1. Implement a Runtime-owned monotonic StreamGeneration registry and stream open/replacement lifecycle.
2. Construct DocumentChangeStream and DocumentChangeDispatcher from the source initial revision/sequence, then atomically register/replace the stream.
3. Connect a durable Journal implementation and payload retention owner; do not advertise InMemoryDocumentChangeJournal as durable.
4. Connect full-replacement and callback-overflow outcomes to DocumentSnapshotProvider, DocumentResyncCoordinator and consumer cursor rebasing.
5. Wire real renderer visible-range, parser/LSP, search/index, save/history, formatter/code-action and file/provider consumers.
6. Reconcile the legacy EditorEventHub coarse DocumentChanged path with the new exact transaction stream; keep coarse consumers until a call-site migration is complete.

This is a production contract increment only. No Editor test sources or test plans were added. Exact-head compilation is still pending.


### 29.1 Runtime bridge implementation status

The editor-runtime bridge now exists:

- `EditorDocumentCommittedTransactionSource` subscribes to `EditorDocument.addCommittedTransactionListener` before sampling the initial revision, buffers racing callbacks, and filters records already included in the sampled cursor.
- It maps editor-api document/version/origin/transaction/operation/editor-instance values to Contracts and Editor protocol identities. The committed document version is used as the per-document sequence because every successful content/history commit advances the document version exactly once.
- Callback admission is bounded. Overflow closes the source with a typed exception; no unbounded channel or silent drop is used.
- Over-budget inline edits and undo/redo are represented as full-replacement transitions and must be recovered from a version-matched snapshot.
- `EditorDocumentFlowEventBinding` owns the adapter job and source teardown. Graceful close drains the source queue; cancellation is an explicit separate operation.

Still pending: a Runtime-owned monotonic StreamGeneration registry, stream open/replacement seeded from source.initialRevision, dispatcher/journal construction, payload retention, snapshot/resync integration, and concrete consumers. Do not mark the Editor integration complete until these are wired and exact-head compile/acceptance evidence exists.


### 29.2 Stream generation allocation

`DocumentStreamGenerationAllocator` has been added to editor-runtime. It allocates a process-wide monotonic `StreamGeneration`, accepts the active stream generation as a replacement floor, and avoids unbounded per-document counter retention. The runtime owner must pass the current stream generation to `next(previous)`. Its default high-water mark is process-local; once a durable Journal is implemented, startup must restore the generation high-water mark from durable metadata before opening streams. This allocator does not itself create/register streams or own Journal lifecycle.


### 29.3 Full-replacement processor guard

The production `DocumentChangeProcessor` now short-circuits contiguous `DocumentChange.isFullReplacement` records: it records the required recovery revision/sequence, marks the consumer GAP_DETECTED and returns `PROJECTION_REQUIRES_SNAPSHOT` without calling `DocumentChangeApplier` or advancing the cursor. This is required for undo/redo and over-budget source transitions. Snapshot installation and cursor rebasing remain the runtime/consumer owner's responsibility.



## 30. Runtime producer lifecycle owner — 2026-12-15 (PR #644)

The concrete producer owner is implemented in `:editor-core:editor-runtime`, not in the Editor protocol module. It creates the callback source before reading its initial cursor, allocates a monotonic producer generation, seeds a bounded `DocumentChangeStream`, creates the dispatcher, registers/replaces through `DocumentStreamRegistry`, and starts exactly one `EditorDocumentFlowEventBinding`.

New external Runtime files:
- `EditorDocumentJournalFactory.kt`
- `EditorDocumentStreamRuntimeConfig.kt`
- `EditorDocumentStreamSession.kt`
- `EditorDocumentStreamRuntime.kt`

Replacement retires the previous callback collector and creates a strictly newer stream generation. Consumers must acquire a fresh version-matched snapshot before attaching to the replacement stream. Close stops and joins the producer before closing the stream and Journal. DRAIN timeout is surfaced as false and followed by IMMEDIATE stream closure.

The Journal factory is injection only. A null Journal means no journal; `InMemoryDocumentChangeJournal` is still VOLATILE. Durable storage/payload retention, snapshot/resync integration and concrete consumers remain incomplete. No Editor tests or test plans were added; exact-head compile remains unverified.



## 31. Editor consumer identity and resync compile correction — 2026-12-15

CI exposed that the Editor stream referenced `contracts.common.SubscriptionId`, which is not part of the canonical Contracts identifier set. Added `identity/DocumentConsumerId.kt` and changed `DocumentChangeStream` plus `DocumentConsumerRegistration` to use the Editor-domain registration identity. This avoids expanding shared Contracts with a stream-internal identifier.

The resync coordinator now explicitly returns the materialized result after its bounded recovery/timeout path. These source fixes are committed but remain unverified until exact-head workflow results are available. No test source or test plan was added.


## 32. Exact PR-head inventory refresh and Runtime owner checkpoint — 2026-12-15

The post-cleanup PR-head inventory is now **129** Kotlin production files. The 129th file is `identity/DocumentConsumerId.kt`, added because `SubscriptionId` does not exist in the shared Contracts identifiers and a document-stream consumer identity belongs to the Editor protocol. The exact Editor subtree SHA is `bbac90587e458ec63083d8be8715e3eae9c7f306` (`truncated=false`). The implementation ledger and source map now include the new file.

The four Runtime owner files under `:editor-core:editor-runtime` complete the first Runtime producer lifecycle tranche: open, strictly newer generation replacement, close and closeAll. They do not complete durable Journal storage/payload retention, consumer snapshot resync, concrete renderer/parser/LSP/search/save/file-provider hookups or legacy EventHub migration. All Editor production sources remain unverified until exact-head CI; no Editor test source or test plan was added.



## 33. Multi-document Runtime teardown hardening — 2026-12-15

`EditorDocumentStreamRuntime.closeAll` now performs deterministic DocumentId-ordered cleanup under `NonCancellable`. Per-document failures are reported and do not abort later teardown. Individual close preserves the original failure, attempts IMMEDIATE stream closure after DRAIN/close failure, closes the Journal, and removes the session in a guaranteed cleanup path. Exact-head compile remains pending; no Editor test source or test plan was added.


## Exact-head compile compatibility correction — 2026-12-15

The exact PR #644 workflow run **49445241008** (head `97792ceb9fc6e23f63b9d249075704e2a2e77479`) reached Kotlin compilation and failed because an existing `DefaultEditorFacadeTest.FakeDocument` implementation does not implement the newly added `EditorDocument.addCommittedTransactionListener` member. No test source was modified. The Editor API now supplies an explicit default implementation that throws `UnsupportedOperationException` for document owners that have not implemented committed-transaction notifications; production owners that support the Flow Event bridge must override it. This preserves source compatibility without silently returning a no-op subscription or claiming notification support. Re-run exact-head production verification before marking this correction complete. This is a compile-compatibility repair only; it does not open the Editor test-source gate.


## Editor snapshot provider integration — 2026-12-15 (PR #644)

The Android-independent `editor-runtime` now exposes a concrete `DocumentSnapshotProvider` on each `EditorDocumentStreamSession`. It acquires the authoritative `EditorDocument.snapshot()` lease, maps the snapshot version to both `DocumentRevision` and `DocumentSequence` using the same V→(revision V, sequence V) invariant as `EditorDocumentCommittedTransactionSource`, and rejects requests for another document, another stream generation, or a snapshot older than the requested recovery floor. The lease adapts bounded UTF-8 byte-range reads without joining the document into a String; it owns and closes only the immutable snapshot. The provider is retired when its producer session stops, preventing later acquisitions against a replaced generation. Projection-specific atomic installation and cursor rebase remain consumer-owned and are not fabricated here. Durable Journal storage remains deferred pending a real shared Storage transaction owner; PieceTree snapshots are immutable in-memory document roots, not a crash-consistent journal.


## Runtime consumer lifecycle integration — 2026-12-15 (PR #644)

The generic consumer owner is implemented in `:editor-core:editor-runtime`, outside the 129-file protocol tree:

- `EditorDocumentConsumerRuntime`: registers a consumer only when its installed projection cursor exactly matches the current stream head; owns consumer lookup and deterministic teardown.
- `EditorDocumentConsumerSession`: exposes the processor, registration, collection Job and Journal durability classification.
- `EditorDocumentConsumerRecovery`: bounded journal replay followed by snapshot recovery. It gates snapshot installation against the live committed stream head, rejects a stale acquired snapshot and retries acquisition within configured limits.
- `EditorDocumentConsumerRuntimeConfig`: explicit bounds for replay page entries/bytes, replay rounds, snapshot attempts and timeout.
- `EditorDocumentStreamSession.journal` is internal to the Runtime module; the producer runtime remains the sole Journal close owner.

This is generic recovery orchestration, not a concrete renderer/parser/search adapter. The projection owner must still provide an atomic `DocumentChangeApplier` and `DocumentSnapshotInstaller`. Journal durability/payload retention, real consumer adapters, file-provider/watch integration and legacy EventBus migration remain incomplete. No Editor tests or test plans were added; exact-head compilation is unverified.


## E3/E4 — consumer registration handoff fencing (2026-12-15)

The existing stream registration implementation now reserves consumers before Flow collection begins. This addresses the race where a document commit could occur after the caller sampled the stream head but before SharedFlow `onSubscription` attached the collector.

- Pending registrations are represented separately in `DocumentStreamState.pendingSubscriberCount`.
- A commit during the pending window advances the stream head and sets an explicit snapshot-required state; it is not emitted as if a collector had received it.
- The reserved collector may attach with a stale cursor only when the stream has recorded that gap.
- Consumer session teardown unregisters reservations cancelled before collector start.
- Stream DRAIN accounts for both pending and attached consumers.

This preserves the bounded/no-replay stream contract and delegates the missed range to the already wired Journal/snapshot recovery owner. It does not complete durable Journal storage or concrete projection adapters. No Editor test source or test plan was added.


## 9. Current audit delta — 2026-12-15 (PR #644)

- [x] Re-opened the live branch plan and audited `DocumentChangeJournal`, `JournalStorageAdapter`, `JournalRetentionPolicy`, `InMemoryDocumentChangeJournal`, `ChangePayloadStore`, and `ChangePayloadReference` contracts.
- [x] Confirmed volatile in-memory Journal does not retain/pin external payloads and is not durable.
- [ ] Implement crash-consistent storage only through a concrete storage owner; keep `JournalStorageAdapter` as an SPI until that owner exists.
- [ ] Complete payload lease retention/pinning/release semantics and quotas across journal append, checkpoint, eviction, and close.
- [ ] Wire concrete Renderer/LSP/Search/Save projections and real Sora/DocumentProvider/FileWatcher producers.
- [ ] Reconcile each completion against the production Git Tree and integration map before opening Editor test-source planning.

No production implementation or CI success is implied by this audit entry.


## E5 durable storage expansion — planned production map (2026-12-15)

The current Journal SPI plus process-local in-memory implementation does not satisfy crash durability. The next production increment is D-Journal and must implement the following separately-owned source units, not one monolithic adapter:

- `JournalRecordCodec`: versioned, bounded framing for immutable committed change metadata and edit payloads; validates lengths before allocation.
- `JournalStorageConfig`: validated directory, segment limits, retained-byte budget, checkpoint policy and durability mode.
- `JournalSegmentStore`: temp-write, flush, atomic segment publication, manifest update, bounded enumeration and deletion.
- `JournalRecoveryScanner`: reconstruct committed cursor/revision/sequence state, skip only explicitly uncommitted tail, surface corruption and unsupported schema.
- `DurableDocumentChangeJournal`: implement existing SPI with atomic batch append, cursor lookup, replay limits, checkpoint and retention floor.
- `JournalPayloadRetention`: lease ownership and release rules for external payload references.
- `DurableEditorDocumentJournalFactory`: runtime-owned construction and generation metadata coordination.

Do not label the journal DURABLE until record commit and generation metadata survive process death under the selected storage guarantees. No unbounded queue, unlimited retained payload, or silent drop is permitted. Concrete storage adapter and source-map closure are still pending; Editor test source gate remains closed.


### 2026-12-15 — Journal payload retention implementation delta

The exact PR #644 Editor protocol tree now contains 130 Kotlin production files (subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369`, `truncated=false`). `journal/ChangePayloadRetention.kt` defines the optional immutable payload pin contract; `InMemoryDocumentChangeJournal` now retains pins per accepted cursor and releases them on retention eviction and close, with rollback on failed/cancelled append. `PAYLOAD_UNAVAILABLE` is explicit. This remains a VOLATILE journal path: no durable codec, segment/manifest backend, recovery scanner or concrete storage-owned payload provider is implemented. No Editor test source or test plan was added.


### E5 dispatcher failure semantics — 2026-12-15

The dispatcher treats `PAYLOAD_UNAVAILABLE` as a committed-but-unjournaled failure. It does not publish the rejected batch to live consumers and marks the journal out of sync, preserving replay continuity. The current Editor protocol tree remains 130 Kotlin production files (subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369`).


### E5 closed-journal semantics — 2026-12-15

The volatile Journal now rejects replay after close, retains cursor metadata lookup for explicit closed-journal classification, while checkpoint lookup returns null, and causes the replay coordinator to request a snapshot with `JOURNAL_CLOSED`. This is required because close releases retained external payload pins. Current Editor subtree: 130 Kotlin sources (`f4726150247afd7b59526a6ca55813ae0924c369`).


### Cursor metadata after close — clarification

The journal may still resolve a cursor from its retained in-memory metadata after close; this does not authorize replay. `replayAfter` is the authoritative closed-state gate and returns `JournalReplayResult.JournalClosed`, while checkpoint lookup returns null. This lets the replay coordinator distinguish a closed journal from an expired cursor and fall back to snapshot recovery without exposing unpinned payload entries. Current Editor subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin blobs, `truncated=false`).


## Android committed transaction adapter compile correction — 2026-12-16 (PR #644)

The Android lifecycle adapter now constructs `EditorEventAdapter` with `documentId = dispatcher.documentId`, preserving the dispatcher/stream document identity invariant. The callback source now adapts through the existing `callbackFlowFromListener` function rather than an absent `CallbackFlowAdapter` class and uses the finite Core default capacity. This addresses compiler errors recorded on the prior PR head; compile verification at the updated head is pending. No Editor test source or test plan was added.
