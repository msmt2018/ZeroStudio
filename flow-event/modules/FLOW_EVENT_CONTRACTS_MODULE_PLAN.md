# Flow Event Contracts — 18 业务域契约开发计划

> 文档职责：定义 Contracts 的业务语义、公共 API 边界、18 域覆盖、契约准入、兼容性、测试和实施顺序。真实源码文件逐项清单见 [FLOW_EVENT_CONTRACTS_SOURCE_MAP.md](./FLOW_EVENT_CONTRACTS_SOURCE_MAP.md)。
>
> Gradle project：:flow-event:flow-event-contracts
> Package root：com.zerostudio.idea.flow.event.contracts
> 核对基线：PR #644 base/main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`（2026-12-15）；核对日期 2026-12-15。
> 当前 PR 分支状态（2026-12-18）：20 个生产 Kotlin 文件（18 个领域聚合文件 + common/Identifiers.kt + common/ContractSchemaVersions.kt）和 1 个既有模块测试文件；尚未完成 18 域真实 Producer/Consumer 闭环及 exact-head Gradle/API 验收。schema registry 已集中当前 Topic 版本声明，但不代表 wire/source/binary compatibility 已通过。

## 1. 目标与边界

Contracts 定义 ZeroStudio 各业务域之间稳定、不可变、可审查的事件词汇。它回答“发生了什么、观察到了什么状态、哪个操作正在进行、最终结果是什么”，不执行事件所描述的业务操作。

Contracts 必须保持为 Kotlin/JVM API 模块，仅依赖 Core 中实际需要的稳定类型。Runtime 依赖 Contracts；Contracts 不能反向依赖 Runtime。

### 1.1 允许的内容

- 18 个业务域的 sealed event root、typed EventTopic 和不可变 payload。
- 稳定业务 ID、revision、有限状态枚举、错误分类和小型进度快照。
- 领域事件的 KDoc：事实发生时点、owner、scope、顺序、频率、隐私和兼容性。
- 领域之间真正共享且语义稳定的标识符类型。

### 1.2 禁止的内容

- EventBus、Hub、Domain、Subscription、Flow collector、dispatcher 或 CoroutineScope。
- Android Context、Activity、Fragment、View、Intent、WebView。
- Repository、数据库实体、Gradle task、Git object、PTY process、socket、AI SDK 类型。
- Throwable、任意 Any?、可变业务对象和大块文本/二进制 payload。
- 密码、token、cookie、Authorization、prompt、terminal output、完整文档正文和未经脱敏的网络头/URL。
- 高频 Editor delta、Terminal output、Build log、LSP stream、Profiler samples 的通用事件广播。
- 没有真实 producer/consumer 的占位事件类。

## 2. 契约语义分类

每个 public event 必须在 KDoc 中标记一个主语义：

| 类型 | 定义 | 命名建议 | 真实性要求 |
|---|---|---|---|
| Fact | 已经发生的业务事实 | Created / Opened / Committed / Changed | producer 在事实成立后发布 |
| State snapshot | 某时刻的状态快照 | State / Snapshot | authoritative state owner 仍是 Repository/Store |
| Progress | 某个 operation 的非终态进展 | Progress / ProgressUpdated | 必须有 operation/task/request identity |
| Command request | 请求另一个 owner 执行操作 | Requested / Request | receiver 可以拒绝，不能伪装成已完成事实 |
| Terminal outcome | 操作的最终结果 | Completed / Failed / Cancelled / Rejected / Partial | executor 确认后发布，单 operation 仅一个终态 |

规则：

- 不得将 request 命名为 Completed。
- 不得在业务操作成功前发布成功事实。
- State snapshot 不承诺保留每个中间状态。
- EventVersion / ContractRevision、Core EventSequence、Topic schemaVersion 是不同维度。
- CorrelationId/CausationId 只用于关联，不隐含顺序、授权、去重或 ACK。
- 取消与失败不同；Partial 不能压缩成 Completed。
- 事件 admission 成功不代表消费者已处理或业务已提交。

## 3. Topic 与 payload 规范

### 3.1 Topic

- 每个业务域保留稳定 typed Topic root。
- Topic ID 全局唯一，不得重用给不同 payload root。
- schemaVersion 只表示 Topic payload contract 版本，不代表业务对象 revision。
- 只有真实独立的 owner/兼容节奏才拆分 Topic。
- 不得为每个 event class 建一个 topic 以追求数量。

### 3.2 Payload

- Kotlin immutable data class / enum / sealed interface。
- 使用已有强类型 ID，避免裸 String 作为跨域身份。
- 字段必须有明确 absence/null semantics。
- 集合必须不可变且有界；大数据使用 ResourceId、cursor、range、page 或 stream handle。
- 不携带 Core 已有 Envelope/Metadata/Scope/Sequence 的重复副本。
- 不将 Throwable 放入 payload；使用 FailureCode 和安全的 bounded message。
- 不把时间戳当作排序 token；时间字段只有业务确有语义时才加入。

### 3.3 Scope 与生命周期

- Scope mapping 在 producer / Runtime adapter，不放在 Contracts 中。
- Payload 仅携带消费者独立识别目标 entity 所需的 ID。
- Scope 是路由过滤，不是权限控制。
- Domain-specific lifecycle 必须在所属 owner 结束时释放。
- 不得通过 payload 持有 UI 或平台对象。

## 4. Common identifiers

当前 common/Identifiers.kt 已包含强类型 ID、WorkspacePath、FailureCode、ProgressSnapshot 和 ContractRevision alias。详细类型列表与实际声明见 Source Map。

后续修改规则：

- 只有独立 owner/lifecycle 才新增 ID。
- 不创建重复的 Core EventId、EventSequence、ScopeId、TopicId 或 EventVersion。
- ContractRevision 目前映射 Core EventVersion；不得把它误用成 Core delivery sequence。
- WorkspacePath 只做词法 workspace-relative validation；真正 filesystem canonicalization、symlink containment 归 Workspace/File owner。
- ProgressSnapshot 需要校验非负 completed、total 合法性及 completed/total 一致性。
- FailureCode 必须保持稳定、可序列化语义（即使当前未启用序列化），不要暴露内部异常类名。

## 5. 18 个业务域契约范围

| # | Domain | 目前源码聚合文件 | 当前领域边界 |
|---:|---|---|---|
| 01 | IDE Interaction | interaction/InteractionEvents.kt | 跨模块导航、窗口、Dialog、Tab、Menu、Selection 事实；局部点击/hover/focus callback 不进入公共契约 |
| 02 | Editor | editor/EditorEvents.kt | Document lifecycle、dirty/save、EditorInstance lifecycle、coarse state；文本 delta/transaction/journal 属于 Editor |
| 03 | Workspace / File | workspace/WorkspaceEvents.kt | Workspace、File、FileOperation、Watcher、FileSystem、RecentFile、FileTree、Metadata |
| 04 | Project / Build | project/ProjectBuildEvents.kt | Project、Module、Build、Task、Gradle Sync、Dependency、Artifact、Compilation、Environment |
| 05 | Terminal | terminal/TerminalEvents.kt | Terminal/Session/Command/PTy/DeviceBridge lifecycle；原始 stdout/stderr 走专用 stream |
| 06 | Debugger / Profiler | debugger/DebuggerEvents.kt | Debugger、Breakpoint、Inspection、Profile batch、Runtime process、Memory pressure |
| 07 | Network | network/NetworkEvents.kt | Connectivity、HTTP request outcome、Transfer、WebSocket；凭据和正文禁止进入 payload |
| 08 | Storage | storage/StorageEvents.kt | Storage availability/operation、Cache、Snapshot；DB transaction 仍由 Repository 管理 |
| 09 | Settings | settings/SettingsEvents.kt | Preference mutation、snapshot、theme、configuration、feature flag |
| 10 | Plugin | plugin/PluginEvents.kt | Plugin、Extension、Capability、Provider、Service lifecycle；不暴露实例/ClassLoader |
| 11 | LSP | lsp/LanguageServerEvents.kt | Server lifecycle/capability、request outcome、diagnostics revision |
| 12 | Git | git/GitEvents.kt | Repository、Branch、Git operation、Stash；remote identity 脱敏 |
| 13 | Search / Index | search/SearchEvents.kt | Search lifecycle/result page、Index lifecycle、Symbol index change |
| 14 | AI Assistant | ai/AssistantEvents.kt | Conversation/Message、ToolCall、Approval、Agent、Model stream progress/outcome |
| 15 | Security / Notification | security/SecurityEvents.kt | Permission、Authentication、Security warning、Account/session、Notification |
| 16 | Preview / Design | preview/PreviewEvents.kt | Preview lifecycle、WebView navigation outcome、Design selection/property、resource |
| 17 | Application / Lifecycle | lifecycle/LifecycleEvents.kt | Application/Component/Resource lifecycle、System pressure、App mode |
| 18 | Collaboration | collaboration/CollaborationEvents.kt | Remote session、membership、presence、sync、remote document revision、conflict |

18 个领域是业务覆盖地图，不是一次性实现所有候选事件的任务清单。

## 6. 七个横切契约族的归属

| 横切族 | 归属 | 规则 |
|---|---|---|
| Account / Session | Security | 其他域只引用稳定 ID |
| Operation | 实际业务 executor 所属领域 | Runtime 只管理通用生命周期 |
| Resource | Workspace/File、Storage、Preview 或 Lifecycle | 资源 owner 决定释放 |
| Configuration / Feature Flag / Runtime Mode | Settings | immutable snapshot + revision |
| Telemetry Consent / Audit | Security / Privacy | 默认不带敏感值 |
| System Pressure / App Mode | Lifecycle / Runtime | 状态快照与事实分离 |
| Messaging / In-app Notification | Security / Notification | 不创建 ownerless CommonEvents |

## 7. 契约准入流程

新增或修改 public contract 前，PR 必须提供：

1. Domain owner 和 source module。
2. Producer call site，以及事实何时成为 authoritative。
3. 至少一个真实跨模块 consumer，或书面说明为何必须跨模块协调。
4. Topic、schemaVersion 和 Scope mapping。
5. Fact/State/Progress/Request/Outcome 分类。
6. 频率、burst、payload 大小、集合上限和专用 stream 决策。
7. Ordering boundary、是否要求每条事件或只需要 latest state。
8. Cancellation、failure、retry、terminal outcome 语义。
9. 隐私分类、脱敏规则和 diagnostics 限制。
10. Source/binary compatibility 影响与测试。

单一模块内部使用、局部 UI effect、Repository state、callback 和高频数据流优先保留原有 API。

## 8. Producer / Consumer 接入状态

当前 18 个 Topic root 已存在，但不能据此认定 18 个业务域接入完成。

当前已确认的 app-level integration：
- Settings：PreferenceManager → PreferenceFlowEventSink → SettingsEventBridge → SettingsTopics.events → IDEApplication consumer。旧 EventBus 仍并行保留；event payload 不含 preference value；overflow 时发送 revisioned snapshot。
- Network connectivity：ConnectivityMonitor → ConnectivityEventBridge → NetworkTopics.events → bridge subscriber / StateFlow → onboarding UI。先订阅后发布；listener 在 cancellation 时注销。
- 其余 16 域：当前 Contracts module plan 不提供真实 producer/consumer 闭环证据，应保持未接入状态。
- Runtime Request Registry 当前无真实业务调用点，不能因 RequestId 类型存在就认为 Request contracts 已有业务使用。

每个域的详细状态应在迁移 PR 中逐项更新，不能在 Contracts 计划里凭 Topic 声明打勾。

## 9. 测试策略

当前模块有一个 aggregate DomainTopicSubscriptionTest，覆盖：
- 18 个 Topic ID 唯一性。
- 每个 Topic 的 typed event 通过 Core 发布和订阅。
- WorkspacePath / ProgressSnapshot 代表性字段约束。
- 部分 failure/cancellation outcome 行为。

后续测试至少覆盖：

- Topic ID / schemaVersion / root payload 对应关系。
- Identifier 空值、格式、边界和路径遍历边缘。
- 合法/非法状态枚举和终态唯一性。
- Request/result correlation 和 OperationId identity。
- Progress monotonicity 与 total/completed 约束。
- Stale revision handling（仅适用领域）。
- Payload immutability / collection bounds / size limits。
- Secret / PII / prompt / terminal output redaction。
- Source compatibility、binary compatibility、下游 compile。
- Contracts → Runtime API dependency compile。
- 不应机械创建 18 个空 test file；按真实 invariant 聚合。

## 10. API compatibility

- 所有 public Kotlin declarations 都按 library API 管理。
- Topic ID、root event type、enum entry、构造器字段不能随意改名。
- Additive optional field 也要检查 Kotlin source compatibility、binary compatibility 和 downstream call sites。
- Breaking change 必须有迁移说明、版本策略和 consumer 更新。
- 不引入 serialization compatibility 承诺，除非明确批准序列化边界。
- Runtime 可以依赖 Contracts；Contracts 不得依赖 Runtime。

## 11. 实施阶段

| 阶段 | 工作 | 退出门槛 |
|---|---|---|
| C0 Baseline | 核对 Core API、18 topic IDs、source tree、Gradle dependency | source map 与 main Git tree 一致 |
| C1 Contract review | [~] 已对 18 个领域聚合执行字段边界审查：自由字符串标识符复用 common bounded validator；补充 networkType、previousBranchId、BuildState progress 和搜索分页范围边界。其余 per-field state invariant、Scope mapping、频率/负载预算和 schema evolution 仍待逐域关闭；common stable-ID validator 已统一拒绝 ISO control characters，NotificationChanged.actionId 也使用 bounded stable-ID 校验 | 所有 public type 有 owner/KDoc；不变量与兼容策略经审查；不把声明存在误标为集成/验收 |
| C2 Common validation | Identifier、WorkspacePath、ProgressSnapshot、FailureCode 边界测试 | focused tests 通过 |
| C3 Real integration | Settings、Network 首批接线审查；后续按实际业务迁移 Workspace/File、Project/Build | 双端 call-site + tests + app compile |
| C4 Domain batches | Terminal、Storage、Git、Search、Debugger、LSP、Plugin、AI、Security、Preview、Collaboration、Interaction | 仅真实需求接入，无 placeholder |
| C5 Compatibility | public API review、consumer compile、schema evolution | source/binary compatibility 记录完成 |
| C6 Release | exact-head Gradle check、docs/source map、parent plan 同步 | Definition of Done 满足 |

## 12. Definition of Done

- [ ] 每个 public event 都有 KDoc、主语义、owner、scope 和频率说明。
- [ ] 每个 Topic ID 唯一且 schemaVersion 经过审查。
- [ ] Producer 只在事实 authoritative 后发布。
- [ ] 至少有真实 consumer 或充分的跨模块协调理由。
- [ ] payload 不可变、有界、不含平台对象/密钥/大块数据。
- [ ] revision、correlation、ordering、cancellation 语义清楚。
- [ ] Progress / terminal invariants 有测试。
- [ ] 隐私与 redaction 规则已验证。
- [ ] Contracts tests 和下游 Runtime compile 在 exact head 通过。
- [ ] source map、Runtime plan、parent plan 同步。
- [ ] 无 placeholder 或 speculative public API。
- [ ] P0 迁移状态没有因新 Topic/bridge 而误报完成。

## 13. 文档维护

- 本计划维护语义和实施规范，不维护逐文件清单。
- [FLOW_EVENT_CONTRACTS_SOURCE_MAP.md](./FLOW_EVENT_CONTRACTS_SOURCE_MAP.md) 是当前文件事实的唯一地图。
- 文件只有在进入 main 后才标记为 Existing。
- Existing ≠ Integrated ≠ Accepted；源码存在、业务接入、测试通过是三个独立状态。


> **Production-first gate reaffirmed (2026-12-15):** Do not add or expand Contracts test source/planning until all Flow Event production source maps and production module plans are complete and reconciled. Existing test files are baseline inventory, not authorization for new test development. Settings and Network remain the only confirmed app-level domain bridge integrations; the remaining domains must not be marked Integrated without concrete producer/consumer evidence.

> **Contract documentation tranche (2026-12-15, PR #644):** Added event-level KDoc to the public payload declarations in `terminal/TerminalEvents.kt`, `ai/AssistantEvents.kt`, `network/NetworkEvents.kt`, `editor/EditorEvents.kt`, and `workspace/WorkspaceEvents.kt`. The comments identify the authoritative domain owner, separate routing scope assignment into Runtime adapters, and explicitly exclude raw terminal output, AI private content, network credentials/bodies, and editor/file contents. This is a documentation/contract-clarification tranche only: it does not establish producer/consumer integration, payload frequency limits, schema compatibility, or acceptance. The other 13 domain files remain pending the same source-level review; no test source or test plan was added.


## Payload declaration KDoc tranche — 2026-12-16 (PR #644)

Declaration-level KDoc was added to the public `data class` event payloads in the remaining 13 domain aggregates: Collaboration, Debugger, Git, Interaction, Lifecycle, Language Server, Plugin, Preview, Project/Build, Search, Security, Settings and Storage. Combined with the earlier Terminal, AI Assistant, Network, Editor and Workspace pass, all 18 domain aggregate files now have KDoc on their public data-class payload declarations. The descriptions record the authoritative domain producer and domain-specific content exclusions/bounded-resource semantics. This is documentation coverage only: it does **not** close C1 semantic review (per-field invariants, scope mapping, cadence/burst bounds, schema compatibility and verified call-sites remain to be audited), nor does it mark any additional domain Integrated, Tested or Accepted. No test source or test planning was introduced.

> **Public contract declaration documentation audit (2026-12-17, PR #644; audit reference head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** Added KDoc to all 18 domain `*Topics` objects and every public enum declaration, complementing existing public payload KDoc coverage. Added stable-identifier KDoc for the 32 common ID value classes and clarified the Settings/Connectivity app bridge ownership boundaries. This closes declaration-level documentation coverage only; it does not close per-field invariants, scope mapping, cadence/burst limits, payload bounds, privacy, compatibility, producer/consumer call sites, integration, tests, or acceptance. No test source or test plan was added.

## 14. Public declaration documentation checkpoint — 2026-12-17

All 18 aggregate topic objects and all public enum declarations now have declaration-level KDoc. The 32 common ID value classes also document opaque identity and the absence of authorization semantics. This completes the documentation subtask only; C1 remains open until each public payload field, scope mapping, event cadence/burst bound, payload bound, privacy rule, schema compatibility and real producer/consumer pair is audited. No additional test planning or test source was introduced.


## Contracts field-boundary production audit — 2026-12-17 (PR #644)

Reviewed all 18 aggregate production event files and the shared identifier definitions. Existing non-blank string identifier checks now use the common bounded validator (maximum 256 characters) rather than unbounded string acceptance. Added bounded validation for optional network type labels and previous Git branch IDs; aligned the non-event `BuildState` progress snapshot invariant with the corresponding build lifecycle contract; added overflow protection to search result page offset/count ranges. Field KDoc clarifies document revision optionality, workspace-relative path semantics, terminal output chunk metadata, storage capacity/usage sampling, transport sets, diagnostics count-only semantics, pressure severity and aggregate collaboration progress.

This closes only a bounded-input/selected-invariant source slice of C1. It does not establish complete field-by-field state-machine semantics, producer/consumer integration, Scope mapping, event cadence/burst budgets, privacy review, schema compatibility or acceptance. No test source or test plan was added.


## 15. Field semantics and identifier hardening — 2026-12-17

- [x] All 18 domain aggregates received a field-level KDoc pass for stable string identifiers and non-obvious reference/revision/progress/count fields.
- [x] `requireStableId` now enforces non-blank, maximum-256-character and no-ISO-control-character constraints.
- [x] Optional `NotificationChanged.actionId` uses the same bounded stable-ID validator as required action identifiers.
- [x] `ConnectivityChanged` rejects disconnected snapshots that advertise Internet capability or validation; platform network labels are bounded and reject control characters.
- [x] Defensive collection ownership for `ConnectivityChanged.transports` is implemented with an `EnumSet` snapshot and unmodifiable view.
- [ ] Identifier canonicalization, all remaining domain state invariants, Scope mapping, rate/burst budgets, privacy and schema evolution remain open review items.
- [ ] No tests were added or planned; C1 remains partial until all remaining source-map gates are closed.

## 15. Defensive collection ownership tranche — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- `ConnectivityChanged.transports` is copied into an `EnumSet` at construction and exposed through an unmodifiable set.
- The caller's mutable input set can no longer mutate an event after construction; consumers cannot mutate the published set through a Java/Kotlin cast.
- The public value surface is preserved at source level with named constructor arguments/defaults, destructuring operators, `copy`, structural equality/hash code and data-class-style string representation.

The remaining C1 review is unchanged for all other open dimensions: complete domain state invariants, Scope ownership/mapping, cadence and burst budgets, payload bounds, privacy/redaction, schema evolution and source/binary compatibility. This tranche adds no test source or test plan.

## 16. Current Contracts production status — 2026-12-18

C1 remains partial. Defensive ownership of the Network transport collection is now source-implemented; the remaining domain state-machine invariants, producer/consumer evidence, Scope mapping, rate/burst and payload budgets, privacy/redaction, schema evolution and source/binary compatibility still require review. Existing test inventory remains unchanged; no test source or test plan was added.

## 17. Connectivity snapshot invariant — 2026-12-17

C1 source hardening now enforces the KDoc rule that `ConnectivityChanged.networkType` may be populated only when exactly one transport is present. The app bridge uses `singleOrNull()`, so its current producer follows the invariant. The transport set remains authoritative for multi-transport snapshots. This closes only this specific network-field invariant; it does not close the remaining per-domain state machine, Scope, cadence/burst, privacy, compatibility or integration gates. No tests or test planning were added.

## 18. Topic schema version baseline — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- [x] All 18 aggregate *Topics.events declarations explicitly specify schemaVersion.
- [x] Seventeen topic roots explicitly pin schema version 1.
- [x] NetworkTopics.events retains its pre-existing schema version 2; no downgrade or implicit version reset was made.
- [x] Define and document the conservative compatibility policy for additive versus breaking payload changes (see the 2026-12-18 schema evolution section); runtime serializer/consumer compatibility evidence remains open.
- [ ] Verify source and binary API compatibility against the pinned Kotlin compiler and downstream modules.
- [ ] Identify authoritative producer/consumer call sites before approving any future schema migration.

Explicit topic version declarations establish a baseline only. They do not imply that serialization, persisted-event migration, cross-process wire compatibility or all 18 domain integrations exist. C1 remains partial. No test source or test plan was added.


## 14. Canonical schema-version registry — 2026-12-18

Added `common/ContractSchemaVersions.kt` as the single compile-time source for the 18 aggregate Topic schema versions. All 18 Topic declarations now reference their named constant; 17 remain version 1 and Network remains version 2. A schema bump must be deliberate and accompanied by producer/consumer compatibility review. The registry does not implement serialization or migration and does not close C1 compatibility acceptance. Contracts production inventory increases from 19 to 20 Kotlin files. No tests or test plans were added.


## Schema evolution compatibility policy — 2026-12-18

**Policy baseline; compatibility acceptance remains open.**

1. Every public payload shape or semantic change must be reviewed against the current `ContractSchemaVersions` constant for its Topic. A change must never silently reuse a schema version for a different payload meaning.
2. Field removal/rename, type change, requiredness change, enum semantic reinterpretation, invariant tightening that rejects previously valid payloads, and changed ordering/identity semantics are treated as incompatible and require an explicit version increment.
3. An additive optional/defaulted field is not automatically compatible. It may retain the current version only after the actual serialization format is identified and unknown-field behavior, default handling and every real consumer are verified. No serializer is currently established by the schema registry itself.
4. A schema increment is necessary but not sufficient: producer and consumer migration order, mixed-version behavior, persisted-event handling (if introduced), and rollback strategy must be documented before release.
5. The current integer `EventTopic.schemaVersion` is a local contract identity/check, not a wire protocol version, serialization guarantee or migration engine. The 17×1 / Network×2 baseline remains declaration-only until source/binary and producer/consumer verification completes.

This policy closes the documentation baseline for schema evolution, not the C1 acceptance gate. Real producer/consumer call sites, per-domain state invariants, Scope mapping, cadence/burst and payload bounds, privacy/redaction and exact compiler/API compatibility remain open. No test source or test plan was added.


---

## 2026-12-19 — Contracts 架构拆分实施记录

- 将 18 个领域聚合文件中的 sealed Event root 与 Topic object 拆分为独立 `*Topics.kt`；原 `*Events.kt` 仅保留事件、状态和领域枚举。
- 将单体 `common/Identifiers.kt` 拆分为 15 个职责明确的 common 文件；Core 已拥有的 EventVersion 通过 `ContractRevision` typealias 引用。
- 新增 `DomainContractCatalog`，静态索引 18 个领域的 Topic、Schema、主/允许 Scope、DeliveryMode、ReliabilityLevel、payload budget、PrivacyTier 与禁止内容摘要。
- 补充 18 域事件族和强类型 ID：Interaction Tab/Panel/Focus/Toolbar、Editor read-only/language/encoding、Workspace external conflict、Debugger stack frame/sequence range、Network retry/auth、Storage database/quota、Settings reset/appearance、LSP diagnostic entry、Git file-status/diff summary、Search workspace scan、AI model-context、Security trust/certificate、Lifecycle process importance 等。
- 强化 WorkspacePath 词法边界、FileChanged move/rename previousPath 必须不同、ConnectivityChanged 断网状态全零、搜索分页和序列区间防溢出、状态机终态一致性。
- 新增 CommonTypes、DomainCatalog、NetworkConnectivity、DomainStateMachine、ContractPrivacyReflection 测试；保留既有 DomainTopicSubscription Core 路由集成测试。
- E1–E9 未创建；专属 ID 也不提前保留为死值类。
- 新架构与源码地图已同步到 `FLOW_EVENT_CONTRACTS_ARCHITECTURE_AND_PLAN.md` 和 `FLOW_EVENT_CONTRACTS_SOURCE_MAP.md`。

**当前状态：** 代码结构与文件地图已落地；等待 exact-head `:flow-event:flow-event-contracts:test :flow-event:flow-event-contracts:check` 结果。下游 producer/consumer 联调与 ABI 冻结仍未完成。
