# Flow Event Editor — 编辑器增量事件、版本、事务与 Journal 开发计划 / 源码地图

> 规范来源：父计划第 3 节 02 Editor、03 File/Workspace 边缘情况、11 LSP、16 Preview、18 Collaboration；以及第 4–7、10–14 节。
> 状态（2026-12-15）：P1 生产协议基础实现中。Gradle 模块此前只有 build.gradle.kts；本轮新增 15 个生产 Kotlin 文件，测试源码仍按总体计划延后。Snapshot/Resync、持久化 Journal、真实 Document/Sora/FileWatcher adapter 与完整业务事件接线尚未完成。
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


---

## 15. 生产源码实施状态与当前源码地图（2026-12-15）

### 15.1 已落地生产源码（首批，15 files）

Gradle module：`:flow-event:flow-event-editor`  
Package root：`com.zerostudio.idea.flow.event.editor`

```text
src/main/kotlin/com/zerostudio/idea/flow/event/editor/
├── api/
│   ├── DocumentEventPublisher.kt
│   └── DocumentEventSubscriber.kt
├── model/
│   ├── DocumentVersion.kt
│   ├── TextEdit.kt
│   ├── DocumentTransaction.kt
│   ├── DocumentChange.kt
│   └── DocumentSnapshotDescriptor.kt
├── change/
│   ├── DocumentVersionValidator.kt
│   ├── DocumentChangeSequencer.kt
│   ├── DocumentChangeBatch.kt
│   └── DocumentChangeProcessor.kt
├── journal/
│   ├── JournalModels.kt
│   └── DocumentChangeJournal.kt
└── state/
    ├── EditorInstanceState.kt
    └── EditorStateStore.kt
```

### 15.2 已实现的协议约束

- `DocumentRevision` 与 `DocumentSequence` 分离；前者代表内容版本，后者代表文档变更流提交顺序。
- `TextRange` 明确使用 UTF-16 code unit 半开区间；不混用字节偏移或 code point。
- `DocumentTransaction` 的 edit 使用 beforeRevision 原始坐标，强制有序、非重叠、单次 revision 递增；消费者必须按倒序偏移应用或使用等价原坐标事务引擎。
- `DocumentChangeBatch` 保留每个事务边界，不把多事务合并成不可追溯编辑。
- `DocumentChangeProcessor` 对 revision/sequence gap 拒绝继续推进游标；游标只在原子 applier 成功后更新。
- `DocumentChangeJournal` 明确 append continuity、replay cursor 与 retention gap；`InMemoryChangeJournal` 仅进程内暂存，不具备崩溃持久性。
- `EditorStateStore` 只管理单个 EditorInstance 的 cursor/selection/viewport/focus；不把高频视图状态伪装成文档内容事件。
- Core publisher/subscriber adapter 使用独立强类型 Topic；事件 admission 不代表消费者处理 ACK。

### 15.3 尚未完成（不可标记为完成）

| 子系统 | 状态 | 下一阶段要求 |
|---|---|---|
| Snapshot provider / resync session | 未完成 | gap 检测、请求关联、超时/取消、版本校验、stale snapshot 拒绝、恢复失败状态 |
| Durable Journal | 未完成 | storage transaction SPI、原子记录/游标提交、完整性校验、retention/replay |
| Change merge / conflict resolution | 未完成 | 保留事务边界的可证明合并；定义 remote/external conflict |
| Document state / dirty / save | 未完成 | revision 对齐、save target/result revision、并发保存处理 |
| History / undo / redo | 未完成 | 与 transaction revision 一致，禁止伪造倒退版本 |
| EditorInstance registry/scope | 未完成 | 多实例共享 Document、视图状态隔离、dispose lease |
| Sora / DocumentProvider adapter | 未完成 | 真实 API 生命周期、post-commit 回调、取消和资源释放 |
| FileWatcher adapter | 未完成 | rename/delete/external modification、断线重连、冲突与 resync |
| Language / search / replace / format / diagnostics | 未完成 | requestId + documentVersion，过期响应 gate |
| Save / LSP / AI patch / Git conflict integration | 未完成 | expected revision、correlation、冲突拒绝和恢复路径 |
| 旧 EventBus 迁移 | 未完成 | 全仓调用点清单、逐调用点 owner/consumer 接线与删除条件 |
| Tests / benchmark | 按总体顺序延后 | 全部生产源码地图与计划实现完成后再新增测试源码；Benchmark 单独按模块计划推进 |

### 15.4 开发顺序锁定

1. 完成 Editor 所有生产源码地图和 API/协议设计。
2. 完成 Snapshot/Resync、Journal SPI、Document/EditorInstance state、adapter、history/save/language/search/diagnostics 等生产实现。
3. 将真实 Document engine、Sora、DocumentProvider、FileWatcher 和业务消费者接入；不以空接口或示例替代接线。
4. 同步本文件与总体计划的文件级状态。
5. 只有上述生产源码地图全部完成后，才开始新增 Editor 测试源码与测试流程规划。

本批不新增 `src/test` 文件，不以本地空跑或旧 SHA 的 CI 结果作为验收结论。


### 15.5 当前构建阻塞处理（2026-12-15）

- Flow Event Core 的重复 scope/sequence reclamation 声明已在 PR #640 修复；保留 `sequenceCounters + sequenceKeysByScope` 的 scope-owned 释放路径，删除旧的 `retainedSequences` 路径和重复构造参数。
- Sora Editor 的 `androidx.collection` 作为 API 依赖加入模块；11 个旧 R import 改为当前 module namespace 对应的 R 类。
- 这些修改尚待 PR #640 exact-head workflow 结果；不能标记为构建通过。


### 15.6 Android Lifecycle adapter 构建修复（2026-12-15）

- `LifecycleEventCollector` 仅持有 Lifecycle collection Job；删除无消费者的 AtomicBoolean 状态和错误构造参数，保留 repeatOnLifecycle 对活动区间的取消/重建语义。
- `:flow-event:flow-event-android` 增加 Runtime API 依赖，供公开的 EventDomain lifecycle extension 使用。
- 该修复待 PR #640 exact-head Flow Event/Editor Core workflow 验证。


### 15.7 AGP 插件仓库解析顺序（2026-12-15）

- Flow Event CI 在 Gradle 配置阶段无法解析 AGP 9.5.0，尚未执行任何 Editor/Kotlin 编译任务。
- AGP 9.5.0 官方兼容基线为 Gradle 9.6.0；当前 wrapper 已符合，不进行版本降级。
- 已将 Google Maven 前置到 pluginManagement repositories，等待 exact-head CI 验证插件 marker 解析。
