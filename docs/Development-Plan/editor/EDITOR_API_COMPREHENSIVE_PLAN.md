# Editor API 全面开发计划与架构规范

> 状态：规划与 API/LSP4J 基础实现阶段。文档中的目标能力只有在对应实现、构建、测试和设备验证完成后才能标记为可用。
> LSP 协议栈强制标准：Eclipse LSP4J 1.0.0；禁止自行实现 JSON-RPC/LSP 协议、消息编解码或协议 DTO 替代 LSP4J。

## 1. 目标与范围

建立 ZeroStudio 原生 Android 编辑器的稳定公共 API 和实现边界，支持代码编辑、通用文本编辑、IDE 语言智能和 100 MiB 级大文件。API 应能被 Compose UI、文档存储、Tree-sitter/TSH、Sora Language Adapter、LSP4J 客户端及未来插件复用，而不将 UI 框架或某个编辑引擎泄漏到公共文档模型。

核心目标：
- 完整文本编辑生命周期：打开、读取、编辑、事务、撤销/重做、保存、外部变更、恢复。
- 64 位文档偏移、版本化快照、Piece Tree 权威存储、无损分页、流式 I/O。
- 原生 Jetpack Compose 编辑表面；禁止继承 Sora CodeEditor，禁止 AndroidView 包装编辑器。
- 本地语法能力：Tree-sitter/TSH 增量解析、语法树、捕获、错误恢复、诊断和结构导航。
- 语言服务：所有标准 LSP 协议类型、JSON-RPC 传输和消息分发必须来自 LSP4J。
- 代码编辑与纯文本编辑共享核心模型，按能力和文档规模启用不同服务。
- 模块化、可测试、可取消、可观测、可降级。

## 2. 强制技术决策

### 2.1 LSP4J 是唯一协议栈

统一使用：
- `org.eclipse.lsp4j:org.eclipse.lsp4j:1.0.0`
- `org.eclipse.lsp4j:org.eclipse.lsp4j.jsonrpc:1.0.0`

API 层直接使用 LSP4J 的 `LanguageServer`、`LanguageClient`、`InitializeParams`、`InitializeResult`、`ClientCapabilities`、`ServerCapabilities`、`TextDocumentService`、`WorkspaceService`、`Position`、`Range`、`Diagnostic`、`CompletionItem`、`TextEdit`、`WorkspaceEdit` 等官方类型。ZeroStudio 只定义编辑器领域模型、生命周期、传输和适配契约，不复制一套 LSP DTO。

正式运行时必须使用 LSP4J `LSPLauncher` / `Launcher`、LSP4J JSON-RPC、官方服务接口及其取消语义。禁止：
- 自行拼装 Content-Length JSON-RPC 帧或手写 JSON-RPC parser/serializer；
- 自定义标准 LSP method 名称、请求 ID、错误码、能力对象或协议消息 DTO；
- 在 API、client、model、runtime 模块中引入第二套 LSP 协议实现；
- 用 Sora Language 或 Tree-sitter 的接口冒充 LSP。

扩展协议只能通过 LSP4J 支持的扩展服务接口、`@JsonRequest` / `@JsonNotification` 与 LSP4J Launcher 扩展，不得破坏标准服务兼容性。

### 2.2 文档坐标与 LSP 坐标分离

- ZeroStudio 权威位置：64 位全局字节偏移 `TextOffset(Long)`。
- 文档逻辑位置：`TextPosition(line: Long, columnUtf16: Int)`。
- LSP 位置：LSP4J `Position(line: Int, character: Int)`；客户端在 initialize 时只声明 `PositionEncodingKind.UTF16`，并校验服务端未协商成其他编码。character 按 UTF-16 code unit 计数。
- Compose 视觉位置：视觉行、像素偏移和布局列，仅由 editor-layout/editor-viewport 管理。
- 所有转换必须经过版本绑定的 `LspPositionMapper`；禁止直接强转、截断或把 byte offset 当 UTF-16 offset。
- 行号超出 LSP Int 范围、偏移落在 UTF-8 多字节字符中间、无效代理对等情况必须显式失败或按明确的替换策略处理。

### 2.3 100 MiB 大文档与标准 LSP 的边界

标准 LSP `textDocument/didOpen` 携带完整文本字符串；不能假定 LSP 能原生流式打开 100 MiB 文档。因此：
- Piece Tree + 分页 + 流式 I/O 始终是唯一权威文档。
- LSP 小/中型文档可按能力使用 full 或 incremental sync。
- 对超出配置阈值的大文档，默认禁用要求全量 `didOpen` 的标准 LSP 会话，除非对应语言服务器提供经验证的非标准分块/虚拟文档扩展。
- 大文件继续由 Tree-sitter/TSH、本地索引、分页搜索和流式分析提供基础能力。
- 不得为满足 LSP 而隐式创建完整 String、CharArray 或 ByteArray 副本。
- LSP 对大文件的降级状态、原因和阈值必须对 UI/诊断可见。

### 2.4 线程、取消和版本语义

- 所有 LSP 请求使用 LSP4J 返回的 CompletableFuture；取消请求时取消对应 future，并在本地分析中协作检查取消标记。
- 不允许在 LSP4J 消息分发线程上执行阻塞磁盘 I/O、全文件解析或等待另一个 RPC。
- 文档版本、LSP version、Workspace URI、会话 generation 必须关联；迟到结果必须丢弃。
- 初始化顺序：启动传输 → LSP4J Launcher 监听 → initialize → 检查 InitializeResult / ServerCapabilities → initialized → 文档同步。
- 关闭顺序：停止新请求 → didClose 文档 → shutdown → exit → 关闭 Launcher/流 → 结束子进程。
- 服务崩溃应进入可观察状态，提供有限次数退避重启，不自动覆盖文档内容。

## 3. 模块职责与依赖方向

现有 settings.gradle.kts 已声明 editor-lsp、editor-lsp-client、editor-lsp-model 等模块；优先复用，禁止重复建相同职责模块。

| 模块 | 职责 | LSP4J 依赖规则 |
| --- | --- | --- |
| editor-api | 稳定公共领域 API、会话契约、能力、LSP4J 类型入口 | `api(libs.common.org.eclipse.lsp4j)`；公开签名直接使用官方类型 |
| editor-lsp-model | LSP4J 初始化/能力/文档同步/位置映射/编辑映射契约 | `api(libs.common.org.eclipse.lsp4j)` |
| editor-lsp-client | LSP4J LanguageClient、LSPLauncher、进程/流传输、连接生命周期 | `implementation` 或按公共签名使用 `api` LSP4J 与 JSON-RPC |
| editor-lsp | LSP 服务注册、工作区路由、语言服务器会话编排、错误恢复 | 依赖 editor-api、editor-lsp-model、editor-lsp-client |
| editor-language | 语言身份、语言能力路由、统一结果与本地服务调度 | 只依赖 editor-api，不依赖具体 LSP 传输 |
| editor-treesitter / editor-language-ats | 本地语法树、增量解析、TSH/ATS 规则和捕获 | 不依赖 LSP4J |
| sora-editor | Sora Language 分析/补全/缩进等受控适配 | 不依赖 LSP4J，除非做显式互操作桥 |
| document-* | 权威文档、Piece Tree、分页、恢复、I/O | 不依赖 LSP4J、Compose、Sora |
| editor-input / layout / rendering / viewport | 输入、IME、布局、绘制、视口 | 不依赖 LSP4J 协议类型 |
| editor-ui | 原生 Compose + Material 3 控件和交互 | 依赖 editor-api，不直接依赖 LSP4J client |

依赖方向：
```
Compose UI ──> editor-api <── editor-model
                  ▲
       ┌──────────┼───────────────┐
       │          │               │
 document-*  editor-language  editor-lsp
                                  │
                       editor-lsp-model
                                  │
                       editor-lsp-client
                                  │
                         Eclipse LSP4J
```

## 4. editor-api 公共 API 完整能力域

### 4.1 身份、配置与能力声明
- DocumentId、WorkspaceId、ProjectId、LanguageId、EditorInstanceId。
- DocumentVersion、SessionGeneration、RequestId。
- EditorMode：CODE、PLAIN_TEXT、LARGE_TEXT、READ_ONLY、HEX/DIFF（后续）。
- EditorConfiguration：字体、行距、Tab、软换行、行号、相对行号、Gutter、空白、括号、补全、格式化、EOL、编码策略等。
- EngineCapabilities：supported / experimental / unavailable，能力必须有来源和降级原因。
- EditorProfile：设备能力、文档规模、语言服务配置和性能预算。

### 4.2 文档与事务
- DocumentSnapshot：不可变版本快照、有限范围读取、byteLength/lineCount、offset/position 映射。
- EditTransaction：expectedVersion、非重叠编辑、编辑来源、事务标签。
- EditResult：旧/新版本和受影响范围。
- Undo/Redo：分组、合并、边界、外部修改策略。
- Save：编码/BOM/EOL/final newline/trailing whitespace 策略、原子保存、冲突。
- DocumentChange：增量变更、变更来源、旧新版本。
- Recovery：检查点、日志、恢复会话。
- ExternalChange：mtime/hash、冲突、重载/合并。

### 4.3 位置、选择与编辑命令
- 字节偏移、UTF-16 逻辑位置、视觉位置转换。
- 单/多光标、多选区、矩形选区、主选区。
- 字符、词、行、语法节点、括号块、页面、文档边界导航。
- 输入、删除、替换、粘贴、剪切、复制、缩进、注释、行移动/复制/合并/拆分/排序/去重。
- 命令可撤销性、可重入性、前置条件、能力门控和结果。

### 4.4 语言智能能力
- Syntax Tokens、Semantic Tokens、Diagnostics、Related Information。
- Completion / Resolve、Signature Help、Hover。
- Definition、Declaration、Type Definition、Implementation、References。
- Document Symbols、Workspace Symbols、Folding、Selection Ranges。
- Code Actions、Quick Fix、Rename、Formatting、Range Formatting、On-Type Formatting。
- Inlay Hints、Code Lens、Document Links、Document Highlights。
- Call Hierarchy、Type Hierarchy、Moniker、Inline Values（按 LSP 版本/服务器能力）。
- 所有标准 LSP 数据直接使用 LSP4J 类型；本地 Tree-sitter/ATS 结果保留自己的内部领域模型并映射到 Editor API。

### 4.5 搜索、Diff、重构和工作区
- 文档/工作区全文搜索、正则、大小写、整词、路径过滤、跨页结果。
- 批量替换预览、版本检查、原子事务。
- Diff、三方合并、冲突块和行映射。
- WorkspaceEdit、文件创建/删除/重命名、跨文件事务。
- Refactoring Preview、变更分组、回滚、失败恢复。

### 4.6 视口、布局与渲染数据
- Viewport、可见逻辑行/视觉行、水平/垂直滚动。
- Folding、Sticky Scroll、Breadcrumb、Gutter、行号、Minimap。
- Decoration 分层：语法、诊断、搜索、Diff、断点、执行位置、用户标注。
- 超长行分段、软换行、字体测量缓存、布局失效区间。
- API 不暴露 Compose DrawScope、Canvas、View、Paint 或 Sora Span。

### 4.7 输入与平台适配
- IME composing、commit、deleteSurroundingText、ExtractedText 等平台事件的领域映射。
- 硬件键盘、快捷键、选择句柄、长按、拖动、鼠标/触控板。
- 剪贴板、上下文菜单、Magnifier、无障碍语义。
- API 不暴露 Android View 或 Activity。

### 4.8 扩展与插件
- EditorExtension、LanguageProvider、CommandProvider、DecorationProvider。
- FeatureProvider、DocumentProvider、FormatterProvider、SearchProvider。
- 能力声明、版本兼容、优先级、冲突检测、沙箱权限和生命周期。
- 插件不得绕过文档事务直接修改内部 Piece Tree。

## 5. LSP4J 正式架构

### 5.1 连接和传输
首发支持 stdio 子进程：
- ProcessBuilder 启动语言服务器；stdin/stdout 专供 LSP4J JSON-RPC，stderr 独立消费。
- LSP4J `LSPLauncher.createClientLauncher(LanguageClient, InputStream, OutputStream)` 创建远端 `LanguageServer` 代理。
- `Launcher.startListening()` 异步接收通知/请求。
- 后续增加 TCP/Unix domain socket/ContentProvider bridge 时，仍使用 LSP4J Launcher 和 StreamMessageProducer/Consumer，不自建协议。
- 子进程环境变量、工作目录、参数、资源限制、stderr 日志和退出码均可观测。

### 5.2 初始化和能力协商
- InitializeParams：processId、clientInfo、locale、rootUri/workspaceFolders、initializationOptions、ClientCapabilities、trace。
- InitializeResult：serverInfo、ServerCapabilities、experimental。
- initialized 通知之后才发送 didOpen/didChange。
- 记录静态能力与动态注册能力；支持 workspace/didChangeConfiguration、workspace/didChangeWatchedFiles、workspace folders。
- 对不支持的 LSP feature 禁止发起请求；能力动态变化时刷新 UI 状态。

### 5.3 文档同步
- TextDocumentItem / VersionedTextDocumentIdentifier / TextDocumentContentChangeEvent 全部采用 LSP4J 类型。
- 按 LSP4J `ServerCapabilities.textDocumentSync` 解析 NONE/FULL/INCREMENTAL、openClose 与 save；FULL 使用有界 post-edit 快照，INCREMENTAL 使用版本化范围编辑。
- 对多光标事务，生成确定顺序、互不重叠的变更事件。
- LSP 行列始终是 UTF-16；映射前后校验 document version。
- 大文档超过阈值时不发送全量 didOpen；本地 Tree-sitter/TSH 仍可用。
- 文档 URI 由统一 UriProvider 生成；Android SAF URI 与服务器可访问的 workspace URI 不可直接假定相同，必须配置文件映射/镜像策略。

### 5.4 语言功能
按 LSP4J 服务接口映射：
- TextDocumentService：completion、hover、signatureHelp、definition、declaration、typeDefinition、implementation、references、documentHighlight、documentSymbol、codeAction、codeLens、documentLink、formatting、rangeFormatting、onTypeFormatting、rename、foldingRange、selectionRange、semanticTokens、inlayHint、diagnostic。
- WorkspaceService：workspaceSymbol、executeCommand、workspaceFolders、configuration、watchedFiles、workspace diagnostics 等。
- LanguageClient：publishDiagnostics、showMessage、showMessageRequest、logMessage、telemetryEvent、registerCapability、unregisterCapability、workspace/applyEdit、progress、refresh 等。
- 只根据服务端声明能力与客户端能力协商结果调用对应方法。

### 5.5 WorkspaceEdit 与事务安全
- 将 LSP4J WorkspaceEdit 转换为 ZeroStudio 内部编辑计划。
- 先解析 TextDocumentEdit、CreateFile、RenameFile、DeleteFile 和 Annotation，再构建 Preview。
- 对每个文档核对 URI、文档版本、编辑范围、编码边界和冲突。
- 所有变更经 document transaction coordinator 执行；不允许 LSP 服务直接写文件或绕过撤销栈。
- 多文档操作需要事务日志与失败补偿；若底层文件系统不能原子提交，必须报告部分失败。

### 5.6 安全与可靠性
- 服务器配置来源可信、命令路径校验、工作区信任和权限确认。
- 环境变量白名单/覆盖策略、工作目录约束、文件 URI 权限、网络/进程权限提示。
- JSON-RPC 日志默认脱敏，不记录源代码全文、密钥或访问令牌。
- 请求超时、取消、崩溃重启、stderr 限流、消息大小上限。
- 防止服务器返回超大诊断/补全/语义令牌导致内存峰值。
- 自定义协议扩展必须命名空间隔离和版本协商。

## 6. 本地语法与 Sora 能力边界

- Tree-sitter/TSH：负责本地增量语法树、结构化查询、语法错误、局部结构分析和离线能力。
- Sora：仅适配经过审计的 Language/Analyzer/Formatter/Completion/Indent/Newline/SymbolPairs 等语言服务原语；不采用其 View 层。
- LSP4J：负责外部语言服务器的标准协议交互。
- 三者通过统一 Editor API 能力路由组合；不能互相冒充。
- 冲突优先级必须配置：本地语法 token 与 LSP semantic token 分层合成；诊断按来源去重；补全按 provider 评分与能力优先级合并。

## 7. 完整测试矩阵

### API 单元测试
- 坐标：ASCII、UTF-8 多字节、BMP、代理对、组合字符、CRLF、CR、LF、空行、EOF。
- 事务：重叠编辑、同位置插入、跨页编辑、版本冲突、回滚、撤销/重做。
- 快照：并发读取、不可变性、版本一致性。
- 能力：supported/experimental/unavailable 与降级原因。

### LSP4J 测试
- LSP4J client/server loopback，初始化、能力协商、didOpen/didChange/didClose。
- Completion、Hover、Definition、References、Diagnostics、CodeAction、Rename、Formatting、SemanticTokens。
- 动态注册/注销、workspace/applyEdit、进度、错误码、取消和关闭。
- UTF-16 Position 与 64 位 byte offset 往返属性测试。
- 子进程退出、stderr 洪泛、stdout 非协议日志、断流、超时、重启。
- WorkspaceEdit 多文件冲突和失败补偿。

### 大文件与性能
- 1 MiB、10 MiB、100 MiB；数百万行；超长单行；混合 EOL；非法字节。
- 冷打开、首屏、滚动、编辑、撤销、搜索、保存、恢复、外部变化。
- LSP 阈值前后验证：阈值内同步；阈值外不全量 materialize。
- 记录 Java Heap、Native Heap、PSS、mmap、页面缓存、解析缓存、LSP 快照和 GC。
- 所有基准报告设备、Android 版本、构建类型、文件数据集和提交 SHA。

### Compose 设备测试
- Gboard/第三方 IME、硬件键盘、组合输入、光标/选择、长按、拖动、缩放、无障碍。
- 不允许 AndroidView 或 CodeEditor View 出现在编辑器主界面依赖树。

## 8. 里程碑与交付

| 里程碑 | 交付物 | 完成条件 |
| --- | --- | --- |
| M0 API 契约 | editor-api 全域契约、KDoc、坐标规范 | API 不含 View/Compose/Sora；LSP 类型来自 LSP4J |
| M1 LSP 基础 | LSP4J 依赖、连接契约、PositionMapper、EditMapper | API 编译、映射单测通过 |
| M2 LSP 客户端 | LSPLauncher 连接、stdio transport、LanguageClient | loopback/子进程握手测试通过 |
| M3 文档桥接 | didOpen/change/save/close、URI、版本同步 | 小文档完整同步；大文档安全降级 |
| M4 语言服务 | completion/navigation/diagnostics/refactor/semantic tokens | 服务器能力协商和功能测试通过 |
| M5 本地语言服务 | Tree-sitter/ATS/Sora adapters | 统一路由和来源优先级通过 |
| M6 文档引擎 | Piece Tree、分页、流式 IO、恢复 | 100 MiB 字节级一致和性能门槛 |
| M7 Compose 编辑器 | 输入、布局、绘制、Gutter、选择、菜单 | 设备 IME/触控/无障碍通过 |
| M8 IDE 集成 | 多文件、Diff、Git、工作区、插件 | 完整工作流和错误恢复通过 |

状态标记严格区分 SPEC、API、IMPLEMENTED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF；禁止用“接口已定义”表示“功能已实现”。

## 9. 本次实施范围

本次代码落地优先完成：
1. editor-api 对 LSP4J 1.0.0 的公开 API 依赖。
2. LSP 生命周期/传输/会话契约，公开签名直接使用 LSP4J 官方类型。
3. LSP Position 与 64 位字节偏移之间的版本化转换器。
4. LSP4J TextEdit 到 Editor EditTransaction 的安全映射。
5. editor-lsp-client 中基于 LSP4J LSPLauncher 的真实 stdio 连接骨架。
6. editor-lsp-model、editor-lsp、editor-lsp-client 的依赖关系。
7. API/LSP 测试与后续实现任务清单。

本次不宣称已完成所有语言服务器功能、100 MiB LSP 全量同步或 Compose 编辑器 UI。


## 10. 当前实现状态

### 10.1 当前分支已落地的第一批代码

以下是当前 PR 分支已提交的代码，不等同于所有里程碑完成：

| 区域 | 已落地文件 | 实际范围 |
| --- | --- | --- |
| API LSP 契约 | `editor-api/lsp/LspContracts.kt` | LSP4J LanguageServer/LanguageClient/Capabilities/Initialize 类型、会话与传输契约、客户端事件接口 |
| 坐标转换 | `editor-api/lsp/LspPositionMapper.kt` | 快照绑定的 LSP UTF-16 ↔ 64 位文档 byte offset 转换 |
| 编辑映射 | `editor-api/lsp/LspTextEditMapper.kt` | LSP4J TextEdit 转版本校验的 EditTransaction |
| URI 映射 | `editor-api/lsp/LspDocumentUriMapper.kt` | DocumentId 与语言服务器可访问 URI 的显式映射 |
| 文档生命周期 API | `document/DocumentLifecycle.kt` | Open/Save/SaveAs/Reload/外部修改检测契约 |
| 编辑命令扩展 | `command/AdvancedEditorCommands.kt` | 多光标、词/行导航、括号、Snippet、LSP 命令等强类型命令 |
| 输入契约 | `input/EditorInputContracts.kt` | 平台无关 IME composing、commit/delete、硬件键盘、剪贴板和指针事件 |
| 布局契约 | `layout/EditorLayoutContracts.kt` | 有界可见范围布局、逻辑行/视觉行片段、文本 run、hit-test 与坐标映射 |
| LSP4J 连接 | `editor-lsp-client/Lsp4jClientConnector.kt` | 官方 LSPLauncher client launcher 和 LanguageServer 远端代理 |
| stdio 子进程 | `editor-lsp-client/ProcessLspTransport.kt` | ProcessBuilder、stdout 协议流、stderr 独立消费和关闭 |
| LanguageClient | `editor-lsp-client/ForwardingLanguageClient.kt` | LSP4J LanguageClient 回调、动态注册、配置、进度、刷新等通知 |
| 文档同步 | `editor-lsp-model/LspDocumentSyncAdapter.kt`、`LspDocumentSyncSettingsResolver.kt` | 有界 didOpen、FULL/INCREMENTAL/NONE、openClose/save 能力解析和版本化 didChange 参数 |
| 文档同步编排 | `editor-lsp/LspDocumentSyncCoordinator.kt` | 通过 LSP4J TextDocumentService 实际发送文档生命周期通知 |
| Session | `editor-lsp/Lsp4jSession.kt` / `Lsp4jSessionFactory.kt` | initialize/initialized/shutdown/exit 与默认 LSP4J connector |
| 多服务管理 | `editor-lsp/LspSessionRegistry.kt` | 多 Language Server session 注册和语言路由 |
| 请求取消 | `editor-lsp/LspRequestRegistry.kt` | 按 DocumentId/DocumentVersion 跟踪并取消 LSP4J CompletableFuture |
| 测试 | `LspPositionMapperTest.kt`、`LspDocumentSyncAdapterTest.kt`、`LspDocumentSyncSettingsResolverTest.kt` | UTF-8/UTF-16 往返、同步模式和能力协商测试源码 |

版本目录已有 `lsp4jVersion = "1.0.0"`、`common-org-eclipse-lsp4j` 和 `common-lsp4j-jsonrpc` 别名；本次直接复用，不另建重复版本声明。

## 10.2 当前尚未完成的关键工作

1. **WorkspaceEdit 完整事务桥**：处理 LSP4J `WorkspaceEdit.changes` 与 `documentChanges`，包括 TextDocumentEdit、CreateFile、RenameFile、DeleteFile、版本校验、Preview、回滚与跨文档失败补偿。
2. **能力协商与动态注册路由**：将 ServerCapabilities、RegistrationParams、UnregistrationParams 转成实时 Feature Registry；不支持的功能不得调用。
3. **LSP Feature Facade**：为 Completion、Hover、SignatureHelp、Definition/Declaration/TypeDefinition/Implementation、References、Symbols、Folding、CodeAction、Rename、Formatting、SemanticTokens、InlayHint、CodeLens、Diagnostics、Call/Type Hierarchy 建立带能力门控/版本/取消/超时的统一调用入口；请求和结果继续使用 LSP4J 类型。
4. **URI/文件系统桥**：实现 SAF URI、缓存镜像、工作区路径、远程 URI、权限和读写能力映射；不可把 content URI 直接假定为子进程可读文件。
5. **传输健壮性**：进程退出观察、退出码、启动超时、请求超时、stderr 限流、消息大小限制、崩溃重启与会话隔离。
6. **客户端完整回调**：将 applyEdit 接入多文档事务协调器；实现 showMessage/showDocument/configuration/workspaceFolders/progress 和 refresh 回调的 UI/工作区处理。
7. **测试**：LSP4J loopback client/server、stdio fixture server、初始化、能力协商、请求取消、文档增量同步、WorkspaceEdit、服务器退出与重启。
8. **构建验证**：`.github/workflows/editor-core-validation.yml` 已覆盖 editor-api、editor-lsp-model、editor-lsp-client、editor-lsp 的 compile/test。PR #615 head `ef8aca6886b98eb7bae5f6ce49b7229003e2e98a` 的 Run #709 已完成但失败：`:editor-core:editor-api:compileDebugKotlin` 在未被 PR 修改的 `features/EditorFeatureContracts.kt` 中找不到 `immutableMap` / `immutableList` / `immutableSet`（约第 439–635 行）。本 PR 新增的生命周期/Fragment 测试尚未进入执行阶段；BUILD/UNIT_TEST 不得标记通过。

## 10.3 当前状态标签

- API 基础契约：API
- LSP4J 依赖和连接实现：IMPLEMENTED（尚待构建验证）
- 坐标映射：IMPLEMENTED（UTF-8/UTF-16/UTF-32 契约与 LSP4J 映射已写入；底层 Piece Tree 动态索引仍待实现）
- LSP 文档同步：IMPLEMENTED（小文件/阈值内路径；尚待协议集成测试）
- 100 MiB 标准 LSP 同步：UNSUPPORTED BY DEFAULT（标准 didOpen 要求完整文本；明确降级）
- WorkspaceEdit 多文件事务：SPEC
- 完整语言特性路由：SPEC
- Compose 原生编辑器 surface：SPEC
- 设备/性能验证：NOT RUN


### LSP 同步和位置编码的实际协商规则

- `Lsp4jSessionFactory` 将 LSP4J `GeneralClientCapabilities.positionEncodings` 设置为 `utf-16`、`utf-8`、`utf-32`，并将 UTF-16 放在首位以保持兼容性。
- `Lsp4jSession.initialize()` 读取 `InitializeResult.capabilities.positionEncoding`；省略时按 LSP 规范默认 UTF-16，其他三种编码均通过显式坐标适配器转换。
- `LspDocumentSyncSettingsResolver` 从 LSP4J `ServerCapabilities.textDocumentSync` 解析旧式 `TextDocumentSyncKind` 和新版 `TextDocumentSyncOptions`。
- `LspDocumentSyncCoordinator` 按协商结果发送/抑制 didOpen、didChange、didSave、didClose；FULL 与 INCREMENTAL 路径分开，FULL 更新需要有界 post-edit snapshot。


## 11. 本轮生产源码推进（2026-12-11）

本节只记录已写入当前分支的生产源码；接口定义、模块依赖、CI 配置和可运行实现分别列出，不把计划项标记成已完成。

### 11.1 已实现：Piece Tree 大文本存储

实现归属：
- `editor-core/document-storage/PieceTreeDocumentBuffer.kt`
- 底层唯一文本引擎：`:editor-core:piecetable` / `PieceTreeTextBuffer`

当前生产能力：
- `InputStreamReader` + 64 KiB 字符块流式解码，交给 `PieceTreeTextBufferBuilder`，处理跨读取边界的多字节字符、CRLF 和代理对。
- 通过 `PieceTreeSnapshot` 读取稳定快照和有限窗口。
- 通过 `applyEditsWithSliceUndo`、`applySliceEdits` 建立片段引用式撤销/重做，避免大段删除文本复制成额外 String。
- 通过 Piece Tree `find` 执行受结果数量限制、支持取消检查的正则搜索。
- `writeTo` 对快照逐片写出并支持 BOM，不把全文合并为 String 或 ByteArray。
- 依据垃圾文本量/片段数阈值显式执行 `compactIfNeeded`；不在输入和读取路径自动压缩。
- 每个文档一把读写锁；编辑/压缩互斥，快照读取不阻塞后续编辑。

坐标边界：该底层适配器使用 Piece Tree 原生 UTF-16 code-unit Int 坐标。它不会把公共 API 的 64 位 UTF-8 byte offset 强制转换成 Int；公开文档坐标桥接仍需单独实现并通过 Unicode/编码测试。

### 11.2 已实现：Piece Tree 有界页缓存

实现归属：
- `editor-core/document-paging/PieceTreePageCache.kt`

能力：
- 从不可变 Piece Tree 快照读取固定 UTF-16 窗口。
- 缓存键包含文档版本和页索引。
- 发现新版本时淘汰旧页。
- 以 UTF-16 存储估算字节数并按 LRU 预算淘汰。
- 页只是缓存窗口，不拥有文本，也不能独立编辑。

### 11.3 已实现：LSP 服务器配置注册模型

实现归属：
- `editor-lsp-model/LspServerDefinition.kt`
- `editor-lsp-model/LspServerDefinitionStore.kt`

正式配置支持：
- 每个服务器一个 `servers/<id>.json` 文件，文件名是唯一 ID。
- `enabled` 默认 false；保存草稿不会启动服务器。
- 扩展名、languageId 映射、root/rootMarkers、initializationOptions、initializeTimeout。
- `connection.type`：`auto`、`process`、`socket`。
- `auto` 生成稳定端口；本地应用工具链命令优先，找不到时生成 Termux socat bridge 命令。
- `socket` 可连接现有 TCP 服务，也可附带 Termux 启动命令。
- JSONC 注释和尾逗号解析、定义校验、无文件写入的 preset/template draft、原子保存、删除和状态列表。
- 默认目录由宿主传入，提供 `<externalFilesDir>/lsp/servers` 构造函数，不硬编码应用包名。

### 11.4 已实现：三类 LSP4J 传输解析与 Session 编排

实现归属：
- `editor-lsp-client/LspServerTransportFactory.kt`
- `editor-lsp/Lsp4jSessionFactory.kt`
- `editor-lsp/LspServerSessionManager.kt`

传输行为：
- `process`：只运行应用本地可执行文件；不存在时明确失败，不静默转 Termux。
- `socket`：连接指定 host/port；首次连接失败后可启动配置中的 Termux 命令并在超时内重试。
- `auto`：本地可执行文件存在则由应用启动；否则通过 Termux 启动 socat 并连接本地 loopback 端口。
- Termux 通过 `com.termux.RUN_COMMAND` 服务启动，检查安装和 RUN_COMMAND 权限。
- `LspProcessLauncher` 允许宿主注入 linker/toolchain-aware 启动器；默认直接 ProcessBuilder 启动器不替代 ZeroStudio 应用工具链策略。
- 所有传输最终都接入官方 LSP4J Launcher，不自建 JSON-RPC。

### 11.5 已实现：WorkspaceEdit 公共事务契约

`editor-api/features/EditorFeatureContracts.kt` 增加 CreateFile/RenameFile/DeleteFile、预览、版本冲突、应用结果和原子事务执行契约。正式执行器仍待 document/workspace transaction coordinator 落地；不能将接口存在标记为 WorkspaceEdit 已执行。

### 11.6 CI 与验证

`.github/workflows/editor-core-validation.yml` 现覆盖：
- editor-api 单测；
- document-storage Piece Tree 单测；
- document-paging 页缓存单测；
- editor-lsp-model 配置/同步模型单测；
- editor-lsp-model、editor-lsp-client、editor-lsp 编译。

上一次 CI 已确认失败原因是 LSP4J `ShowDocumentResult.success` 使用了不可访问属性写法，已改为官方 `ShowDocumentResult(false)` 构造器。最新代码仍需新的 CI run 通过后才能标记 BUILD/UNIT_TEST。

### 11.7 下一阶段强制任务

1. 实现 UTF-8 byte offset ↔ Piece Tree UTF-16 offset 的动态索引，避免每次按键全量扫描行表；覆盖 Unicode、CRLF、混合 EOL 和代理对边界。
2. 以 Piece Tree storage 实现正式 `EditorDocument` / `DocumentSnapshot`，将版本、事务、脏状态、撤销、保存冲突统一起来。
3. 实现真正有界的分页预取/固定/淘汰策略，并把页缓存统计纳入大文件内存预算。
4. 实现 LSP4J 全部常用 Feature Facade 和 WorkspaceEdit 事务执行。
5. 将 app usr/bin 的实际 Toolchain.launch/环境变量注入 `LspProcessLauncher`；验证 Android linker、权限和 Termux RUN_COMMAND 生命周期。
6. 建立 LSP4J loopback、stdio、socket、Termux bridge、动态注册、取消、异常退出与重启集成测试。
7. 对 1 MiB、10 MiB、100 MiB、数百万行和超长行做字节级正确性、内存、延迟和设备测试。

完成标准：所有生产功能必须经过源码实现、Gradle 编译、单元/集成测试；大文本核心必须继续使用 `editor-core/piecetable`，禁止另建 StringBuilder/List<String> 全文缓冲实现。


## 12. Editor API 坐标与快照契约强化（2026-12-11）

本轮将公共文档坐标从隐含 UTF-16 位置扩展为显式编码坐标，避免 LSP position encoding 与 Piece Tree UTF-16 内部偏移混用。

### 12.1 新增生产契约

- `model/TextCoordinate.kt`：定义 UTF-8 byte、UTF-16 code-unit、UTF-32 Unicode scalar 三种列坐标。
- `DocumentSnapshot.offsetAt(TextCoordinate)`：把指定编码的行列位置映射为公共 UTF-8 byte offset。
- `DocumentSnapshot.coordinateAt(TextOffset, encoding)`：将公共 byte offset 映射为明确编码的行列位置。
- 旧 `TextPosition.columnUtf16` 入口保留为 UTF-16 显式兼容方法。
- `DocumentSnapshot.read(range, maxBytes)`：定义有界读取，返回不可变 String；`TextChunk.range` 表示实际读取范围，`isComplete` 表示是否覆盖请求范围。
- `DocumentWindow.text` 与 `TextChunk.text` 改为 String，避免将可变 CharSequence 暴露为快照内容。

### 12.2 LSP4J 位置编码

- `LspPositionMapper` 使用 LSP4J `PositionEncodingKind` 官方 wire constants，将协商编码映射到 API 坐标。
- `Lsp4jSessionFactory` 按 UTF-16、UTF-8、UTF-32 顺序声明支持能力。
- `Lsp4jSession.positionEncoding` 暴露服务端实际选择的编码；服务端未返回时按 UTF-16 默认。
- `LspTextEditMapper` 接受协商编码参数，TextEdit 仍映射为版本校验的 Editor API 事务。
- 单元测试覆盖 emoji 等非 BMP 字符的 UTF-8/UTF-16/UTF-32 列偏移，以及拒绝落在 UTF-8 序列或 UTF-16 surrogate pair 中间的非法坐标。

### 12.3 明确未完成的底层工作

API 已定义完整坐标契约，但当前没有宣称 Piece Tree 动态坐标索引已经实现。下一阶段需在 document-model/storage adapter 中实现按 Piece Tree 版本维护的行索引和 Unicode 列索引，支持增量更新、跨页查询和失效；不能在每次光标移动时扫描全文。


### 12.4 编辑事务与快照边界

- `EditTransaction` 在构造时复制并按文档偏移排序 edits，后续调用方修改原始 List 不会改变已验证事务。
- 拒绝重叠范围，以及相同起始偏移处的插入/替换歧义；允许真正相邻的编辑和前一替换范围末尾的插入。
- `EditorDocument.apply` 使用 `EditApplyResult` 明确区分成功、版本冲突、拒绝和执行失败。
- undo/redo 使用 `HistoryOperationResult` 区分成功、历史不可用和执行失败；并暴露 canUndo/canRedo 状态。
- 快照读取默认限制为 256 KiB，调用方可以指定更小的有界窗口；实现必须在 Unicode scalar 边界截断，并返回实际范围与完整性标记。


### 12.5 语言服务 API 覆盖扩展

新增 `language/LanguageFeatureModels.kt`，并扩展 `LanguageSession`：
- Hover：纯文本/Markdown 内容块和可选范围。
- SignatureHelp：触发类型、触发字符、活动签名和参数索引约束。
- CompletionList：不完整列表标记、补全项 resolve。
- DocumentHighlights、SelectionRanges。
- FormatOnType。
- CodeAction resolve。
- PrepareRename 和 WorkspaceEdit rename proposal。
- LanguageCapabilities 对应增加 completion resolve、document highlights、selection ranges、format-on-type、code action resolve 和 prepare-rename 能力位。

新增能力不等于已接入具体语言服务器；实际请求必须在 `editor-lsp` 使用 LSP4J 对应的 TextDocumentService/WorkspaceService 方法，检查 ServerCapabilities、取消过期请求并把结果映射为 Editor API 类型。

### 12.6 引擎和光标状态不变量

- `EngineCapabilities` 的 supported/experimental/unsupported 集合必须两两互斥。
- `EditorCursorState` 最多允许一个显式 primary selection，且必须与 primarySelectionIndex 一致。
- 对上述不变量增加单元测试，防止状态声明互相矛盾。


## 13. 文本编码注册、检测与切换 API（2026-12-11）

本节将文本编码作为 Editor API 的正式子系统设计。编码不能继续由固定 `TextEncoding` 枚举独占：全球历史编码、地区编码、厂商别名和自定义编码数量持续变化，必须使用可扩展注册表和真实 codec provider。

### 13.1 编码身份与注册表

新增：
- `model/TextEncodingModels.kt`
- `encoding/TextEncodingRegistry.kt`

正式契约：
- `TextEncodingId`：规范编码名称标识，不使用固定枚举限制编码数量。
- `TextEncodingDescriptor`：显示名称、别名、编码家族、平均/最大字节宽度、Unicode/stateful 属性。
- `TextEncodingProvider`：向注册表提供真实 `java.nio.charset.Charset` 实现。
- `PlatformCharsetProvider`：枚举当前 Android/JVM runtime 的 `Charset.availableCharsets()`。
- `CompositeTextEncodingRegistry`：合并多个 provider，按规范名/别名查找；别名冲突时返回 Ambiguous，不静默选错编码。
- 第三方 provider 可增加 ICU、厂商、地区、历史和自定义 codec。仅有编码名称但没有实际解码/编码器的项目不能标记为可用。

旧 `TextEncoding` 枚举保留兼容；`DocumentMetadata.textEncoding` 和 `DocumentEncodingState` 是新 API 的权威扩展编码状态。状态分别记录 source decode charset 和 output encode charset，以及 source/output BOM 和检测来源。

### 13.2 编码检测

新增 `encoding/TextEncodingDetection.kt`：
- `EncodingDetectionInput` 仅持有最多 1 MiB 的防御性 byte sample，并记录总文件字节数、样本完整性、文件名、语言 hint 和用户偏好。
- `EncodingDetectionProvider` 为可插拔检测器契约。
- `BomEncodingDetectionProvider` 识别 UTF-8、UTF-16 BE/LE、UTF-32 BE/LE BOM；即使当前平台缺少对应 codec，也保留 BOM 识别结果并标记不可解码。
- `CompositeTextEncodingDetectionService` 合并候选证据、按置信度排序、执行阈值与候选差距判断。
- `EncodingDetectionReport` 返回候选、置信度、证据、BOM、codec availability、recommended 和 requiresUserConfirmation。

后续检测 provider 需要接入：
1. 严格 UTF-8/UTF-16/UTF-32 有效性验证；
2. juniversalchardet 统计检测器；
3. ICU charset detector / converter；
4. 文件格式/语言 hint；
5. 用户最近选择与项目级编码规则。

不能仅凭 ASCII 字节或文件扩展名推断唯一编码。无 BOM 且多种编码均可解码时必须保留候选并要求确认。检测准确度与 codec 可用性是两个独立维度。

### 13.3 编码切换和无损策略

新增 `encoding/DocumentEncodingOperations.kt`：
- `REDECODE_SOURCE`：从原始字节按新 charset 重新解码，可能改变显示文本；必须检查未保存修改，默认拒绝丢弃。
- `CHANGE_OUTPUT_ENCODING`：保持当前 Unicode 文本不变，只更改后续保存的输出 charset。
- `EncodingChangeRequest`：携带 expectedVersion、目标编码、BOM policy、非法字节策略和不可映射字符策略。
- `EncodingChangePreview`：在应用前报告源/目标状态、估算输出字节数、不可映射字符数量、非法字节序列数量、警告和拒绝原因。
- 默认对非法字节序列和不可映射字符采用 REJECT；REPLACE 必须显式选择。
- `DocumentEncodingController` 提供 preview/apply，要求底层使用流式 decoder/encoder、版本冲突检查和有界内存。

### 13.4 重要平台限制与后续实现

`Charset.availableCharsets()` 只能枚举当前 runtime 实际安装的 codec，不能代表全球所有编码都已可解码。要实现广泛的全球编码覆盖，必须随应用集成真实 codec provider（例如 ICU），并维护 IANA 名称/别名映射。juniversalchardet 负责候选识别，不等同于编码转换器。

当前已完成 API、注册表、平台 Charset provider、BOM detector 和转换生命周期契约；尚未完成统计检测 provider、ICU 全编码 codec 集成、流式转换执行器和设备验证。不得把 API 定义标记成编码检测/切换功能已经全部实现。

### 13.5 编码测试要求

- UTF-8 BOM / no BOM、UTF-16 LE/BE、UTF-32 LE/BE。
- ASCII-only 多编码歧义；无 BOM 多字节编码候选排序。
- Shift_JIS、EUC-JP、GBK/GB18030、Big5、Windows-125x、ISO-8859 系列、KOI8 系列、EBCDIC 家族及平台自定义 charset。
- 错误/截断字节序列、不可映射 Unicode 字符、替换策略。
- source charset 与 output charset 不同；BOM 保留/增加/移除。
- 100 MiB 文件采样检测和流式转换，不允许完整 byte[] 或 String 缓冲。


## 14. TSH-backed syntax highlighting API (2026-12-11)

### 14.1 Editor API contract

Added `language/SyntaxHighlighting.kt`:
- `SyntaxHighlightRequest`: document identity/version, bounded byte range, maximum token count and estimated result-byte budget.
- `SyntaxHighlightResult`: document identity/version, requested range, immutable token/diagnostic lists, provider identity, grammar/profile/tree revisions and explicit COMPLETE/PARTIAL/TRUNCATED status.
- `SyntaxHighlightProvider`: language support and suspend range analysis entry point.
- Result construction rejects tokens outside the requested range and invalid revision metadata.

### 14.2 Mandatory local engine

Local syntax highlighting is implemented by the project's Windbell TSH engine in
`msmt2018/Android-Windbell-TreeSitter/android-tree-sitter`, not by a new editor-api tokenizer.
The actual adapter belongs in `:editor-core:editor-language-ats`; it must use TSH's
`TshEngine`, `TshTextAccessProvider` / snapshot leases, Tree-sitter parser owner,
ATS/Tree-sitter Query compiler/executor, unified captures and TSH style/render APIs.
The adapter must map TSH's UTF-16 code-unit ranges to Editor API UTF-8 byte ranges using
the same document version; it must not flatten Piece Tree text or silently publish stale
or truncated captures.

The editor-api module intentionally does not depend on the Android TSH artifact directly:
it remains the stable domain contract. The ATS adapter owns the engine dependency and
runtime lifecycle. `:editor-core:editor-language-ats` is currently only a scaffold with
dependency/runtime sources deferred, so end-to-end TSH highlighting is NOT IMPLEMENTED yet.

### 14.3 Tests and status

Added `SyntaxHighlightingApiTest` for range containment, version metadata and positive
execution budgets. These tests are source-only until the current validation workflow runs.
The API contract is API; TSH adapter, engine lifecycle, profile/grammar loading, incremental
parse/capture invalidation and rendering integration remain SPEC/NOT IMPLEMENTED.


## 15. Document snapshot and owner lifetime contract (2026-12-11)

The public document API now makes storage ownership explicit:
- `DocumentSnapshot` is an immutable, closeable lease on one exact document version.
- Snapshot close is idempotent, releases only the retained storage root, and must not close the owning document.
- Reads and coordinate lookups after snapshot closure must be rejected.
- `EditorDocument` is an `AutoCloseable` owner; close releases document-owned storage, listeners and background resources.
- Snapshots acquired before document close remain readable until their own close.
- `DocumentSnapshot.byteLength` is explicitly the logical UTF-8 byte length of decoded text, independent of the source file's on-disk charset.

This is a lifecycle contract, not an implementation claim. The Piece Tree-backed EditorDocument and retained-root lease implementation remain pending.


### 14.4 Language session routing

`LanguageSession` now exposes an optional `syntaxHighlightProvider` rather than a default
`tokenize()` implementation that returned an empty list. A language session declaring
`syntaxHighlighting=true` must attach a real provider; the absence of a local provider is
represented as `null`, not as a successful empty highlight result. The production local
provider is the TSH adapter in `:editor-core:editor-language-ats`.


## 16. Versioned syntax dispatch and Piece Tree UTF-8 coordinate index (2026-12-11)

### 16.1 Syntax result publication boundary

Added SyntaxHighlightRouter as the production dispatch/publication boundary:
- A missing provider is an explicit Unavailable result, never a successful empty token list.
- A session advertising syntax highlighting without a provider is rejected as a contract violation.
- A provider attached while the capability is disabled is also rejected.
- Providers that do not support the session language are not invoked.
- Results are checked against the exact document ID, version and requested range before publication.
- Provider identity must match the provider instance's stable providerId.
- The router enforces maximumTokens and maximumEstimatedResultBytes.
- SyntaxHighlightResult defensively copies token/diagnostic data into unmodifiable collections, validates diagnostic range containment and computes a deterministic payload estimate (not a JVM heap estimate).

Tests cover unavailable-provider semantics, capability/provider mismatch, stale result rejection, provider identity mismatch, unsupported languages and both output budgets.

### 16.2 Piece Tree sparse coordinate index

Added PieceTreeUtf8CoordinateIndex in editor-core/document-storage. It is bound to the exact PieceTreeDocumentBuffer version and maps between canonical UTF-8 byte offsets and explicit UTF-8/UTF-16/UTF-32 line-column coordinates.

Implementation properties:
- Sparse checkpoint every 256 logical lines; no full per-line coordinate table.
- Line contents remain in PieceTreeTextBuffer and are read under a version-checked read lock.
- UTF-8 byte widths, UTF-16 surrogate-pair widths and UTF-32 scalar counts are converted explicitly; no casts or truncation.
- Rejects coordinates splitting a Unicode scalar, byte offsets splitting UTF-8 sequences, offsets inside CRLF and stale index access after edits.
- Handles line terminator bytes separately from line columns; the terminator is not part of a line's column coordinate.

Tests cover emoji conversion, invalid scalar boundaries, CRLF interior offsets and stale index invalidation.

### 16.3 Remaining integration work

This index is a real storage primitive, not yet the complete Editor API document implementation. Checkpoint construction currently scans all lines once. Follow-up work:
1. Incrementally update or shift sparse checkpoints around edited line intervals rather than rebuilding the entire index after every edit.
2. Add a PieceTree-backed DocumentSnapshot that owns a retained Piece Tree root and exposes the public 64-bit UTF-8 API coordinates through this index.
3. Implement atomic multi-edit transactions, versioned undo/redo and change notifications in the EditorDocument owner.
4. Implement source-encoding-aware streaming open/save and preserve source/output BOM and EOL metadata.
5. Connect the snapshot's bounded text access to the Windbell TSH adapter; do not flatten the document for parser input.
6. Run Android build/unit tests and 100 MiB / multi-million-line device validation before claiming production readiness.

The current GitHub Actions validation workflow has not produced a run for this updated branch head yet. Source changes are pushed, but compilation and test success are not claimed.

## 17. Cursor-based history and symbol-resolution implementation update (2026-12-11)

### 17.1 Undo/redo and dirty-state decision

The selected production architecture is an indexed history sequence with an integer cursor. Do not implement two independent undo/redo stacks as the authoritative history controller.

- The cursor is an internal index into retained history entries and provides O(1) navigation.
- Every committed state receives a never-reused `HistoryPosition`; this identity is distinct from the monotonically increasing `DocumentVersion`.
- Undo applies the inverse edit record before the cursor and moves the cursor backward. Redo applies the forward record at the cursor and moves it forward.
- A new edit after undo truncates the redo suffix and releases every retained slice owned only by that suffix.
- The save point stores a `HistoryPosition`, not a cursor integer. `isDirty` is derived from current-position identity versus the reachable save-point identity. The public default step ceiling is `Int.MAX_VALUE`; payload and retained-storage budgets remain independent resource controls.
- An asynchronous save captures the document version and its corresponding history identity before serialization. Completion must mark that exact identity saved; edits committed during the save remain dirty.
- History pruning updates cursor bounds and retained-byte accounting atomically. If the save-point identity is pruned, the save point becomes unavailable and the document remains dirty.
- Large deletions retain Piece Tree slice references/anchors; do not copy removed content into a second full String. History budgets separately account for copied payload bytes and retained storage bytes.

The API contract in `editor-api/document/DocumentHistory.kt` documents these invariants. `PieceTreeDocumentBuffer` has now replaced the two independent deques with one indexed history sequence and integer cursor. Each edit receives a never-reused state identity; undo/redo update the cursor in O(1), and a new edit truncates the redo suffix and releases its retained Piece Tree slices. `snapshotWithHistoryCheckpoint()` captures the immutable Piece Tree snapshot and owner-bound `PieceTreeHistoryCheckpoint` under one read lock, so the saved text and checkpoint cannot race. Checkpoint reachability is checked in O(1); a checkpoint whose redo branch was discarded or belongs to another document is rejected. Tests cover save-point identity, undo-to-clean, redo-to-dirty, branch replacement, stale save rejection and cross-document checkpoint rejection. The public `DocumentHistory` adapter, edit groups, coalescing, policy budgets/pruning and `EditorDocument` wiring remain outstanding.

### 17.2 Versioned symbol-resolution API

Added `editor-api/language/SymbolResolution.kt`:

- `SymbolResolutionRequest` binds symbol extraction to one immutable `DocumentSnapshot`, language descriptor, optional requested range and maximum symbol count.
- `DocumentSymbolProvider` declares stable identity, supported language IDs and deterministic priority.
- `SymbolResolutionResult` carries exact document ID/version, provider identity and `COMPLETE` / `PARTIAL` / `TRUNCATED` completeness.
- Published symbol trees are deeply immutable; provider-owned mutable child lists cannot mutate a result after publication.
- Providers borrow snapshots, honor coroutine cancellation and must not flatten large documents.

Added `editor-core/editor-analysis/DocumentSymbolResolverImpl.kt` as the provider routing and validation boundary. It chooses the highest-priority compatible provider, rejects foreign/stale results and out-of-document ranges, enforces the symbol budget, and defers provider close until in-flight requests complete. Unit tests cover provider priority, unsupported-language behavior and stale-version rejection.

### 17.3 Legacy Tree-sitter symbol resolver migration

The legacy source remains at:

`editor/impl/src/main/java/com/zerostudio/idea/actions/code/jumpsymbol/TreeSitterSymbolResolver.kt`

It is coupled to Android `Context`, legacy Java/Kotlin ANTLR parser classes, the old editor Tree-sitter language provider and legacy `SymbolInfo`. It must not be copied unchanged into the new editor.

The new destination is `:editor-core:editor-analysis`. Migration is complete only after:
1. A new Tree-sitter grammar/language provider is wired without the old editor implementation.
2. Java/Kotlin and supported generic grammars produce `DocumentSymbol` from versioned snapshots.
3. UTF-16LE Tree-sitter node points are converted through the snapshot's explicit UTF-16-to-UTF-8 coordinate API; raw Tree-sitter byte offsets must never be treated as canonical document UTF-8 offsets.
4. Symbol ranges, nested hierarchy, cancellation, partial/truncated results and stale versions have tests.
5. The old call sites are migrated and the legacy resolver is removed from the active editor path.

At this update, the new provider router is implemented, but the concrete Tree-sitter/ATS symbol provider and old resolver replacement are still pending. Do not report the resolver migration as complete.

### 17.4 CI coverage

The editor validation workflow must include `:editor-core:editor-analysis:testDebugUnitTest` and `:editor-core:editor-analysis:compileDebugKotlin` so provider routing is compiled and tested on the same PR validation path as the public API.


## 18. Production cursor and multi-cursor API (2026-12-11)

### 18.1 Sora source audit and reuse decision

Audited `composite-builds/build-deps/editor/src/main/java/io/github/rosemoe/sora/text/Cursor.java`, `CharPosition.java` and `Content.java`.

Sora's cursor is a useful behavioral reference: it preserves directional left/right selection endpoints, uses a cached indexer and receives before/after insertion/deletion callbacks to keep positions synchronized. It is not a suitable public ZeroStudio cursor implementation because it is coupled to Sora `Content`, uses 32-bit character indices and models one selection. Its `CharPosition` is mutable. Directly exposing or copying it would violate the API's 64-bit canonical UTF-8 coordinate contract and the Sora adapter boundary. The audited Sora source currently does not provide the multi-cursor collection required by ZeroStudio.

Adopt the proven behavior, not the implementation dependency: directional anchor/active endpoints, affinity for visual ambiguity, preferred vertical-navigation column and explicit offset transformation after document edits. The Sora adapter must translate Sora UTF-16 character positions through the snapshot's version-bound coordinate index.

### 18.2 Public cursor types implemented

Added `editor-api/model/EditorCursor.kt`:

- `EditorCursorId`: stable, non-blank identity independent of the current text offset.
- `EditorCursor`: immutable directional anchor/active endpoints, canonical UTF-8 byte offsets, visual `CursorAffinity`, independent `TextAnchorAffinity` stickiness for insertion exactly at each endpoint, explicit-unit preferred vertical-navigation column, normalized range, collapse and caret movement helpers.
- `EditorCursorSet`: immutable non-empty ordered collection, unique IDs, stable primary cursor ID, add/remove/replace/retain-primary operations and defensive list ownership.
- `coalescedForEditing()`: deterministic overlap/duplicate-caret coalescing before simultaneous text mutation. Adjacent non-empty ranges remain distinct. A primary cursor in a merged group retains its identity and selection direction.
- `mapOffsets()`: applies a version transition's offset transform to all cursor endpoints while preserving identity, direction and affinity. `transformOffsets()` passes independent before/after-insertion stickiness to the mapper for deterministic boundary behavior.
- Legacy `EditorSelection` / `EditorCursorState` remain as deprecated compatibility models; `EditorCursorSet.fromLegacy()` bridges the old shape.

### 18.3 Session and command integration

- `EditorState.cursor` now carries `EditorCursorSet`.
- `EditorSession.updateCursors()` publishes the entire set atomically. Deprecated `updateCursor(EditorCursorState)` remains a compatibility bridge.
- Added typed `SetCursorSet`, `AddCursor`, `RemoveCursor`, `SetPrimaryCursor` and `RemoveSecondaryCursors` commands. Legacy `SetSelections` remains deprecated.
- Unit tests cover stable IDs, primary cursor invariant, empty/duplicate/missing-primary rejection, add/remove, overlapping and duplicate coalescing, adjacency preservation, primary direction, defensive immutability, legacy migration, offset mapping and independent insertion stickiness.

### 18.4 Remaining production integration

The API model and invariants are implemented; the following runtime work remains and must not be marked complete prematurely:

1. Implement cursor transformation from actual Piece Tree edit deltas, including insert affinity at exact insertion boundaries, deletion collapse rules and multi-edit coordinate rebasing.
2. Execute multi-cursor edits as one atomic `EditTransaction`, sorting operations by descending byte offset and rejecting/coalescing intersecting ranges before mutation.
3. Preserve cursor IDs and primary identity through undo/redo and history replay.
4. Integrate IME composing region and selection updates without confusing UTF-16 composing offsets with canonical UTF-8 document offsets.
5. Implement vertical movement with preferred visual column, bidi affinity, wrapped visual lines and layout hit testing.
6. Wire `:editor-core:sora-editor` as an adapter only. It may directly import and call Sora `Cursor` / `Content` and other audited language primitives, but must not expose Sora `Cursor`, `CharPosition`, `Content` or 32-bit indices through `editor-api`.
7. Add property-based tests for randomized edit transforms, multi-cursor collision cases, Unicode/CRLF boundaries and 100 MiB documents.

The API tests establish model invariants only. Runtime edit rebasing, IME, rendering and device-level cursor interaction still require their own implementations and verification.


### 18.5 Direct Sora Content coordinate adapter (2026-12-11)

Added `SoraContentCursorCoordinateMapper` in `:editor-core:sora-editor`. This is a production adapter over the actual upstream-derived Sora `Content` class, not a second text buffer:

- Reads bounded line text directly from `Content.getLineString()` and line count/version from the Sora object.
- Receives absolute UTF-8 line-start offsets from the authoritative document coordinate index; it never treats Sora's 32-bit UTF-16 indices as global offsets.
- Maps Sora UTF-16 line/column positions to canonical UTF-8 byte offsets and maps offsets back with binary search over the bounded line-start table.
- Rejects surrogate-pair splits, UTF-8 scalar splits, offsets inside CR/LF line terminators, out-of-window positions, malformed surrogate text and offset overflow.
- Defensively copies the line-start table and rejects use after the borrowed Sora `Content` has changed.
- Tests cover non-BMP characters, CRLF gaps, line boundaries, invalid Unicode boundaries, stale Sora content and line-table invariants.

The remaining integration is deliberately narrow: the host must obtain the line-start offsets from the exact Piece Tree snapshot/window and construct this mapper with the matching `DocumentVersion`. The mapper does not own the snapshot and does not make Sora `Content` authoritative. The Piece Tree-backed host wiring and Android/device verification remain pending.


### 18.6 Atomic multi-cursor transaction planning (2026-12-11)

Added production API implementation in `editor-api/document/MultiCursorEditPlanner.kt`:

- Coalesces duplicate carets and overlapping selections through the existing `EditorCursorSet.coalescedForEditing()` implementation before creating edits.
- Preserves adjacent non-empty selections as separate operations.
- Supports a shared replacement or a per-effective-cursor replacement callback, invoked once in deterministic document order.
- Produces one `MultiCursorEditPlan` containing the original cursor set, effective cursor set and one `EditTransaction` bound to the caller's expected document version.
- `EditTransaction.editsInApplicationOrder` exposes descending-offset application order while retaining the canonical ascending `edits` list for validation and diagnostics.

The planner does not mutate the document. The storage-backed `EditorDocument.apply` implementation must consume the transaction atomically, record one history entry, return the actual edit delta, and let the session rebase effective cursors from that delta. This API and its unit tests do not claim that the concrete document transaction coordinator or cursor rebasing is already wired.


## 19. Advanced Text Editing API expansion (2026-12-11)

> This section expands the capability specification from the advanced editing requirements. It is a roadmap/contracts update, not a claim that every API or runtime below is implemented. Before adding source files, inspect the current Gradle module inventory and reuse existing responsibilities.

### 19.1 Undo/Redo, transaction grouping and snapshots

Required behavior:
- Indexed history sequence with a cursor remains authoritative; do not introduce independent undo and redo stacks as competing controllers.
- Command/operation-log entries support typing coalescing by configurable time interval, explicit transaction boundaries, command grouping and multi-cursor atomic edits.
- IME committed text is grouped as a human-intuitive unit; composing updates do not pollute committed history.
- Snapshot/checkpoint lifecycle is owner-bound, immutable and resource-budgeted; history pruning releases retained Piece Tree slices.
- Save checkpoints are identity-based, so asynchronous saves cannot mark later edits clean.

Implementation ownership: public contracts in `editor-api/document`; storage-backed history in `document-storage`; command execution/coalescing in existing command/session layers. Add no separate history module unless Gradle inventory demonstrates a missing owner.

### 19.2 Encoding, EOL and streaming file lifecycle

Required APIs/services:
- Encoding detection report with BOM, confidence/evidence, candidate charset and ambiguity outcome; include UTF-8, UTF-16 LE/BE, GBK/GB18030 and pluggable charset providers.
- Separate source charset and output charset; explicit reject/replace policy for malformed or unmappable bytes; BOM preserve/add/remove policy.
- Per-line EOL metadata for LF, CRLF and CR, including mixed-EOL files; untouched lines preserve original terminators.
- Asynchronous/cancellable streaming open/save, bounded buffers, atomic-save strategy and failure recovery.
- External file monitoring by URI/metadata/hash with change classification, reload/merge/keep-local decision and version-checked conflict resolution.
- Final newline and trailing whitespace policies must be configurable and applied through a previewable save transform where appropriate.

Do not silently decode invalid bytes and then claim byte-lossless round-trip. A lossless mode must preserve opaque invalid-byte spans or retain original byte provenance.

### 19.3 Text segmentation and text objects

Provider contracts should cover:
- Unicode extended grapheme cluster boundaries for movement, deletion and selection; code-point, UTF-16-unit and UTF-8-byte coordinates remain distinct.
- Unicode word boundaries and configurable editor word separators.
- Code subword boundaries for camelCase, PascalCase, snake_case, kebab-case and acronym/digit transitions.
- Nested delimiter matching for parentheses, brackets, braces, angle brackets, quotes and backticks, with lexical/AST awareness to avoid matches inside comments or strings.
- Inner/outer text objects for quotes, delimiters, parameters, expressions, statements, blocks, functions and comments.
- Incremental selection expansion from grapheme/subword/word to expression, delimiter region, line, function and document.

Prefer ICU boundary services for Unicode behavior, then apply code-editor-specific subword rules. Delimiter and AST text objects must consume Tree-sitter/TSH provider results where available and expose a documented fallback precision.

### 19.4 Cursor, visual mapping and multi-cursor runtime

Required runtime capabilities:
- Version-bound mapping between canonical UTF-8 byte offsets, logical line/UTF-16 columns and visual coordinates (wrapped rows, tab expansion, measured glyph widths, BiDi affinity).
- Sticky/preferred visual column for vertical navigation, including short lines and later restoration of the preferred column.
- Rectangular selection, virtual space, box edits, per-cursor clipboard payloads and cursor derivation from mouse/keyboard/search matches.
- Collision coalescing for overlapping/duplicate cursors, deterministic edit ordering and single atomic transaction/history item.
- Cursor identity, selection direction, anchor stickiness and primary cursor identity survive edits and history replay.

The existing immutable `EditorCursorSet` and `MultiCursorEditPlanner` are model/planning foundations. `EditDeltaTransformer.mapRange` now provides independent start/end insertion affinity with conventional defaults that include boundary insertions in the mapped selection. This is production offset-rebasing logic; do not mark runtime editing complete until actual Piece Tree delta application invokes it after successful commits and the session publishes the rebased cursor set under the resulting version.

### 19.5 Micro-editing, line operations and smart input

Command registry roadmap:
- Smart pair insertion, surround-selection, overtype closing delimiters and paired-delete behavior.
- Syntax/indentation-aware newline, auto-indent and paste-and-indent.
- Move/duplicate/join/split/sort/deduplicate/delete-empty lines with explicit newline-boundary semantics.
- Character/word/line transpose; selection transforms and sequence generation.
- Case and naming conversions, whitespace normalization, delimiter-based alignment, tab/space conversion, trim and blank-line consolidation.
- Escape/unescape for string, Base64, URL and Unicode escapes.

All mutating commands must produce versioned EditTransaction objects and participate in undo/redo. Pure transforms may remain stateless providers with preview/apply contracts.

### 19.6 Search, indexing and navigation

- Single-document search: literal/regex, case, whole-word, bounded page streaming, cancellation and capture-group replacement preview.
- Workspace search: parallel file scanning, ignore rules (including .gitignore semantics), path/glob filters and structured result references.
- Optional Trigram inverted index for very large workspaces; index construction/update is background, cancellable and version-aware. Index is an acceleration structure, never the source of truth.
- Document symbols and workspace symbols use provider routing, bounded results, fuzzy matching and stale-version rejection; SQLite may persist the workspace index where justified.
- Quick Open and Command Palette use a tested fuzzy score (Fzy/Smith-Waterman family), deterministic ranking and incremental query cancellation.

Use ripgrep or an audited compatible scanner when dependency and licensing policy permits; do not implement a parallel filesystem scanner without evaluating existing project dependencies.

### 19.7 Rendering, layout and long-line resilience

Compose-native rendering/layout contracts should cover virtual visible-row rendering, Gutter lanes (line numbers, folding, breakpoints, Git changes), minimap, breadcrumbs, word wrap/rulers, whitespace/control-character visualization, ligatures, BiDi, mixed font metrics and grapheme/emoji widths.

- Logical and visual row mapping must be version/layout-generation bound.
- Long-line mitigation uses configurable thresholds and feature degradation (e.g. syntax/regex/wrap limited) rather than blocking the UI thread; threshold is a policy, not a universal hard-coded 10,000-character value.
- Decoration layers must be composable and bounded: syntax, diagnostics, search, diff, breakpoints, execution and user marks.
- Folding sources include AST, indentation and explicit region markers; edits/moves/deletes intersecting folded ranges must preserve atomic block semantics.
- Buffer narrowing/focus mode constrains commands and search to a version-bound region and can widen without changing the underlying document identity.

### 19.8 Modal editing, structural editing and registers

Composable modal grammar separates operator from text object (delete/change/yank/comment/case transform × word/inner quote/parameter/block/function). Selection-first mode may be offered as a profile. Macro recording and dot-repeat store normalized command/transaction streams, not raw platform keycodes alone, and must define replay cancellation and failure behavior.

Tree-sitter/TSH-backed structural actions roadmap: slurp/barf, splice/raise and parameter/node swapping. They must validate syntax node revision, delimiters and separator ownership before mutation; failed preconditions return a non-mutating command result.

Clipboard/register APIs include named registers, kill-ring history, black-hole register and typed payloads (characterwise, linewise, blockwise). System clipboard integration remains a platform adapter. Paste must preserve line/block semantics and support per-cursor fan-out deterministically.

### 19.9 Core settings contracts

Add/complete validated settings for tabSize, insertSpaces, detectIndentation, wordWrap/wordWrapColumn/rulers, renderWhitespace/renderControlCharacters, cursorStyle/cursorBlinking/scrollOff, trimTrailingWhitespace/insertFinalNewline/eol, wordSeparators, autoClosingBrackets and autoSurround. Settings need defaults, validation, migration/versioning, live-update policy and per-language overrides. Settings UI is not the owner of the runtime values.

### 19.10 Security, IME and edge-case test requirements

- IME composition is a transient draft range/state; commit creates one normalized edit transaction. Multi-cursor composition must either synchronize safely or explicitly degrade to primary cursor.
- BiDi controls and Trojan Source-sensitive characters (including U+200B/U+202E) can be surfaced as invisible/control-character decorations; rendering must not alter stored text.
- Malformed encoding, mixed EOL, huge single-line documents and stale async results are first-class test fixtures.
- Property tests cover random edit rebasing, Unicode scalar/grapheme boundaries, multi-cursor overlaps and history branch behavior.
- Instrumented tests cover Compose input, accessibility, scroll/selection and IME behavior; performance tests record device/build/file fixture metadata.

### 19.11 Delivery phases and status gates

1. **P0 Document transaction integrity:** concrete EditorDocument owner, Piece Tree deltas, cursor rebasing, history grouping/coalescing and IME commit transaction.
2. **P1 Unicode and selection:** grapheme/subword/delimiter providers, visual mapping, box selection and virtual columns.
3. **P2 File fidelity:** encoding pipeline, per-line EOL preservation, streaming save/open, watcher/conflict handling.
4. **P3 Editing commands:** smart input, line operations, transforms, registers and modal command foundations.
5. **P4 Search/index:** regex replacement, workspace scanner, fuzzy quick-open, symbol persistence and optional trigram index.
6. **P5 Compose rendering:** virtual viewport, gutter/minimap/folding, BiDi/ligatures/whitespace and long-line degradation.
7. **P6 Structural editing and extensions:** AST text objects, slurp/barf/splice/raise/node swap, macro/dot-repeat and provider/plugin contracts.

Completion labels remain separate: SPEC, CONTRACT/API, IMPLEMENTED, BUILD, UNIT_TEST, INSTRUMENTED, DEVICE and PERF. A feature may advance only when its required evidence exists; source declarations alone are not implementation proof.

See [Editor Core source file map](./EDITOR_SOURCE_FILE_MAP.md) for responsibility-to-source navigation. Update that map whenever implementation paths or module ownership change.


## 20. Unicode segmentation and structural text-object API contract (2026-12-11)

Added `editor-api/textboundary/TextBoundaryContracts.kt` as the public contract layer for P1 Unicode and selection work:

- `TextBoundaryProvider` declares grapheme, word and code-subword segmentation capabilities and returns immutable, version-bound UTF-8 byte ranges.
- Requests carry a bounded result count and context-byte budget. Results distinguish complete, partial and truncated coverage; incomplete results must provide a forward continuation offset and may not claim coverage beyond it.
- Different granularities may overlap (for example a WORD segment containing several SUBWORD segments), while segments of the same granularity must be ordered and non-overlapping.
- `DelimiterMatchingProvider` accepts explicit delimiter pairs, a bounded search range, escape handling and a lexical-context requirement. It remains optional and independent of Unicode segmentation capability.
- `TextObjectProvider` declares supported object kinds and returns immutable inner/outer selections with nesting depth, syntax revision and structural/lexical/fallback precision.
- Request/result collections are defensively copied. Invalid UTF-16 separator strings, duplicate delimiter IDs, out-of-window offsets, invalid continuation ranges, overlapping same-kind segments and malformed text-object nesting are rejected.

**Status:** CONTRACT/API source and focused JUnit contract tests have been added on `feat/editor-api-unicode-text-boundaries`. This does not implement a Unicode segmentation engine, ICU provider, Tree-sitter/TSH delimiter matcher, AST text-object provider, boundary cache, command wiring or Compose selection behavior. Those remain concrete provider/runtime tasks in the designated language/analysis/input modules. Build and test status must be established by the validation workflow for the exact branch head before promotion to BUILD/UNIT_TEST.

The public API remains free of Compose, Android View, Sora and parser/JNI implementation types.


### 20.1 Provider result validation

Added `editor-api/textboundary/TextBoundaryResultValidation.kt` with request-bound validation for all three P1 provider result families:

- Segmentation validation enforces document identity, exact version, requested range, requested granularities and maximum result count. It also distinguishes a provider's partial-analysis stop from the caller's explicit segment-budget truncation.
- Delimiter validation enforces document/version identity, requested delimiter-pair membership, bounded search-range containment and UTF-8 byte lengths for both delimiter ranges. Caret-directed opening/closing matches must contain the requested caret. Each result declares structural, lexical or fallback evidence; requests requiring lexical context reject fallback-only matches.
- Text-object validation enforces document/version identity, exact caret, requested object kinds, nesting-depth budget and inner/outer mode selection.

Focused JUnit tests cover stale revisions, unsupported granularities, result-budget overflow, incorrect truncation metadata, delimiter-pair mismatch, multibyte delimiter byte lengths and text-object mode constraints.

**Status:** CONTRACT/API source and unit-test source are present on `feat/editor-api-unicode-text-boundaries`. They are not yet BUILD or UNIT_TEST verified. These validators check provider/request consistency; they do not implement ICU segmentation, syntax-aware matching or AST resolution.


## 10.4 PR #615 — Document lifecycle and fragment contract audit (2026-12-12)

审计对象：`feat/editor-api-p1-lifecycle-fragment-contracts`，目标 `main`，HEAD `ef8aca6886b98eb7bae5f6ce49b7229003e2e98a`。该分支相对 main ahead 7、behind 0；PR #615 为 Draft，尚未合并。

### 本次计划项状态

| 计划项 | 本次交付 | 状态 | 完成边界 |
| --- | --- | --- | --- |
| Document lifecycle public contract | `document/DocumentLifecycle.kt` | API 完成 | Open/Save/SaveAs/Reload/external-change 的策略、所有权、冲突和取消语义已写入；没有文件 provider 或生命周期执行器实现 |
| Fragment window/lease public contract | `document/DocumentFragmentServer.kt` | API 完成 | 窗口连续性、部分覆盖、不可变集合、Lease/缓存关闭语义已明确；没有新增分页缓存实现 |
| Document snapshot/owner public contract | `document/EditorDocument.kt` | API 完成 | 快照边界读取、事务排序、监听、版本和保存所有权契约已明确；没有新增 Piece Tree owner 实现 |
| Lifecycle contract tests | `DocumentLifecycleContractTest.kt` | TEST source 完成；UNIT_TEST 未验证 | 参数/外部源元数据不变量有测试源码；CI 在 editor-api compile 阶段失败，测试未执行 |
| Fragment contract tests | `DocumentFragmentContractTest.kt` | TEST source 完成；UNIT_TEST 未验证 | 窗口进展、连续性、版本/文档身份、不可变集合有测试源码；CI 未执行该测试类 |
| 100 MiB / Piece Tree / streaming IO acceptance | 无新增实现 | 未完成 | 仍由 document-storage/model/paging/io/recovery 实现和验证，不属于本 PR 完成项 |

### 验证记录

- GitHub Actions Editor Core API Validation #709（Run ID `48868035211`）已完成，结论 `failure`。
- JDK 21、Gradle 9.6 和 Android SDK 安装步骤成功。
- 失败任务：`:editor-core:editor-api:compileDebugKotlin`。
- 编译错误：`features/EditorFeatureContracts.kt` 中 `immutableMap`、`immutableList`、`immutableSet` unresolved reference。该文件不在 PR #615 的改动文件列表中，属于目标合并树已有的编译阻塞；应单独修复并重新运行完整验证。
- 因主源码编译失败，新增的 `DocumentLifecycleContractTest` 与 `DocumentFragmentContractTest` 未执行。不得把 TEST source 写成 UNIT_TEST passed。
- PR #615 没有 review submissions 或 inline review threads；PR 保持 Draft。

### 下一步（按现有计划，不扩张范围）

1. 修复 `EditorFeatureContracts.kt` 的 immutable collection helper 引用/定义问题，并在当前 PR 合并树上重跑验证。
2. 先完成 editor-api 编译和现有测试，再执行新增的生命周期与 Fragment 测试。
3. 后续按源码地图推进 Snapshot 并发/关闭测试、EditTransaction 边界测试；实际 Piece Tree owner、分页和流式 I/O 必须在各自 owner 模块实现，不得在 editor-api 中伪造完成状态。
