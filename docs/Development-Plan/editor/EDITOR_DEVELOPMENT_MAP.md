# `:editor-core:editor-api` 模块开发地图

> **范围限定：仅覆盖 `:editor-core:editor-api`。**
>
> 历史审计基线：分支 `feat/sora-codeeditor-compose-api`、head `76069b3c362a55d762d6555056c219448fc6fa7d`。当前公共 API 源码请以 main HEAD `5f7c27b1cac06b3b918391f276a6c170f7d429f4` 的 Git Tree 为准。
>
> 本文不是整个 `editor-core` 的开发路线。它只规划本模块对外公共契约的正确性、完整性、稳定性、兼容性、文档和测试。其他模块中的实现工作不在本地图内；只有当它暴露出本模块契约缺失或不明确时，才记录对应 API 事项。

## 1. 本地图的边界

### 1.1 纳入范围

- `model`：文档身份、版本、偏移量、坐标、范围、光标/选区、视口、编码元数据。
- `document`：快照、事务、编辑结果、历史、生命周期、片段读取契约、大文档访问契约、多光标编辑计划。
- `facade`：统一公共入口及旧 `IEditor` API 兼容映射。
- `session`、`engine`：编辑器状态、会话生命周期、引擎能力声明。
- `command`：命令类型、执行结果、处理器契约。
- `input`：平台无关输入事件、IME 状态和输入处理器契约。
- `widget`、`layout`：编辑器控件配置和布局/命中测试接口。
- `language`、`features`：语言能力、语法高亮、符号解析、诊断、补全、搜索、Diff、装饰、折叠、导航、工作区编辑和重构等公共契约。
- `encoding`：字符集注册、编码检测、编码切换预览/应用契约。
- `lsp`：LSP4J 协议对象边界、位置/范围转换、文档 URI 映射和连接契约。
- `extension`：扩展描述、语言会话和命令处理器扩展点。
- 本模块的测试、KDoc、README、API 兼容性和 Gradle 公共依赖边界。

### 1.2 明确排除

下列事项不属于本地图的开发任务：

- Piece Tree、文档存储引擎、节点结构、树平衡和底层存储优化。
- 分页缓存、预取、LRU、页面 lease 的具体实现。
- 文件 provider、SAF、流式编码/解码、原子保存、恢复日志的具体实现。
- Compose 编辑器 UI、Android View、Sora 控件实现、渲染、手势和面板。
- ATS/TSH、Tree-sitter、Regex、JNI、语言解析器和分析服务的内部实现。
- LSP 进程启动、JSON-RPC transport、服务器管理和功能请求调度的具体实现。
- 搜索、Diff、项目索引、重构和工作区编辑的算法实现。
- 其他 `editor-core` 子模块的构建、迁移、性能和设备验收。

这些模块可以实现本模块定义的接口，但不能因此把它们的内部开发事项列为 `editor-api` 待办。

### 1.3 本模块的职责

`editor-api` 是稳定的公共契约层，不是所有接口的默认实现所在模块。对每项能力必须分别判断：

1. **契约是否存在**：类型、方法、参数、结果和不变量是否已经定义。
2. **契约是否完整**：线程、并发、版本、生命周期、错误和兼容语义是否明确。
3. **契约是否可验证**：是否有契约测试覆盖边界和失败路径。
4. **实现是否接入**：由其他模块实现和接线；这只作为外部依赖状态记录，不把实现代码搬入本模块。

不得把“接口已定义”写成“功能已实现”。

## 2. 当前模块结构审计

### 2.1 模块配置

- 模块路径：`:editor-core:editor-api`
- Android Gradle Library。
- Namespace：`${BuildConfig.packageName}.editorcore.api`。
- 主源码位于 `src/main/kotlin/com/zerostudio/idea/editor/api/`。
- 测试位于 `src/test/kotlin/com/zerostudio/idea/editor/api/`。
- 当前公开依赖：`api(libs.common.org.eclipse.lsp4j)`，因为公共 LSP 契约直接暴露 LSP4J 类型。
- 当前测试依赖：JUnit 与 Kotlin coroutines Android。
- 主源码没有以 Compose、Activity 或 Android View 类型作为公共 API 参数的必要；`EditorWidgetConfiguration` 是纯配置契约。

### 2.2 已存在的生产源码

以下为本次审计实际发现的文件。这里列出它们是为了避免重复创建同职责文件。

| Package | 已存在文件 | 当前职责 |
|---|---|---|
| `command` | `EditorCommand.kt` | 基础命令、光标命令、CommandResult、EditorCommandHandler |
| `command` | `AdvancedEditorCommands.kt` | 高级编辑、导航、多光标、语言操作命令 |
| `document` | `EditorDocument.kt` | DocumentSnapshot、TextEdit、EditTransaction、编辑结果、EditorDocument、保存和监听契约 |
| `document` | `DocumentHistory.kt` | 历史策略、历史位置、历史状态、编辑组、撤销/重做契约 |
| `document` | `HistoryCoalescing.kt` | 历史合并描述、连续性令牌和纯合并判定 |
| `document` | `EditDeltaTransformer.kt` | 编辑前后 UTF-8 byte offset/range 转换及光标变换 |
| `document` | `DocumentLifecycle.kt` | 打开/保存/另存/重载、外部变更和生命周期结果 |
| `document` | `DocumentFragmentServer.kt` | 有界片段策略、窗口、lease、统计和预取/失效契约 |
| `document` | `LargeDocumentContracts.kt` | 大文档策略、窗口、存储统计和流式写出契约 |
| `document` | `MultiCursorEditPlanner.kt` | 根据稳定光标集构造单个版本化编辑事务 |
| `encoding` | `TextEncodingRegistry.kt` | Charset provider、编码描述、注册表、别名解析 |
| `encoding` | `TextEncodingDetection.kt` | 有界样本、检测候选、检测服务、BOM 与严格 UTF-8 provider |
| `encoding` | `DocumentEncodingOperations.kt` | 编码切换预览、拒绝原因、应用和检测控制器 |
| `engine` | `EditorEngine.kt` | 引擎能力枚举、能力集合和会话创建接口 |
| `extension` | `EditorExtension.kt` | 扩展描述、语言会话创建和命令处理器扩展点 |
| `facade` | `EditorFacade.kt` | EditorFacade 与 DefaultEditorFacade |
| `features` | `EditorFeatureContracts.kt` | Search、Diff、Decoration、Folding、Navigation、WorkspaceEdit、Refactoring、Snippet、Keymap、InlayHint、CodeLens |
| `input` | `EditorInputContracts.kt` | KeyStroke、IME、输入事件/结果/状态和 EditorInputHandler |
| `language` | `EditorLanguage.kt` | LanguageId/Descriptor/Capabilities、LanguageSession |
| `language` | `EditorLanguageInputFeatures.kt` | 窗口局部 UTF-16 输入行为、符号配对和换行规则 |
| `language` | `LanguageFeatureModels.kt` | 补全、诊断、符号、折叠、悬停、签名帮助等模型 |
| `language` | `SymbolResolution.kt` | 版本固定的符号解析请求/结果、provider/resolver |
| `language` | `SyntaxHighlighting.kt` | 语法请求/结果、预算、完整性和 provider |
| `language` | `SyntaxHighlightRouter.kt` | provider 能力一致性、版本/范围/身份/预算验证 |
| `layout` | `EditorLayoutContracts.kt` | 布局约束、视觉行、文本 run、命中测试和布局引擎 |
| `lsp` | `LspContracts.kt` | LSP4J 连接、transport、session 和客户端事件契约 |
| `lsp` | `LspDocumentUriMapper.kt` | DocumentId 与 server URI 双向映射 |
| `lsp` | `LspPositionMapper.kt` | LSP UTF-8/16/32 位置与文档 byte offset 转换 |
| `lsp` | `LspTextEditMapper.kt` | LSP TextEdit 到版本检查 EditTransaction 的转换 |
| `model` | `EditorIdentity.kt` | WorkspaceId、EditorInstanceId、EditorUri 和坐标空间标识 |
| `model` | `EditorTypes.kt` | DocumentId/Version、TextOffset/Range、旧光标兼容模型、模式、编码、元数据和视口 |
| `model` | `TextCoordinate.kt` | UTF-8/UTF-16/UTF-32 列坐标 |
| `model` | `TextCoordinateAdapter.kt` | CharSequence 局部坐标与 UTF-8 byte offset 转换 |
| `model` | `TextEncodingModels.kt` | 可扩展 charset ID、BOM、来源和文档编码状态 |
| `model` | `EditorCursor.kt` | 单光标/选区值、稳定 ID、视觉 affinity、插入 stickiness、preferred column |
| `model` | `EditorCursorSet.kt` | 不可变单/多光标集合、主光标身份、移动、选区和编辑合并 |
| `session` | `EditorSession.kt` | EditorConfiguration、EditorState、状态监听、EditorSession |
| `widget` | `EditorWidgetConfiguration.kt` | 宿主编辑器控件配置 |

### 2.3 已存在的测试

| 测试文件 | 覆盖方向 |
|---|---|
| `document/DocumentHistoryContractsTest.kt` | 历史状态/保存点契约 |
| `document/EditDeltaTransformerTest.kt` | 编辑偏移映射 |
| `document/EditTransactionTest.kt` | 事务排序、范围和重叠约束 |
| `document/HistoryCoalescingTest.kt` | 历史合并判定 |
| `document/MultiCursorEditPlannerTest.kt` | 多光标事务计划 |
| `encoding/TextEncodingApiTest.kt` | 编码模型、注册和检测 API |
| `facade/DefaultEditorFacadeTest.kt` | Facade 操作和多光标保留 |
| `input/EditorInputContractsTest.kt` | 输入与 IME 参数不变量 |
| `language/LanguageFeatureModelsTest.kt` | 语言模型约束 |
| `language/SymbolResolutionApiTest.kt` | 符号解析契约 |
| `language/SyntaxHighlightRouterTest.kt` | 高亮 provider 路由和结果验证 |
| `language/SyntaxHighlightingApiTest.kt` | 高亮请求/结果模型 |
| `lsp/LspPositionMapperTest.kt` | LSP 位置编码转换 |
| `model/EditorCursorSetTest.kt` | 光标集合和稳定身份 |
| `model/EditorModelInvariantTest.kt` | 基础模型不变量 |
| `model/TextCoordinateAdapterTest.kt` | UTF-8/16/32 坐标转换 |
| `widget/EditorWidgetConfigurationTest.kt` | 控件配置验证 |

**审计结论：** 已有较广的 API 类型面和一批核心模型测试；当前缺口主要不是再造一套 Document/Paging/Offset 类，而是补足未覆盖契约、跨接口不变量、集合不可变性、生命周期/并发语义、命令与扩展注册语义，以及测试和文档闭环。

## 3. 全局契约约束

所有新增或修改的公共 API 必须遵守：

1. 文档全局位置使用 `Long` UTF-8 byte offset；行/列必须明确 UTF-8、UTF-16 或 UTF-32 单位。
2. 文档相关异步结果必须绑定 DocumentId 与 DocumentVersion；跨版本结果不得静默应用。
3. snapshot、lease、session、provider、transport、subscription 的所有权、借用关系、关闭行为必须明确。
4. 编辑事务的失败必须是原子失败；版本冲突、拒绝和执行失败必须能区分。
5. 主光标由稳定 ID 标识，不能依赖列表索引；选区 anchor/active 方向必须保留。
6. 输入层 UTF-16 索引与文档 UTF-8 byte offset 不可混用。
7. 能力声明必须与实际 provider/handler 一致；缺失能力不能伪装成成功空结果。
8. 对外暴露的集合必须明确是只读视图、不可变快照还是调用方可变数据；不能只依赖 Kotlin `List` 接口就假设底层不可变。
9. 不把 Android/Sora/Compose 实现类型泄漏到通用契约，除非该模块的 API 设计明确要求平台依赖。
10. 新增文件前先检查本地图中列出的现有同职责文件；已有则扩展，不得创建重复抽象。

## 4. 未完成开发地图

状态含义：
- **已具备**：源码中已有对应公共类型/逻辑。
- **待补契约**：类型虽存在，但边界语义或 API 设计尚不充分。
- **待补测试**：没有发现覆盖该契约的专门测试，或测试矩阵不完整。
- **待决策**：需先确定本模块是否应公开该契约，不应未经确认直接增加 API。

### P0 — 模型与公共值类型一致性

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| UTF 坐标边界 | `TextCoordinate`、`TextCoordinateAdapter`、`DocumentSnapshot` 坐标方法已存在 | 对超长逻辑行的局部 CharSequence 转换能力边界需要写清；`TextCoordinateAdapter` 使用 Int 索引，不应被误当作全局长行映射器；完善 CR/LF/CRLF 与 scalar boundary 测试 | 扩展 `model/TextCoordinateAdapter.kt`；扩展 `model/TextCoordinateAdapterTest.kt` |
| 值类型与范围约束 | `EditorTypes.kt` 已有 DocumentId/Version/TextOffset/TextRange | 检查所有构造入口的边界一致性、溢出处理、相等语义和错误消息；明确空范围与 EOF 合法性 | 扩展 `model/EditorTypes.kt`；扩展 `model/EditorModelInvariantTest.kt` |
| 光标模型 | `EditorCursor.kt`、`EditorCursorSet.kt` 已拆分；稳定 ID、方向、affinity、coalescing 已存在 | 补充复杂重叠/重复 caret、主光标合并、排序稳定性、offset transform 单调性和 Unicode 边界的属性测试 | 扩展 `model/EditorCursorSetTest.kt`；必要时新增 `model/EditorCursorPropertyTest.kt` |
| 旧光标兼容模型 | `EditorCursorState` / `EditorSelection` 已 Deprecated | 审计所有调用方迁移状态；明确移除版本和兼容期限，不得提前删除仍被使用的桥接 API | 扩展 `README.md` 兼容矩阵；必要时新增 `model/LegacyCursorCompatibilityTest.kt` |
| 公共集合不可变性 | CursorSet、SyntaxHighlightResult、SymbolResolutionResult 已复制并包装集合；语言 DTO 已完成首轮集合所有权修复 | `LanguageDescriptor`、语言结果 DTO 与 KeyStroke modifiers 已使用防御性快照并有值语义/强制可变写入测试；WorkspaceEdit、WorkspaceEditPreview、Applied/VersionConflict、RefactoringPreview 已完成深层集合快照和测试。Search/Diff/Decoration、Snippet、Keymap、CodeLens 及其他 Feature/Input DTO 仍待逐类审计 | 扩展 `features/EditorFeatureContracts.kt`、新增 `features/EditorFeatureContractsTest.kt`；后续审计剩余 Feature/Input DTO |

### P1 — Document、Snapshot、事务和历史契约

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| 快照契约 | `DocumentSnapshot` 定义版本固定、关闭和 bounded read | 补充默认 read 与 readBounded 的一致性、读取不前进/短读/EOF/关闭后的统一契约测试 | 新增 `document/DocumentSnapshotContractTest.kt` |
| 编辑事务 | `EditTransaction` 已排序、复制列表、拒绝重叠范围 | 补充相同起点插入、相邻替换、EOF 插入、Long 边界、非法 Unicode replacement 和版本冲突矩阵 | 扩展 `document/EditTransactionTest.kt` |
| 编辑 delta | `EditDeltaTransformer` 已存在，不再新增同职责 OffsetTransformer | 检查多编辑同时坐标语义、插入前后 stickiness、删除区间内部映射、替换区间端点、溢出和多光标映射；把规则写入 KDoc | 扩展 `document/EditDeltaTransformer.kt`；扩展 `document/EditDeltaTransformerTest.kt` |
| EditResult/变更通知 | `EditResult`、`DocumentChangeListener`、subscription 已定义 | 明确 changedRanges 是旧版本还是新版本坐标、排序/合并规则、回调线程、重入、异常隔离和事件顺序 | 优先扩展 `document/EditorDocument.kt` KDoc；新增 `document/DocumentChangeContractTest.kt` |
| 历史保存点 | `DocumentHistory`、`HistoryPosition`、coalescing 已定义 | 补足异步 save 与 markSaved 的版本映射、历史裁剪后 save point 丢失、redo 分支资源释放和并发 undo/apply 语义测试 | 扩展 `document/DocumentHistory.kt`；扩展 `document/DocumentHistoryContractsTest.kt` |
| 编辑组 | `DocumentEditGroup` 已定义 add/commit/rollback/close | 明确多事务是否必须同一 base version、重复 commit/rollback、部分 add 失败、close 后提交及异常回滚行为 | 扩展 `document/DocumentHistory.kt`；扩展 `document/DocumentHistoryContractsTest.kt` |
| 生命周期 | `DocumentLifecycleController` 已定义 open/save/saveAs/reload/external change | 明确 readOnly、source URI、保存期间文档继续编辑、外部修改冲突识别和 reload 覆盖脏数据的契约 | 扩展 `document/DocumentLifecycle.kt`；新增 `document/DocumentLifecycleContractTest.kt` |
| 片段 lease | `DocumentFragmentServer` 已定义 acquire/prefetch/invalidate/trim/statistics/close | 明确 lease 的 snapshot 借用关系、close 后 window 可否读取、并发 close、invalidate 与 pin 的竞态和 budget 语义 | 扩展 `document/DocumentFragmentServer.kt`；新增 `document/DocumentFragmentContractTest.kt` |
| 大文档接口 | `LargeDocumentAccess` / `StreamingDocumentWriter` 已定义 | 明确 OutputStream 所有权、写入失败/取消、charset/BOM 与返回 version 的关系；避免把接口存在误报为流式功能已完成 | 扩展 `document/LargeDocumentContracts.kt`；新增 `document/LargeDocumentContractTest.kt` |

### P2 — Facade、Session、Engine、Command 和 Extension

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| Facade 契约 | `EditorFacade`、`DefaultEditorFacade` 已存在；包含旧 IEditor 映射和 getColumnCount | 已实现操作准入门控、snapshot lease 计数、in-flight 操作完成后延迟关闭 owned resources、cursor/selection snapshot 与 Session documentVersion 一致性检查；仍需 Session 实现提供跨 document edit 与 cursor publish 的原子协调（当前 API 无 compare-and-set 更新） | 扩展 `facade/EditorFacade.kt`；扩展 `facade/DefaultEditorFacadeTest.kt`；真实 Session 集成验证待完成 |
| 命令模型 | `EditorCommand`、`AdvancedEditorCommand`、`CommandResult`、`EditorCommandHandler` 已存在 | 明确 handler 对 NotHandled/Rejected/Failed 的传播、多个 handler 的顺序/短路、命令取消、命令与事务/undo 的关联；审查 CharSequence 参数的快照语义 | 扩展 `command/EditorCommand.kt`、`command/AdvancedEditorCommands.kt`；新增 `command/EditorCommandContractTest.kt` |
| 命令注册 | 当前仅发现 handler 接口和 Extension 返回 handler 列表，未发现 API 级注册/冲突策略契约 | 决定注册表是否属于 editor-api 公共职责；如属于，定义唯一 ID、优先级、重复注册、移除和关闭语义 | **待决策**；确认后新增 `command/EditorCommandRegistry.kt` 与 `command/EditorCommandRegistryTest.kt` |
| Session 状态 | `EditorSession`、`EditorState`、`EditorConfiguration` 已存在；StateFlow/Listener 的初始回放、顺序、重入与关闭规则已有 KDoc/README | 已明确 `EditorState.documentVersion` 与 cursor UTF-8 offset、viewport visual-line 的同版本约束；补齐配置数值边界和状态值快照测试。仍需在真实 Session 实现模块做并发发布、文档编辑后坐标变换、listener close race 的集成契约测试 | 扩展 `session/EditorSession.kt`；新增 `session/EditorSessionContractTest.kt` |
| Engine 能力 | `EditorEngine`、`EngineCapabilities` 已存在 | 明确 supported/experimental/unsupported 未列出的能力含义；定义能力与 session 实际能力、language provider 的一致性规则；补互斥和会话创建契约测试 | 扩展 `engine/EditorEngine.kt`；新增 `engine/EditorEngineContractTest.kt` |
| Extension | `EditorExtensionDescriptor` 已验证小写稳定 ID、SemVer 2.0.0 和不可变 requiredCapabilities；`EditorExtensionRegistration` 校验实现/描述符 ID 并提供 priority 降序、ID 升序的确定性排序；语言会话和命令 handler 生命周期已写入 KDoc | 已补扩展身份、版本、能力缺失、注册配对和排序测试；注册表实现归宿已决策为 host extension runtime，不放入稳定 editor-api 契约层；仍需补语言创建失败传播、session close 与 handler snapshot 生命周期的宿主集成契约测试 | 扩展 `extension/EditorExtension.kt`；新增 `extension/EditorExtensionContractTest.kt`；host runtime 实现注册表与权限/启停/持久化 |
| 兼容层 | Legacy Cursor 类型和 Facade 映射仍保留 | 建立 API 弃用清单、迁移窗口和删除条件，防止兼容 API 无限期扩散 | 更新模块 `README.md`，必要时新增 `docs/API_COMPATIBILITY.md` |

### P3 — Input、Widget 和 Layout 契约

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| Input 事件 | `EditorInputContracts.kt` 已有键盘、IME、粘贴、指针事件和参数校验 | 明确事件序列、重复/丢失 pointer、IME composition cancel/finish 顺序、newCursorPosition 语义和异常恢复；增加完整状态机测试 | 扩展 `input/EditorInputContracts.kt`；新增 `input/EditorInputStateMachineContractTest.kt` |
| KeyStroke 集合 | `KeyStroke.modifiers` 已在 main 中复制并包装为不可变 Set，并保留 data-class 风格值语义 | 已有输入契约测试覆盖调用方集合修改和强制 MutableSet 写入；剩余输入 DTO 的集合所有权仍需逐项审计 | 已扩展 `input/EditorInputContracts.kt`、`input/EditorInputContractsTest.kt`；后续检查其余 Input DTO |
| IME composing | 已校验 UTF-16 well-formed、代理项边界、UTF-8 byte length 和 selection indices | 补充空 composing、replace composing、selection 反向/折叠、composition 取消恢复和 UTF-16/UTF-8 映射组合测试 | 扩展 `input/EditorInputContractsTest.kt` |
| Widget config | `EditorWidgetConfiguration.kt` 已有配置和数值校验 | 明确配置字段与 engine 能力不支持时的降级策略、默认值兼容和字段稳定性；防止宿主误把配置存在当作能力已实现 | 扩展 `widget/EditorWidgetConfiguration.kt`；扩展 `widget/EditorWidgetConfigurationTest.kt` |
| Layout | `EditorLayoutContracts.kt` 已有布局输入/输出和 hit-test 接口 | 补充坐标有限值、视觉行顺序/重叠、run 范围包含关系、空 viewport、折叠占位和版本一致性不变量 | 扩展 `layout/EditorLayoutContracts.kt`；新增 `layout/EditorLayoutContractTest.kt` |

### P4 — Language、Features、Symbol 和 Encoding 契约

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| LanguageSession | `EditorLanguage.kt` 定义 LanguageCapabilities、LanguageFeature 映射及显式 unavailable/not-implemented 异常；校验 completionResolve/codeActionResolve/prepareRename 的基础能力依赖；默认 feature 方法不再以空值伪装未实现；`validateCapabilityContract()` 校验 syntax capability/provider 双向一致与 provider ID；provider 对具体 descriptor 的适用性由 SyntaxHighlightRouter 判定 | 已覆盖能力映射、依赖能力不变量、unsupported vs successful empty、advertised-but-unimplemented 和 syntax capability/provider mismatch 与 provider applicability 分离；其他方法 override 的实现能力无法由 Kotlin 接口反射可靠验证，仍须由宿主注册/dispatch 集成测试核验；异步结果 documentId/version 的实际校验仍由宿主文档快照边界负责 | 扩展 `language/EditorLanguage.kt`；新增 `language/LanguageSessionContractTest.kt`；宿主侧补 provider registration/dispatch 集成测试 |
| Language DTO | 补全、诊断、符号、悬停、签名帮助等类型已存在 | `EditorLanguage.kt` 与 `LanguageFeatureModels.kt` 的 collection-bearing DTO 已完成防御性快照和值语义测试；仍需补充更广泛 range/版本归属和 provider 能力一致性测试 | 扩展 `language/LanguageFeatureModelsTest.kt`；继续审计 `SymbolResolution.kt` 与 `SyntaxHighlighting.kt` 的 request/provider 边界 |
| Symbol resolution | request/result/provider/resolver 已存在；结果深拷贝树并防环 | 已增加 `validateAgainst(request)` 与 `resolveValidated(request)`：校验 documentId/version、全树 symbol 数量预算、根/子范围 document bounds、child-parent containment、includeChildren；stale 结果抛出 `StaleSymbolResolutionException`，不伪装成空结果。剩余：明确 provider 优先级冲突/并列规则和取消/关闭竞态的宿主集成测试 | 扩展 `language/SymbolResolution.kt`；扩展 `language/SymbolResolutionApiTest.kt` |
| Syntax highlight | request/result/provider/router 已存在；有版本、范围、provider identity、token 和估算字节预算 | 验证诊断/Token 的所有嵌套集合、预算估算边界、provider 异常/取消传播、partial/truncated 语义；确认能力声明规则统一 | 扩展 `language/SyntaxHighlighting.kt`、`language/SyntaxHighlightRouter.kt`；扩展对应测试 |
| Language input features | `EditorLanguageInputFeatures.kt` 已定义局部 UTF-16 窗口规则 | 将 window 的 document version 与 global byte range 表达清楚，避免局部 UTF-16 offset 被误用为全局 offset；完善 CRLF/surrogate/pair 行为契约 | 扩展 `language/EditorLanguageInputFeatures.kt`；新增 `language/EditorLanguageInputFeaturesTest.kt` |
| Search / Diff / Decoration / Folding | `EditorFeatureContracts.kt` 已定义 | SearchMatch.captures、DocumentDiff.hunks 与 EditorDecoration.metadata 已建立防御性不可变快照和值语义；FoldRegion 已校验非空稳定 ID、placeholder 与 kind。剩余：document bounds/version stale 检查需在持有 snapshot/provider 的执行边界落实；replace stale match 冲突语义仍需明确 | 扩展 `features/EditorFeatureContracts.kt`；新增 `features/EditorFeatureContractsTest.kt` |
| WorkspaceEdit / Refactoring | 已定义多文档 expectedVersions、resource operations、preview/apply 结果 | 明确 expectedVersions 覆盖规则、空 edit、资源 URI、原子回滚语义；`RefactoringProvider.apply(): Boolean` 表达力不足，评估改为明确结果类型并统一到 WorkspaceEditApplyResult | 扩展 `features/EditorFeatureContracts.kt`；新增 `features/WorkspaceEditContractTest.kt` |
| Snippet / Keymap / InlayHint / CodeLens | 已补 SnippetVariable/SnippetDefinition/KeyBinding/CodeLens 的集合快照和值语义；InlayHint 字段校验；provider 文档约束返回顺序与请求版本 | DTO 局部 ID/字段与集合所有权已覆盖；仍需在 provider 执行/宿主边界落实跨文档 ID、真实 document bounds、重复 provider ID、stale version 丢弃及 provider 结果列表快照，并补集成契约测试 | 扩展 `features/EditorFeatureContracts.kt`；扩展 `features/EditorFeatureContractsTest.kt`；宿主侧 provider contract tests |
| Encoding registry | provider、charset registry、alias resolution 已存在 | 补充 alias 冲突、provider 重复、canonical ID 大小写、平台 charset 不可用和第三方 provider 冲突测试 | 扩展 `encoding/TextEncodingRegistry.kt`；扩展 `encoding/TextEncodingApiTest.kt` |
| Encoding detection | bounded sample、BOM/strict UTF-8 detector、composite service 已存在 | 定义不完整 sample 的尾部多字节处理、候选合并与排序稳定性、unsupported BOM、置信度推荐边界；不把 UTF-8 有效性当成唯一编码结论 | 扩展 `encoding/TextEncodingDetection.kt`；扩展 `encoding/TextEncodingApiTest.kt` |
| Encoding change | preview/apply controller 和 warning/rejection 模型已存在 | 明确 REDECODE_SOURCE 对脏文档的行为、状态切换与版本冲突、BOM policy、stateful codec 和 lossy replacement 统计的必填性 | 扩展 `encoding/DocumentEncodingOperations.kt`；扩展 `encoding/TextEncodingApiTest.kt` |

### P5 — LSP 公共边界

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| LSP session/connection | `LspContracts.kt` 已使用官方 LSP4J 类型 | 明确 initialize/startListening/shutdown/close 的状态迁移、重复调用、future 失败和 transport 所有权；默认 no-op callback 的能力含义需要文档化 | 扩展 `lsp/LspContracts.kt`；新增 `lsp/LspContractsTest.kt` |
| URI mapper | `LspDocumentUriMapper.kt` 已存在 | 明确 URI 规范化、非文件 URI、SAF URI 无法映射、双向映射冲突和稳定性 | 扩展 `lsp/LspDocumentUriMapper.kt`；新增 `lsp/LspDocumentUriMapperTest.kt` |
| Position mapper | UTF-8/16/32 与 snapshot 映射已存在 | 补充 CRLF、EOF、空文档、越界、LSP Int 范围、unsupported encoding 和 snapshot close 测试 | 扩展 `lsp/LspPositionMapper.kt`；扩展 `lsp/LspPositionMapperTest.kt` |
| TextEdit mapper | LSP TextEdit 转 EditTransaction 已存在 | 补充重叠编辑、同位置插入、null newText、版本冲突、不同 position encoding 和非法范围测试 | 扩展 `lsp/LspTextEditMapper.kt`；新增 `lsp/LspTextEditMapperTest.kt` |
| 公共依赖边界 | LSP4J 作为 api dependency 已明确 | 检查是否只有确实暴露在 public signatures 的 LSP4J 依赖需要 api；验证消费方可见性并记录升级兼容策略 | 检查 `build.gradle.kts`；必要时新增 API dependency smoke test |

### P6 — API 稳定性、文档和发布门禁

| 事项 | 当前基础 | 未完成工作 | 文件规划 |
|---|---|---|---|
| 公共 API 清单 | 源码包结构已形成 | 生成/维护 public API surface 清单，标识 public/internal/deprecated 和二进制兼容风险 | 新增 `docs/API_SURFACE.md` 或模块内 `API_SURFACE.md` |
| 兼容策略 | 部分旧类型已 Deprecated，README 有 Legacy IEditor 映射 | 建立弃用版本、替代 API、迁移说明和删除门槛；防止无计划删除公共类型 | 新增 `docs/API_COMPATIBILITY.md` |
| KDoc 完整性 | 核心类型已有较多 KDoc | 统一所有 public API 的参数单位、线程、版本、错误、生命周期、集合所有权和取消语义 | 扩展对应生产源码 KDoc |
| 契约测试完整性 | 目前有 17 个测试文件覆盖部分核心模型 | 按 P0-P5 建立缺失测试；增加随机/属性测试和跨类型组合测试；不以 mock-only happy path 作为完成标准 | 使用各阶段列出的测试文件 |
| API 编译兼容 | 当前模块可由 Gradle 构建，但本次源码审计不等于构建验证 | 为 public API 加入消费方编译 smoke test；记录 Kotlin/JVM signature 变化和 LSP4J 暴露类型变化 | 按现有 CI 结构补充 API compile fixture |
| README 对齐 | README 已描述很多 API 域及跨模块实现边界 | 将“计划覆盖”与“已有契约”分开；清除将其他模块实现误读为本模块完成的表述 | 更新 `editor-core/editor-api/README.md` |

## 5. 建议实施顺序与验收标准

| 顺序 | 阶段 | 交付结果 | 完成条件 |
|---|---|---|---|
| 1 | P0 模型一致性 | 坐标、光标、值类型、集合所有权规则稳定 | scalar/CRLF/EOF/Long 边界和属性测试通过 |
| 2 | P1 文档契约 | Snapshot、transaction、delta、history、lifecycle、lease 契约可验证 | 版本、原子性、生命周期、竞态与错误路径测试通过 |
| 3 | P2 控制面契约 | Facade、Session、Engine、Command、Extension 语义明确 | 命令分发/状态订阅/能力声明/close 语义测试通过 |
| 4 | P3 交互边界 | Input、Widget、Layout 契约一致 | IME 状态机、配置兼容、布局不变量测试通过 |
| 5 | P4 能力边界 | Language、Features、Encoding 契约完整 | stale result、能力缺失、集合不可变、编码检测和转换边界测试通过 |
| 6 | P5 LSP | LSP 生命周期、URI、位置和编辑映射稳定 | 连接状态、URI round-trip、UTF 编码和 workspace edit 边界测试通过 |
| 7 | P6 发布质量 | API 清单、兼容文档、CI 门禁 | public API surface 审核、消费方编译、全部模块测试通过 |

## 6. 每个事项的完成判定

只有同时满足下列条件，才可在本地图中标记为完成：

- **契约**：公开方法和模型定义完整，KDoc 说明坐标单位、版本、线程、取消、错误和资源所有权。
- **不变量**：构造时校验与跨对象校验边界清晰，不依赖调用方猜测。
- **不可变性**：集合和输入数据的所有权明确，已发布状态不会被调用方后续修改。
- **测试**：包含正常路径、边界、非法输入、并发/取消、版本冲突和生命周期测试。
- **兼容性**：确认新增/修改公共签名不会无意破坏现有消费者；必要时提供 deprecated bridge。
- **文档**：README、API 清单和兼容说明与实际源码一致。

本地图不把其他模块的 BUILD、DEVICE、PERF 结果当作 editor-api 的完成标准；外部实现是否接入，只能作为相应 API 的集成状态附注。

## 7. 本次审计后的关键结论

1. 不应新增 `DocumentOffsetTransformer.kt`：本模块已有 `document/EditDeltaTransformer.kt`，应审计和完善现有实现及测试。
2. 不应新增另一套 Cursor 或 CursorSet：`model/EditorCursor.kt` 与 `model/EditorCursorSet.kt` 已经承担单/多光标模型。
3. 不应新增 Document/Page Cache/Streaming IO 的内部实现类：本模块已经定义相应公共契约；具体实现属于存储/IO 所属模块。
4. 不应把 ATS/TSH parser、LSP transport、Compose widget 或 Piece Tree 实现加入本模块。
5. 当前最值得优先处理的是跨 API 的契约一致性与测试缺口：版本/范围绑定、异步 stale result、生命周期和事件顺序、集合不可变性、能力声明与 provider 一致性。
6. 这份地图反映的是本次源码审计中可见的模块状态；没有源码或测试证据的功能不标记为已实现，也不凭其他模块 README 的描述推断其已接入。



## 2026-12-11 main-branch update — Extension metadata and lifecycle contracts

The extension contract now validates lowercase stable extension IDs, Semantic Versioning 2.0.0
versions and immutable required-capability identifiers. Capability resolution reports missing
requirements explicitly. `EditorExtensionRegistration` pairs executable extensions with metadata,
rejects ID mismatches and defines deterministic precedence (priority descending, stable ID
ascending). Language-session ownership and session-scoped command-handler lifetime are documented.

The registry decision is resolved: `editor-api` exposes validated registration metadata and
ordering, but does not own the extension registry runtime. Duplicate collision policy, persistence,
enable/disable state, permission enforcement and extension-wide disposal belong to the host
extension runtime. This keeps the API module a stable contract layer rather than an implementation
container.

Files changed: `extension/EditorExtension.kt`,
`extension/EditorExtensionContractTest.kt`, and `editor-api/README.md`. Unit tests cover identity,
SemVer, defensive collection ownership, missing capability resolution, registration identity and
deterministic ordering. Host-level lifecycle and failure-propagation tests remain outstanding.

## 2026-12-11 main-branch update — Session state observation

The `:editor-core:editor-api` session contract now exposes `EditorSession.stateFlow: StateFlow<EditorState>` as the canonical hot, read-only state stream. `EditorSession.state` is a synchronous projection of `stateFlow.value`; the API exports `kotlinx-coroutines-core` because the reactive type is part of the public signature. This does not move event-stream responsibilities into editor-api: conflated state belongs to the session contract, while discrete domain events remain in `editor-event`.

The callback compatibility contract is now explicit: `addStateListener` does not replay the current value (consumers obtain initial state from `stateFlow.value`); notifications are ordered, serialized, dispatched after publication and outside mutation locks; listener failures are isolated; reentrant updates are queued; subscription close is idempotent and does not wait for an in-flight callback. Session close is idempotent, freezes the final state and leaves the StateFlow readable without completing it.

Files changed: `session/EditorSession.kt`, `editor-api/build.gradle.kts`, `DefaultEditorFacadeTest.kt`, and `editor-api/README.md`. The synchronous state projection is covered by a unit test. The complete editor-api validation workflow must pass before this change is marked BUILD/UNIT_TEST verified. Remaining P2 work includes document-version/cursor synchronization tests, configuration boundary tests, engine capability semantics, command dispatch/cancellation, and extension lifecycle contracts.


## 2026-12-12 — Language metadata collection ownership

`LanguageDescriptor` snapshots file extensions, MIME types and aliases into insertion-ordered unmodifiable sets. `SyntaxToken` snapshots modifiers, and `DocumentSymbol` snapshots its child list; the symbol graph remains stable because each child is itself immutable. The language result DTOs now also snapshot `CompletionItem` edit/commit/command payloads, `Diagnostic` tags/related information, `CodeAction` edits/diagnostics, `HoverInformation.contents`, `SignatureInformation.parameters`, `SignatureHelp.signatures` and `CompletionList.items`. The converted collection-bearing value types preserve constructor shape, `componentN`, defaulted `copy`, structural equality, hash code and generated-style `toString` behavior.

Contract tests cover caller-owned collection mutation, mutation through forced mutable casts, destructuring, copy and structural value semantics across the language DTO boundary. This completes the collection ownership pass for `EditorLanguage.kt` and `LanguageFeatureModels.kt` only; feature/workspace and input DTOs remain open. No BUILD/UNIT_TEST completion is claimed until the validation workflow for the PR succeeds.


## 2026-12-12 — Symbol resolution snapshot-bound validation

`SymbolResolutionResult.validateAgainst(request)` now binds a provider result to the exact `DocumentSnapshot` identity and version. A mismatch throws `StaleSymbolResolutionException`; it is not normalized into `null` or an empty symbol list. Validation traverses the complete tree iteratively, enforces the total `maxSymbols` budget, ensures every symbol range fits within `snapshot.byteLength`, ensures every child range is contained by its parent, and enforces `includeChildren=false`.

`DocumentSymbolResolver.resolveValidated(request)` is the checked host-facing path: it preserves `null` as the no-result outcome and validates every non-null result before returning it. The raw `resolve()` contract remains available for compatibility, so hosts must use the checked path or perform equivalent validation before publication. Provider priority selection, cancellation/close races and actual parser/index behavior remain outside this API-only change.


## Main branch reconciliation — 2026-12-12

本文件仍然只覆盖 `:editor-core:editor-api` 的公共契约，不是整个 Editor Core 的开发路线。历史分支/旧 SHA 只表示当时的审计基线，不表示当前开发分支。

在历史 main HEAD `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`：

- editor-api 的生产契约和测试源码已经存在；这些仍属于 CONTRACT / TEST SOURCE，不能据此宣称 document-model、editor-input、editor-command、Compose renderer 或 language provider 已完成。
- document-model 已有独立实现模块，但它的 transaction coordinator 尚未接管公共 EditorDocument owner。
- editor-event 已有 Flow Event adapter，但文档/session producer 尚未接线。
- 本模块后续只补足公共契约的明确性、正确性和兼容性；具体实现仍由各 owner 模块负责。
- 当前 exact-head Actions Core Validation #383 失败于 Compose renderer/instrumentation test source 编译（`assertDoesNotExist` unresolved）。因此本模块相关 BUILD/UNIT_TEST 不能仅凭历史测试源码标记通过。

完整模块进度与依赖顺序以 [Editor Core 全面开发计划](EDITOR_CORE_COMPREHENSIVE_DEVELOPMENT_PLAN.md) 和 [全面源码地图](EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md) 为准。


## Latest main validation note — 2026-12-12

Latest main HEAD is `5f7c27b1cac06b3b918391f276a6c170f7d429f4`; its production source baseline is `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`. Flow Event Core Verification #322 and Editor Core/Flow Event Validation #846 both failed during `:flow-event:flow-event-core:compileKotlin` (unresolved `onAwait`, duplicate `EventId` and `EventSequence`); tests did not run. Build Android APK #3352 is in progress. The Editor Runtime task did not reach its own compile/test phase; no successful exact-head editor-api/Editor Runtime validation is recorded. The editor-domain Flow adapter is owned by `:editor-core:editor-runtime`, not a standalone `:editor-core:editor-event` project.

