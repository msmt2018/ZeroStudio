# Flow Event Editor — 编辑器增量事件与 Journal 模块开发计划及源码地图

> 状态：设计计划；不表示 Editor API 已实现。Gradle project：`:flow-event:flow-event-editor`。Package：`com.zerostudio.idea.flow.event.editor`。
> 默认 Kotlin/JVM 核心；只有确有 Android/Sora/Compose 类型边界时才引入 Android 依赖，优先把平台适配放在 flow-event-android。

## 1. 模块职责

Editor 模块定义文档实例、revision、增量变更、事务边界、Journal、光标/选择/视口状态和编辑器实例生命周期的事件模型与协调协议。它不保存权威文档全文、不替代编辑器 PieceTree/Rope/缓冲区、不定义通用 IDE 业务事件，也不把每次键击转换成无界全局广播。

核心原则：
- 文档内容通过 immutable delta/transaction 描述；大文本和完整快照通过文档存储/快照资源引用，不进入通用 Event payload。
- 每个 DocumentId 的 revision 单调递增；批量编辑在 transaction boundary 内原子提交。
- 消费端按 documentId + revision 检查缺口；发现版本跳跃时请求快照/resync，而不是猜测补齐。
- 光标、选择、viewport 属于可合并状态；内容修改、undo/redo、保存终态不可随意 conflation。
- Journal 记录编辑操作/版本与恢复点；持久化策略需与现有 editor storage owner 对齐。

## 2. 18 域映射

| 域 | Editor 专属责任 |
|---|---|
| 01 IDE 交互 | editor focus/blur、selection command 的跨模块事实；局部键鼠仍为 UI callback |
| 02 Editor | DocumentOpened/Closed、Delta、Transaction、Revision、Undo/Redo、Cursor/Selection、Viewport |
| 03 File/Workspace | 文件 URI 与 DocumentId 映射、外部修改冲突、rename/delete 后状态迁移 |
| 04 Build | Build/LSP 诊断引用 document revision；不执行构建 |
| 05 Terminal | 不拥有终端输出；只可承接 terminal editor/console 文本视图适配 |
| 06 Debugger | breakpoint/source location 与 revision 绑定，避免旧位置污染 |
| 07 Network | 远程文件加载/保存结果映射为 document operation；网络层仍独立 |
| 08 Storage | save checkpoint、snapshot reference、journal persistence contract |
| 09 Settings | editor config 变化通知及生效 revision；配置事实归 Contracts |
| 10 Plugin | editor extension 对 document change 的订阅释放 |
| 11 LSP | requestId + documentVersion；过期 diagnostics/completion 结果拒绝 |
| 12 Git | diff/status 对应保存基线与当前 revision |
| 13 Search | incremental search/index 更新基于 delta 和版本 |
| 14 AI | AI edit proposal 以 base revision + patch 交付；应用前验证冲突 |
| 15 Security | read-only/permission state；不得把敏感文档全文写入事件日志 |
| 16 Preview/Design | preview snapshot revision 和 source mapping |
| 17 Lifecycle | editor instance attach/detach，销毁时 Journal flush policy |
| 18 Collaboration | actor/source/revision、remote delta、conflict marker；不默认宣称 CRDT |

## 3. 源码地图（目标）

```text
flow-event-editor/src/main/kotlin/com/zerostudio/idea/flow/event/editor/
├── identity/      DocumentId.kt, EditorInstanceId.kt, Revision.kt
├── change/        DocumentChange.kt, TextEditDelta.kt, ChangeBatch.kt
├── transaction/  EditTransaction.kt, TransactionOrigin.kt
├── journal/       EditJournal.kt, JournalEntry.kt, JournalCheckpoint.kt
├── state/         CursorState.kt, SelectionState.kt, ViewportState.kt
├── lifecycle/     DocumentLifecycle.kt, EditorInstanceLifecycle.kt
├── sync/          RevisionGate.kt, GapDetector.kt, ResyncRequest.kt
├── external/      ExternalModification.kt, SaveConflict.kt
└── adapter/       EditorCoreAdapter.kt (仅在真实编辑器集成需要时)
src/test/           revision, delta, transaction, journal, resync, conflict tests
```

## 4. 版本、事务与 Journal 规范

- Revision 作用域为单文档，初始值、递增时机、溢出处理必须定义。
- Delta 坐标单位（UTF-16 code unit / code point / byte offset）必须明确，和编辑器底层索引一致；不允许混用。
- 多段 edit 必须定义坐标基准（原始文档或逐步变更后坐标）和稳定排序规则。
- Transaction commit 要么完整提交并生成一个 revision，要么无可见部分结果。
- Journal entry 必须记录 origin、operationId、baseRevision、resultRevision、编辑范围摘要；避免存储重复全文。
- Undo/redo 的逆操作、合并窗口、分组和远程操作策略显式定义。
- Journal flush、checkpoint、截断和损坏恢复由持久化 owner 执行；event bus admission 不等于落盘。
- 外部文件修改：比较 disk revision/hash 与 in-memory revision；保存前冲突可检测、用户决策可追踪；不能静默覆盖。
- Revision gap：停止应用后续增量，触发快照重同步；校验快照 revision 与后续 delta 连续。

## 5. Gradle 边界与协作

Editor 核心不依赖 Android；Contracts 可提供通用 Document/Workspace facts，但 Editor 定义高频增量和 revision 专属协议。Runtime 负责订阅域与生命周期，Android 负责平台回调。若某个 Sora/Android editor bridge 造成 Android 类型泄漏，拆 adapter 到 Android 模块；只有依赖图确有隔离收益才增加独立 Gradle library。

## 6. 测试与验收

覆盖随机 delta round-trip、UTF-16/换行/emoji/代理对边界、批量事务原子性、revision 单调、重复/乱序/缺失 delta、resync、undo/redo、journal replay/checkpoint、崩溃恢复、外部文件冲突、LSP stale response、AI patch base revision mismatch、协作并发冲突、超大文件增量内存边界。
测试必须基于真实编辑器索引单位；禁止只测 ASCII 小字符串。完成条件为 API/坐标语义评审、属性测试、压力测试、集成适配验证和 exact-head CI。