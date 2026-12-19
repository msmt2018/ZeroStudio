# ZeroStudio Flow Event Contracts — 完整架构设计与开发计划

> Gradle：`:flow-event:flow-event-contracts`
> Package：`com.zerostudio.idea.flow.event.contracts`
> 配套源码地图：[FLOW_EVENT_CONTRACTS_SOURCE_MAP.md](./FLOW_EVENT_CONTRACTS_SOURCE_MAP.md)
> 本文定义契约边界与验收策略；源码存在不等于业务接入、CI 通过或 ABI 冻结。

## 1. 模块定位

Contracts 是 Core 之上的纯 Kotlin/JVM 共享语言契约层。它定义跨模块事实、只读状态快照、进度/协同/终态事件、稳定业务身份、Schema 版本与领域治理元数据。

唯一生产依赖为 `api(project(":flow-event:flow-event-core"))`；测试仅使用 JUnit。禁止 Android SDK、Compose、Runtime、Editor、Repository/Database、网络客户端、Git/PTY/LSP/AI SDK、反射/DI 框架及序列化运行时依赖。

### 1.1 负责

- 18 个 IDE 业务域的 typed Event roots、Topics、immutable payloads 与独立 State snapshots。
- 业务 ID、WorkspacePath、ContractRevision、FailureCode、Severity、ProgressSnapshot、SequenceRange、ByteQuantity。
- Topic schema registry、delivery/reliability/privacy/size policy 与 DomainContractCatalog。
- 构造期不变量、集合防御性快照和稳定 KDoc。

### 1.2 不负责

- 不创建 Flow/StateFlow/SharedFlow/Channel，不持有 CoroutineScope/Job，不调度线程。
- 不作为 Repository、Cache、Settings Store 或文档权威状态存储。
- 不承载 Editor 字节级 delta、Terminal 输出、Build log、LSP 消息、Profiler 样本或 AI token 正文。
- 不持有 Android/UI/IO/PTY/socket/数据库对象、回调、Throwable 或可变业务对象。
- 不绑定 JSON/Protobuf 等序列化格式，不提供权限授权。

## 2. 依赖方向

```text
flow-event-core
      │ api
      ▼
flow-event-contracts
      ├── flow-event-runtime
      ├── flow-event-editor
      └── flow-event-android
```

Core 不得依赖 Contracts；Contracts 不得反向依赖 Runtime、Editor、Android 或业务模块。不得复制 Core 已定义的 Event、EventTopic、EventId、EventSequence、EventVersion、CorrelationId、CausationId、ScopeId、EventOrigin、EventMetadata、EventEnvelope。

## 3. 五类契约语义

| Kind | 语义 | 是否 Event | 约束 |
|---|---|---:|---|
| FACT | 权威状态迁移完成后的不可变事实 | 是 | 不得将请求伪装为已完成事实 |
| STATE | 最新只读状态快照 | 否 | 由 StateFlow 持有；允许合并中间态 |
| PROGRESS | 耗时操作的单调进度 | 是 | 必须关联 Operation/Task/Request；终态不可被进度覆盖 |
| COORDINATION | 跨域协同请求/通知 | 是 | 不构成 RPC、ACK 或授权保证 |
| TERMINAL_OUTCOME | 唯一不可变最终结果 | 是 | 不得静默丢弃或被进度合并覆盖 |

事件 admission 不代表消费者已处理，更不代表业务事务已提交。状态快照不保证每个中间状态均被观察。

## 4. 四个独立身份/版本维度

| 维度 | 类型 | 用途 |
|---|---|---|
| 事件实例 | Core `EventId` | 单次事件唯一身份 |
| 分区投递序列 | Core `EventSequence` | 单个 Topic/Scope/Mode 分区内顺序 |
| 业务状态修订 | Contracts `ContractRevision = EventVersion` | 聚合实体状态修订 |
| 契约结构版本 | `ContractSchemaVersions.*` | Topic payload 结构兼容版本 |

禁止跨维度比较或复用。

## 5. 隐私分级

- `PUBLIC_STRUCTURAL`：结构枚举和低基数计数，可进入通用诊断。
- `OPAQUE_IDENTIFIER`：不透明有界 ID，仅可作为 trace 属性，禁止高基数 metric label。
- `LEXICAL_LOCAL`：工作区相对词法路径/有限平台标签，需脱敏与同意策略。
- `SENSITIVE_EXCLUDED`：正文、凭据、PII、Prompt、查询词、命令输出等，不得进入 Contracts 字段。

## 6. 18 个核心业务域

| Domain | Topic ID | 主 Scope | 关键负载边界 |
|---|---|---|---|
| interaction | `zerostudio.interaction.events` | WINDOW | Action/Navigation/Window/Dialog/Tab/Menu/Selection；无 UI handles |
| editor | `zerostudio.editor.events` | DOCUMENT | 文档生命周期/dirty/save/read-only/language/encoding；无正文和 delta |
| workspace | `zerostudio.workspace.events` | WORKSPACE | Workspace/File/Watcher/FileSystem/FileTree；仅相对词法路径 |
| project | `zerostudio.project-build.events` | PROJECT | Project/Module/Build/Task/Sync/Artifact/Environment；无构建日志 |
| terminal | `zerostudio.terminal.events` | TERMINAL_SESSION | Terminal/Session/Command/PTy/DeviceBridge；输出仅 ResourceId 引用 |
| debugger | `zerostudio.debugger.events` | DEBUG_SESSION | Debugger/Breakpoint/Inspection/Profile batch/Process；无变量或内存正文 |
| network | `zerostudio.network.events` v2 | APPLICATION | Connectivity/HTTP/Transfer/WebSocket/Auth；无 URL/Header/Cookie/Token/Body |
| storage | `zerostudio.storage.events` | APPLICATION | Availability/Operation/Cache/Snapshot/Quota；无 SQL values/handles |
| settings | `zerostudio.settings.events` | APPLICATION | Preference/Configuration/Theme/FeatureFlag；不携带设置原值 |
| plugin | `zerostudio.plugin.events` | PLUGIN | Plugin/Extension/Capability/Provider/Service；无实例/ClassLoader |
| lsp | `zerostudio.language-server.events` | LANGUAGE_SERVER | Server/Request/Diagnostics；结果必须关联 document revision |
| git | `zerostudio.git.events` | PROJECT | Repository/Branch/Operation/Stash/Diff summary；无 remote credentials/diff text |
| search | `zerostudio.search.events` | WORKSPACE | Search/Index/Page/Symbol/Scan；结果通过 ResourceId 引用 |
| ai | `zerostudio.assistant.events` | SESSION | Conversation/Message/Tool/Approval/Agent/Stream；无 Prompt/Completion |
| security | `zerostudio.security.events` | ACCOUNT | Permission/Auth/Warning/Notification/Trust/Certificate metadata；无 secrets/PII |
| preview | `zerostudio.preview.events` | CUSTOM | Preview/Navigation/Design/Resource；无 WebView/DOM/private URL |
| lifecycle | `zerostudio.lifecycle.events` | APPLICATION | Application/Resource/Component/Pressure/AppMode；无 Android objects |
| collaboration | `zerostudio.collaboration.events` | SESSION | Remote session/Membership/Presence/Sync/Revision/Conflict；无 CRDT/OT body |

Scope allow-list、DeliveryMode、ReliabilityLevel、软负载预算、PrivacyTier 和禁采内容摘要由 `DomainContractCatalog` 统一声明。目录只声明治理策略，不替代 Runtime 授权或强制执行。

## 7. 构造与互操作规范

- Event 为不可变 public data class；含集合的事件必须使用防御性复制与不可变包装。
- State 快照独立于 Event，不实现 Event。
- 业务身份使用 common 强类型 ID；不以裸 String 混用不同 ID 语义。
- ID 拒绝空白、超过 256 字符和 ISO 控制字符；不静默 trim/normalize。
- WorkspacePath 拒绝绝对路径、盘符前缀、`..` 段、控制字符和超过 4096 字符；它不是 realpath/symlink 安全检查。
- 数值区间必须使用减法形式先验防溢出；不得先执行可能溢出的加法。
- Kotlin value class 若进入 Java 生产边界，需通过明确的 Java 适配器或静态工厂处理 mangling/构造约束。

## 8. Schema 与兼容

新增安全默认可选字段需审查 source/ABI；删除/重命名字段、改变类型、收紧不变量、改变枚举语义或默认 Scope 均为破坏性变更，必须递增对应 `ContractSchemaVersions.*` 并迁移所有 producer/consumer。新增 sealed subtype 要求消费端复核穷尽 `when`。

## 9. 拓展门禁 E1–E9

Command/Clipboard、Test/Coverage、Toolchain、App Update/Install、Consent/Entitlement、Accessibility/Locale、Device/Logcat、Backup/Recovery、Refactoring/Diff 为条件性扩展。只有仓库存在真实 producer 和 consumer 时才创建对应源码、类型、Topic 或 Schema；未启用扩展的专属 ID 也不提前保留为死值类。

## 10. 测试与验收

```bash
./gradlew :flow-event:flow-event-contracts:test :flow-event:flow-event-contracts:check
```

核心测试必须覆盖：
1. 18 个 Topic ID 唯一、Schema 对齐、Catalog 全覆盖、Scope allow-list 合法、预算为正。
2. 18 个 Topic 经 InMemoryEventBus 的类型化发布/订阅。
3. ID、WorkspacePath、ProgressSnapshot、SequenceRange、ByteQuantity 边界。
4. ConnectivityChanged 集合不可变与断网全零不变量。
5. FAILED/CONFLICT/PROGRESS/COMPLETED/UNAVAILABLE/EXITED 等状态机联动。
6. Event 与 State 字段反射隐私守门：禁止 Any/Object、Throwable、File/Path、Android 类型和具体可变集合。
7. 下游 Runtime/Editor/Android compile 与 API/ABI 基线。

## 11. 实施阶段与当前状态

- **P1 Common foundation**：已拆分 15 个 common 文件，建立 18 域 Catalog；待 exact-head test/check。
- **P2 18-domain contracts**：18 个 Topic 文件与 18 个 Event 文件已分离；仍需逐域校对所有字段/KDoc/不变量及兼容性。
- **P3 Guard tests**：6 个核心测试文件已存在；待 exact-head test/check 结果和反射守门结果。
- **P4 E1–E9**：未启用，按真实 producer/consumer 门禁执行。
- **P5 downstream/ABI**：尚未完成；需联合编译和 ABI 基线。

**Schema 当前版本：** v2：INTERACTION、WORKSPACE、PROJECT_BUILD、TERMINAL、DEBUGGER、NETWORK、STORAGE、SETTINGS、PLUGIN、GIT、SEARCH、ASSISTANT、SECURITY、PREVIEW；v1：EDITOR、LANGUAGE_SERVER、LIFECYCLE、COLLABORATION。提升版本是因为本轮对已有 payload 字段类型/不变量做了破坏性收紧。

**当前验收状态：源码重构进行中；不标记 P1–P3 Accepted，不宣称 CI 通过，不宣称 ABI 冻结。**
