# ZeroStudio main 分支源码进度与源码地图审计

> 审计日期：2026-12-12  
> 审计分支：`main`  
> 精确 HEAD：`8a6ef752b95da1387a72390a54809f9dbc2ef4b5`  
> 最新提交：`docs(actions): distinguish completed and pending main CI runs`  
> 范围：Editor Core 主线模块、源码/测试文件清单、Gradle include、相关上游集成来源及当前 CI 证据。  
> 规则：Git Tree 证明文件存在；Gradle include 证明项目被注册；两者都不证明功能接线、构建通过或设备验收。

## 1. 总结

main 已将 Editor Core 从原先 27 个 Gradle project 物理收敛为 11 个目标 project。这个迁移已经体现在当前 main 的 `settings.gradle.kts`、`editor-core/` 目录和源码树中，不再是“仅在迁移分支提交”。

但模块收敛只是源码/Gradle 布局迁移，不是功能完成。当前实现仍明显集中在 Piece Tree 文档基础、公共 API、部分分页状态、LSP4J 生命周期以及 Sora 过渡宿主；I/O、恢复、编辑运行时、呈现、工具链和原生 Compose 编辑器仍有大量空缺。

## 2. 当前 11 个模块的物理源码盘点

统计口径：当前 HEAD Git Tree 中各模块 `src/main/(java|kotlin)` 与 `src/(test|sharedTest|androidTest)` 下的 Kotlin/Java 文件。README、Gradle 文件、资源和生成目录不计入生产 Kotlin/Java 文件数。

| 当前 Gradle project | 生产 Kotlin/Java | 测试 Kotlin/Java | 当前源码事实 |
|---|---:|---:|---|
| `:editor-core:editor-api` | 42 | 30 | 公共契约层；有较多模型、文档、输入、语言、布局、LSP、文本边界 API 与契约测试 |
| `:editor-core:document-engine` | 22 | 29 | Piece Tree 底层、document model、storage adapter、revision、transaction、snapshot lease 等基础实现 |
| `:editor-core:document-paging` | 3 | 2 | PieceTreePageCache 与 paged-document state/state machine；尚非完整全局 Long-byte 分页系统 |
| `:editor-core:document-io` | 0 | 0 | Scaffold；目前无 Kotlin/Java 生产实现或测试 |
| `:editor-core:editor-runtime` | 3 | 1 | 当前仅 EditorDomainEvent、EditorEventBus、EditorEventHub 等事件适配源码；session/command/input 运行时尚无生产源码 |
| `:editor-core:editor-presentation` | 0 | 0 | Scaffold；layout/viewport/rendering/decoration 尚无 Kotlin/Java 生产源码 |
| `:editor-core:editor-tools` | 0 | 0 | Scaffold；search/diff 尚无 Kotlin/Java 生产源码 |
| `:editor-core:editor-language` | 1 | 1 | 目前只有 DocumentSymbolResolverImpl 路由实现；不是完整 Tree-sitter/ATS 语言引擎 |
| `:editor-core:editor-lsp` | 15 | 4 | LSP4J session、client transport、document sync 与 server registry 等实现；端到端能力仍需验证 |
| `:editor-core:editor-core` | 3 | 1 | SoraCodeEditor、SoraCodeEditorState、EditorLineIndex；当前是 AndroidView 过渡宿主 |
| `:editor-core:sora-editor` | 298 | 13 | 大型 Sora 上游源码/适配边界，必须与新 Compose 宿主及公共 API 隔离 |

合计：**387 个生产 Kotlin/Java 文件、82 个测试 Kotlin/Java 文件**。该数字不代表 387 个功能均已接线，也不代表 82 个测试已通过。

## 3. 当前源码地图（main 实际路径）

### 3.1 文档模型与 Piece Tree

- `editor-core/document-engine/src/main/java/x/github/module/piecetable/`：Piece Tree/RB Tree、buffer、snapshot、builder、slice 与基础数据类型。
- `editor-core/document-engine/src/main/kotlin/com/zerostudio/idea/editor/document/model/`：
  - `DocumentCoordinateBridge.kt`
  - `DocumentDirtyTracker.kt`
  - `DocumentRevisionState.kt`
  - `DocumentSnapshotLeaseRegistry.kt`
  - `DocumentTransactionCoordinator.kt`
- `editor-core/document-engine/src/main/kotlin/com/zerostudio/idea/editor/document/storage/`：
  - `PieceTreeDocumentBuffer.kt`
  - `PieceTreeDocumentFragmentServer.kt`
  - `PieceTreeDocumentSnapshot.kt`
  - `PieceTreeEditorDocument.kt`
  - `PieceTreeUtf8CoordinateIndex.kt`

判断：Piece Tree 和 revision/transaction/snapshot lease 代码已存在；但 `PieceTreeEditorDocument` 仍是 storage 包中的 owner，DocumentTransactionCoordinator 尚未成为所有公共修改路径的唯一 mutation gateway；snapshot acquisition 仍需全面接入 lease registry。fragment server 仍在 document-engine，尚未与 paging cache 合并为唯一 cache/lease owner。

### 3.2 分页

- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/document/paging/PieceTreePageCache.kt`
- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentEngineState.kt`
- `editor-core/document-paging/src/main/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentStateMachine.kt`

判断：当前有固定窗口缓存和 generation-fenced state machine；不能据此宣称全局 64-bit byte page index、fragment lease、预取/淘汰、跨页 UTF-8/CRLF 和超长行处理已经完成。

### 3.3 公共 API

- 根路径：`editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/`
- 已覆盖 command、document、encoding、engine、extension、facade、features、input、language、layout、lsp、model、session、textboundary、widget 契约。
- API/contract 文件存在，不等同于实现模块已有对应 runtime，也不等同于行为验证通过。

### 3.4 运行时、呈现、工具与语言

- `editor-runtime` 当前只有 `event/EditorDomainEvent.kt`、`event/EditorEventBus.kt`、`event/EditorEventHub.kt`；session、command、IME/input pipeline 尚未落地。
- `editor-presentation` 和 `editor-tools` 当前没有 Kotlin/Java 生产源码。
- `editor-language` 当前只有 `analysis/symbol/DocumentSymbolResolverImpl.kt`。Gradle 已应用 Grammar-Kit convention plugin，但当前 Git Tree 未发现 `editor-core/flex/` 语法输入文件；生成器接入不代表语言 grammar 已提供。
- `editor-lsp` 当前 15 个生产文件位于 `com/zerostudio/idea/editor/lsp/`，包括 session、client、transport、sync 和 server definition/registry；仍需验证完整 feature facade、WorkspaceEdit 原子执行、workspace lifecycle 和重启/取消策略。

### 3.5 Compose 宿主与 Sora 边界

- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/compose/SoraCodeEditor.kt`
- `SoraCodeEditorState.kt`
- `EditorLineIndex.kt`

当前宿主使用 AndroidView 承载 Sora CodeEditor，属于过渡集成。最终目标仍是原生 Jetpack Compose 输入、布局和绘制，不允许将 AndroidView/Sora CodeEditor 标记为最终架构。100 MiB 路径只能传递版本绑定的有界窗口，不得把整份文件传入 Sora。

## 4. 11 模块合并映射

| 目标模块 | 原模块来源 |
|---|---|
| document-engine | document-model + document-storage + piecetable |
| document-paging | document-paging + paged-document-engine |
| document-io | document-io + document-recovery |
| editor-runtime | editor-model + editor-event + editor-command + editor-input |
| editor-presentation | editor-layout + editor-viewport + editor-rendering + editor-decoration |
| editor-tools | editor-search + editor-diff |
| editor-language | editor-language + editor-language-ats + editor-treesitter + editor-analysis |
| editor-lsp | editor-lsp + editor-lsp-client + editor-lsp-model |
| editor-core | editor-compose |
| editor-api | 保持独立 |
| sora-editor | 保持独立 |

原模块路径已被物理收敛；后续文档与任务应使用上表右侧的目标模块路径。旧模块名只作为来源/历史标识，不应继续写成当前 Gradle project path。

## 5. 开发进度与下一阶段计划

| 优先级 | 工作项 | 当前状态 | 完成门槛 |
|---|---|---|---|
| P0 | 精确 HEAD 构建与基础验证 | 当前 head 验证运行中 | Actions Core Validation 与 APK Build 在同一 SHA 完成；记录实际失败步骤 |
| P1 | Document owner / transaction gateway | 部分实现 | PieceTreeEditorDocument owner 统一；所有 mutation 经唯一 coordinator；snapshot lease 全路径接入 |
| P1 | Paging/cache lease consolidation | 部分实现 | fragment server 与 page cache 统一 owner；Long byte index、pin/evict/prefetch、跨页边界测试 |
| P1 | Flow Event 接线 | Core 代码存在，业务 producer 未接 | commit 后锁外发布；subscriber lifecycle、backpressure、取消、关闭竞态测试；清理 settings 重复 include |
| P2 | Streaming document I/O | 未实现 | SAF/provider、BOM/charset/EOL、非法字节策略、流式保存、byte-identical round-trip |
| P2 | Recovery | 未实现 | journal/checkpoint、校验、崩溃恢复与 fault-injection 测试 |
| P2 | Editor runtime | 仅事件基础 | EditorSession、命令注册执行、IME/input、selection/cursor、transaction 串接 |
| P2 | Native Compose presentation | 未实现；当前 Sora AndroidView 过渡 | Compose 输入、增量 layout、viewport、Canvas/DrawScope、gutter、folding、decoration；移除 AndroidView 宿主依赖 |
| P2 | Search / Diff | 未实现 | 版本化快照、跨页搜索、正则限制、replace transaction、diff mapping |
| P2 | Language / ATS / Tree-sitter | 只有 symbol router | grammar 输入/生成、TSH provider、Tree-sitter 增量 parse、版本化诊断 |
| P2 | LSP feature integration | 基础 runtime 存在 | capability facade、WorkspaceEdit、诊断/补全/导航、workspace sync 与 restart 验证 |
| P3 | 100 MiB 真机验收 | 无结果 | 1/8.8/32/100 MiB fixture；多百万行、超长行、Unicode、混合 EOL；Heap/RSS/帧时延/编辑与保存完整性 |

实施顺序：先确保当前 main exact-head 构建与模块迁移无回归；再完成 document owner 和 paging lease 的单一所有权；随后打通 Flow Event、I/O、recovery、runtime；最后并行建设 native Compose presentation、tools、language 和 LSP feature；设备级 100 MiB 验收作为发布门槛，不可用源码存在替代。

## 6. CI 与验证证据

在本次审计时刻，GitHub Actions 对精确 HEAD `8a6ef752b95da1387a72390a54809f9dbc2ef4b5` 的记录为：

- Actions Core Validation #398：`in_progress`
- Build Android APK #3342：`pending`

较早提交 `13bd570de6c74310a3ea906357ca10d4b049e9e3` 的 Editor Core and Flow Event Validation #842 为 failure；不能把它直接等同于当前 HEAD 结果。此前 HEAD `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7` 的 #383/#3313 失败记录仅作为历史证据，当前应等待 #398/#3342。

因此当前状态只能写为：**源码盘点完成；exact-head CI 尚未完成；模块级 BUILD/UNIT_TEST 与设备/PERF 状态不得标记通过。**

## 7. 相关外部来源与集成路径

| 外部来源 | ZeroStudio 当前路径/状态 | 来源记录 |
|---|---|---|
| PuppyGit | `core/git/`；Git24j/JNI/libgit2/libssh2/OpenSSL native 集成；`core/git/UPSTREAM.md` 记录上游同步版本 | https://github.com/catpuppyapp/PuppyGit；当前记录的同步 revision 为 `00657bd0ec6513b15ecc43e24676d0966464d97e` |
| RikkaHub | `core/chatai/{ai,app,common,document,highlight,material3,search,speech,web,workspace}/` 共 10 个 Gradle 子模块 | https://github.com/rikkahub/rikkahub；按实际模块边界维护，不把整个上游 App 视为单一库 |
| zero-Symbol-input-view | 用户提供的上游来源为 View/Compose 符号工具栏；当前审计 Git Tree 未发现 `modules/zero-symbol-input-v2-compose/` 物理目录，但 `settings.gradle.kts` 仍包含 `:modules:zero-symbol-input-v2-compose` 声明，属于需要立即核实的 include/目录不一致 | https://github.com/msmt2018/zero-Symbol-input-view/tree/main/zero-Symbol-input-view |

第三方来源登记只说明来源和集成位置，不表示其所有功能都已引入。后续同步必须记录精确 upstream commit、复制/改造范围、许可证、补丁与构建证据。

## 8. 文档维护规则

1. 每次更新源码地图必须先固定 main HEAD，再按 Git Tree 统计生产源码、测试源码、资源和 Gradle project。
2. 每个能力分别记录 SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF；不能用 SOURCE 代替其他状态。
3. 模块迁移后同步更新 `settings.gradle.kts`、本文件、综合开发计划、综合源码地图、`editor-core/README.md` 和 `editor-core/IMPLEMENTATION_STATUS.md`。
4. 任何历史分支/旧 HEAD 的数量、路径和 CI 状态必须显式标记为历史，不得写成当前 main。
5. 100 MiB 支持只有在完整性、内存、性能和真机测试全部有证据后才能标记验收完成。


## 9. 文档更新后的主线状态（2026-12-12）

本次审计文档及索引更新提交后，main 文档提交头为 `f7afd2d1a8f8366f1ae344072f5ea76c60aeacd8`；随后 README 状态措辞修订形成新的文档提交。以上仅修改文档，没有改变本节第 2–4 节所盘点的 Editor Core 生产源码布局。

- Editor Core and Flow Event Validation #844：`in_progress`，head 为 `45553273682ff50803efd12446d24bc37d466adf`，不是当前文档更新后的 HEAD。
- Build Android APK #3348：`cancelled`，head 为 `70fc326cedf5a270ef6112e5b4493fbe6f3c0adb`，不是当前文档更新后的 HEAD。
- 因此文档更新后的最终 main HEAD 尚无可确认的 exact-head 全量构建/验证结果。不要把 #844 的运行中状态或其他 SHA 的结果标记为当前 HEAD 通过。


## 10. Latest main status reconciliation — 2026-12-12

The source inventory in this report was captured at `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`. Current main HEAD has advanced to `5f7c27b1cac06b3b918391f276a6c170f7d429f4`; the ten commits between those SHAs changed documentation only, so the production source counts and module paths in Sections 2–4 remain the source baseline for this HEAD.

### Flow Event / Editor adapter cross-check

- `:flow-event:flow-event-core` remains at 43 production Kotlin files and 20 test Kotlin files.
- The editor-domain adapter remains 3 production Kotlin files and 1 test Kotlin file inside `:editor-core:editor-runtime`; it is not a separate `:editor-core:editor-event` Gradle project.
- `editor-runtime/build.gradle.kts` exports `:flow-event:flow-event-core`. The adapter source exists, but document/session producers are not wired.
- The root `settings.gradle.kts` still has duplicate `:flow-event:flow-event-core` include entries.
- Old EventBus modules and active dependencies remain; see `flow-event/audit/P0_EVENTBUS_AUDIT.md` for the detailed P0 dependency/call-site inventory.

### Current exact-main Actions snapshot

- Flow Event Core Verification #322: `failure`, head `5f7c27b1cac06b3b918391f276a6c170f7d429f4`; it failed at `:flow-event:flow-event-core:compileKotlin` with unresolved `onAwait` and duplicate `EventId` / `EventSequence` declarations; tests did not run.
- Editor Core and Flow Event Validation #846: `failure`, head `5f7c27b1cac06b3b918391f276a6c170f7d429f4`; it failed at `:flow-event:flow-event-core:compileKotlin` due unresolved `onAwait` and duplicate `EventId` / `EventSequence` declarations. The workflow did not reach Editor Runtime's own compile/test tasks.
- Build Android APK #3352: `in_progress`, head `5f7c27b1cac06b3b918391f276a6c170f7d429f4`.

Both Core verification and Editor Core/Flow Event validation failed before tests/Editor Runtime compilation. The APK build remains in progress. Keep BUILD/UNIT_TEST/DEVICE/PERF unverified until the remaining exact-head runs finish and their job logs are inspected. Historical #308/#309 and #383/#3313/#398/#3342 statuses must not be reused as current-head evidence.

