> **战略更新（2026-12-20）**：本文中的 Provider/Parser/ATS 中心化阶段顺序已由 [PSI 级语言平台长期战略与重写路线](editor-language-comprehensive-design.md) 修订。后者是当前权威目标文档。ATS 仅是可选 Frontend；Kotlin 优先评估官方 Kt PSI + K2 Analysis API；平台建设重点转为 PSI-like Program Structure、Semantic、Index、Code Insight 与 Safe Refactoring。本文的仓库审计事实、模块边界问题和增量/索引研究仍然有效，但旧阶段路线不得覆盖新战略。

# editor-language：进阶研究、架构深化与实施规划

> 文档状态：RESEARCH / DESIGN / PLAN；不是实现完成声明。
> 适用模块：`:editor-core:editor-language`，并覆盖其与 `:editor-core:editor-api`、`:editor-core:editor-lsp`、`:editor-core:editor-runtime`、Project/Build 模块的边界。
> 研究基准分支：`design/document-io-complete-architecture`。
> 核心约束：不把 TSH/Tree-sitter 高亮实现放入 editor-language；不把任何 LSP 协议、Client、Server、Transport、LSP4J、LSP Provider/Adapter 放入 editor-language。LSP 实现唯一归属 editor-lsp。

## 1. 本轮仓库审计基线

本轮直接检查了目标分支的 Git Tree、模块 Gradle 配置、生产源码、测试源码和 editor-api 相关契约。

### 1.1 当前 editor-language 的实际文件规模

当前模块树中可见：

| 类别 | 文件 | 当前事实 |
|---|---|---|
| Gradle | `editor-core/editor-language/build.gradle.kts` | Android Library + Kotlin Android + Grammar-Kit convention |
| 生产源码 | `src/main/kotlin/.../analysis/symbol/DocumentSymbolResolverImpl.kt` | 当前唯一生产 Kotlin 文件 |
| 测试源码 | `src/test/kotlin/.../analysis/symbol/DocumentSymbolResolverImplTest.kt` | 当前唯一模块测试文件 |
| 语法输入 | `flex/**`、`*.flex`、`*.bnf` | 当前模块树未发现 |
| 语言包/规则包 | 无 | 尚未实现 |
| 索引/语义数据库 | 无 | 尚未实现 |
| 实际 ATS Provider | 无 | 当前模块没有真实 ATS 结构接线证据 |

因此，本轮结论是：完整架构仍处于 SPEC 阶段；现有实现只是 Document Symbol Resolver 的窄切片。

### 1.2 DocumentSymbolResolverImpl 的真实职责

当前实现具备以下能力：

- 构造时复制 Provider 集合；
- 校验 Provider ID 非空且唯一；
- 按 priority 降序、注册顺序稳定排序；
- 根据 LanguageDescriptor 选择第一个支持当前语言的 Provider；
- 执行协程取消检查；
- 校验 Provider ID、DocumentId、DocumentVersion 和输出范围；
- close() 阻止新请求，并等待 in-flight 请求结束后释放全部 Provider；
- Provider 异常向上传播，不静默切换到低优先级 Provider。

这是一种确定性的单结果路由器，不是完整 Provider Platform。它没有实现 Capability Catalog、Provider 动态注册、能力依赖、MULTI/FALLBACK/MERGE/AGGREGATE 策略、请求调度队列、资源预算、健康状态、缓存或 Workspace 级生命周期。

当前“异常不 fallback”的行为有其正确性动机：解析器失败时不能把低覆盖率结果伪装成权威完整结果。但这必须成为显式的路由策略，而不能成为所有能力的隐式默认规则。不同能力的组合语义不同：Outline 可以选择单一权威 Provider；Completion 可以合并多个 Provider；Diagnostics 可以按来源聚合；Formatter 通常需要单一主 Provider；Inspection 可以并行执行并按规则 ID 去重。

### 1.3 现有 API 已经提供的能力，禁止重复定义

当前 `:editor-core:editor-api` 已有以下语言契约：

- `LanguageId`、`LanguageDescriptor`、`LanguageCapabilities`、`LanguageFeature`、`LanguageSession`；
- `CompletionItem`、`Diagnostic`、`DocumentSymbol`、`FoldingRange`、`CodeAction` 等结果模型；
- `SymbolResolutionRequest`、`SymbolResolutionResult`、`DocumentSymbolProvider`、`DocumentSymbolResolver`；
- `SyntaxHighlightRequest`、`SyntaxHighlightResult`、`SyntaxHighlightProvider`；
- `EditorFeatureContracts.kt` 中的 Folding、Search、Diff、Decoration、Workspace Edit 等编辑器中立模型；
- 文档身份、DocumentVersion、UTF-8 byte offset、TextRange、DocumentSnapshot、bounded read、EditDeltaTransformer 和大文档访问契约。

后续必须先进行 API 合并审查，再新增 editor-language 公共模型。不得另造第二套 LanguageId、DocumentSymbol、Diagnostic、TextRange 或 DocumentVersion。

### 1.4 当前需要优先处理的边界问题

**A. editor-api 中存在 LSP 专属 API。**

当前分支的 `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/lsp/LspContracts.kt` 直接导入 LSP4J 的 `LanguageServer`、`LanguageClient`、`TextDocumentService`、`WorkspaceService`、Initialize/Capabilities 等协议类型。这与“全部 LSP 源码唯一归属 editor-lsp”的目标不一致。该问题不应通过在 editor-language 新建抽象来掩盖；应列为 editor-api/editor-lsp 的独立边界迁移任务，先审计所有调用点、模块依赖和兼容策略，再迁移。

**B. editor-api 的语言 API 是一个较大的聚合文件。**

`EditorLanguage.kt` 同时容纳语言身份、能力枚举、补全、诊断、文档符号、Code Action 和 Session API。它已经是公共契约基线，但继续向其中堆积所有新功能会形成难以演进的单体 API。建议未来按领域拆分源码文件，保持 package/API 兼容，不以拆文件为由复制模型或破坏 ABI。

**C. editor-api 的语法高亮契约必须保持与语言智能分离。**

`SyntaxHighlighting.kt` 是编辑器 API 中的中立接口，但其文档描述了 Windbell TSH 实现和独立 ATS Adapter。editor-language 不应因复用 LanguageDescriptor 而依赖该高亮 Provider、Query、Capture、Style 或缓存。语法高亮 Capability 也不应成为 Language Intelligence Provider 的强制依赖。

**D. editor-language Gradle 依赖需要复核。**

当前模块声明了 `api(editor-api)`、`implementation(document-engine)` 和 `common.kotlin.coroutines.android`。目前唯一生产类直接使用 editor-api 与 Kotlin 协程基础 API，没有从已检查源码看到 document-engine 类型引用或 Android Main Dispatcher 使用证据。P0 应通过全模块引用与 Gradle dependency insight 验证后，决定是否移除不必要的 implementation 依赖、是否将协程依赖降为平台中立依赖。不能仅凭单个文件就直接删依赖。

## 2. 从成熟语言平台提炼的关键架构原则

本轮扩展参考 IntelliJ Platform、VS Code、Roslyn、Eclipse JDT 和 rust-analyzer。重点不是照搬某个产品的 API，而是提炼它们解决不同规模问题的机制。

### 2.1 Syntax、Declaration、Binding、Semantic 必须分层

Roslyn 的公开模型将编译器流程拆为 Parse、Declaration、Bind、Emit，并提供 Syntax Tree、Symbol Table、Semantic Model 和 Compilation 等层。Eclipse JDT 也明确区分 AST 与可选的 Binding Resolution，且指出绑定解析具有显著时间与内存成本。

ZeroStudio 应采用以下分层：

1. **Lexical Facts**：Token、Trivia、注释、标识符、括号等轻量事实。
2. **Syntax Facts**：AST/Concrete Syntax、错误节点、声明结构、范围。
3. **Declaration Index**：名称、Kind、容器、可见性、签名摘要。
4. **Binding / Resolution**：名称绑定、导入解析、重载候选、引用目标。
5. **Semantic Facts**：类型、继承、调用关系、控制流、数据流等按需分析。
6. **Compilation / Project Context**：编译选项、宏、classpath、source set、依赖和构建变体。

不得将 SyntaxNode 直接塞入 Symbol 作为语义事实，也不得把 ATS 节点存在视为 Binding 成功。语义结论必须有 Provider 来源、Profile/Project Context 版本、可信度和完整性。

### 2.2 结构树与语义数据库分离

rust-analyzer 的架构强调 Syntax Tree 是值类型、单文件结构、允许不完整语法，不在语法树节点中存储语义状态；语义通过按需查询和增量数据库计算。其 ItemTree、DefMap、Body 等中间表示承担不同粒度的职责。

ZeroStudio 应避免“一个超大 AST/PSI 常驻内存并挂载所有语义数据”的设计。建议采用：

- 单文档结构快照：按需、可部分解析、可丢弃；
- 声明摘要树：只保存跨文件需要的最小公开信息；
- Workspace Symbol/Reference 索引：持久化或可重建；
- Semantic Query Database：按需派生，使用依赖追踪和细粒度失效；
- 运行时对象：只在短期请求中保留，不能把 Native 节点句柄放入长期索引。

### 2.3 Stub Index 与 Semantic Query Database 不应合并成一个东西

IntelliJ Stub Index 的重点是把跨文件可见声明压缩为可序列化的轻量索引，避免为每次查找都构建完整 AST。rust-analyzer 的 Salsa 查询模型则强调从输入事实派生查询、追踪依赖并只失效受影响的计算。

ZeroStudio 应分别定义：

- **Declaration/Stub Index**：名称、限定名、类型类别、修饰符、父容器、声明位置、来源版本；
- **Reference Index**：候选引用、符号键、调用点、导入边；
- **Semantic Query Cache**：类型推断、Resolve、Call Graph 等派生结果；
- **Search Index**：文本/标识符搜索，属于检索基础设施，不应与语义 Resolve 混淆。

索引数据必须有 Schema Version、Language Pack Version、Grammar/Compiler ABI、Profile Hash、Project Model Revision 和源文件内容指纹。索引可丢弃并重建；损坏或版本不兼容时不能阻止编辑器打开文件。

### 2.4 Provider 应按“能力与成本”调度，而不是只按 priority 排序

VS Code 的 Document Selector 表明语言功能需要同时匹配语言、文档 scheme 和文件位置。IntelliJ 的后台任务强调在结果失效时取消旧工作。ZeroStudio 的 Provider Descriptor 需要比简单 language ID 匹配更完整：

- LanguageId / Dialect / Language Version；
- Document Kind / URI Scheme / Workspace Scope；
- File Pattern / Generated / Read-only / Virtual Document；
- Capability ID 与依赖能力；
- Project Context 要求；
- 支持范围：Document / Range / Workspace；
- 增量能力、Partial Result、Streaming Result；
- 估算成本、时间/内存/节点/输出预算；
- Cancellation、Timeout、Health、Restartability；
- Provider Version、Grammar ABI、Compiler Version；
- 结果完整性、置信度和来源证据。

Provider 选择必须先过滤兼容性，再按能力策略组合。priority 只解决相同策略下的排序，不决定功能正确性。

## 3. 建议新增的核心子系统

### 3.1 Language Environment Resolver

负责将语言身份、方言、语言版本、文件属性、项目上下文和用户覆盖合成为不可变 Language Environment Snapshot。

输入：
- 文件名、复合扩展名、MIME、Shebang、有限内容前缀；
- Document URI Scheme、文档来源和只读/虚拟属性；
- Workspace/Project/Module/SourceSet；
- Build Variant、Compiler Options、Target Platform；
- 用户显式 Language Override。

输出：
- LanguageId、Dialect、Language Version；
- Descriptor Revision、Profile Revision；
- Parser/Grammar/Compiler Provider 选择；
- 文件语言与嵌入区域语言；
- 配置来源链与冲突解释。

匹配顺序不得简单依赖扩展名。必须支持冲突结果（Ambiguous）、未知语言（Unknown）、不支持版本（Unsupported）和用户显式覆盖（Explicit Override）。文件名规则和项目上下文应优先于低置信度内容猜测。

### 3.2 Workspace & Project Context Bridge

editor-language 需要理解“语言语义分析所需的最小工程事实”，但不拥有 Gradle/Android 项目模型。

建议定义中立输入模型：
- WorkspaceIdentity、ProjectIdentity、ModuleIdentity；
- SourceRoot、GeneratedSourceRoot、TestSourceRoot；
- LanguageVersion、CompilerOptionSet；
- Include Path、Classpath Entry、Module Dependency；
- Build Target、Variant Identity、Conditional Compilation Flags；
- External Library Symbol Source；
- Generated/Excluded/Read-only 文件标记。

Gradle、AGP、Kotlin、Java、C/C++、Rust 等专用模块负责将各自工程模型转换为这些中立输入。editor-language 不直接依赖 Gradle Tooling、AGP DTO、Android Context 或文件系统扫描。

工程上下文缺失时，Provider 必须声明降级结果：例如当前文件级 Resolve 可用，但跨文件 Resolve 不完整；不能将缺失 classpath 导致的 Unresolved 伪装为确定性错误。

### 3.3 Semantic Query Engine

建立按需查询模型，建议每个查询拥有：
- QueryKey；
- 输入依赖集；
- 输出类型与 Schema Version；
- 计算 Provider；
- 取消与预算；
- 缓存策略；
- 失效策略；
- 结果 provenance。

首批查询：
- ParseFile；
- ExtractDeclarations；
- BuildFileScope；
- ResolveLocalName；
- ResolveImport；
- ResolveReference；
- InferExpressionType；
- FindSymbolByName；
- FindReferences；
- BuildCallEdges；
- ComputeDiagnostics。

查询依赖必须可观测。例如函数体内部表达式变更，不应自动导致同文件所有顶层声明索引和无关文件语义缓存全部失效。对于暂时无法细粒度追踪的语言 Provider，可以声明粗粒度失效策略，但必须可测量。

不要求第一版直接引入 Salsa 或复制 rust-analyzer 数据库。先定义输入/派生查询边界和依赖追踪测试，再选择 Kotlin/JVM 可维护的实现方案。

### 3.4 Declaration Index / Stub Model

声明索引的记录应尽量小，至少包含：
- SymbolKey（语言/模块/容器/名称/签名组成的稳定键）；
- SymbolKind、Name、QualifiedName；
- DeclarationRange、NameRange；
- ContainerKey、Visibility、Modifiers；
- LanguageId、Dialect、Version；
- DocumentId、DocumentVersion、Content Fingerprint；
- SourceRoot/Module/Build Target；
- Index Schema、Provider/Grammar Version。

SymbolKey 不应只使用文本名称；同名重载、局部作用域、不同 Module/Variant 和条件编译环境必须区分。无法确定唯一身份时返回候选集合和 Ambiguous 状态。

索引构建要有初始扫描、增量更新、删除清理、文件移动、重命名、索引损坏恢复、后台重建和进度取消。不要在打开编辑器时同步索引整个 Workspace。

### 3.5 Reference & Usage Search

Find Usages 不是简单字符串搜索。必须分层提供：
- Text Match：文本命中，不承诺语义；
- Identifier Candidate：语法结构识别出的候选引用；
- Resolved Reference：已绑定 SymbolKey；
- Search Scope：当前文件、Module、Project、Workspace、Dependencies；
- Completeness：Complete、Partial、Truncated、Unavailable；
- Confidence / Evidence；
- Excluded / Generated / Binary Source 处理策略。

Rename 只能对明确绑定的引用执行；候选引用、动态语言不确定绑定、反射/字符串引用等需要风险报告和可配置策略。执行多文件修改由 runtime/document transaction 负责。

### 3.6 Type & Dataflow Intelligence

类型事实应按语言能力分层提供：
- Declared Type；
- Inferred Type；
- Expected Type；
- Generic Substitution；
- Overload Resolution；
- Nullability / Mutability / Constness；
- Control Flow Facts；
- Data Flow / Def-Use；
- Exhaustiveness / Pattern Matching；
- Effect / Ownership / Lifetime（仅适用语言）。

每条事实需记录来源、Project Context、输入版本、可信度、是否精确、是否部分。无 Compiler Provider 时可提供语法层级弱推断，但不能冒充编译器语义。

### 3.7 Code Transformation Safety Engine

把“能生成 Edit”与“安全应用 Edit”分开。

语言 Provider 输出：
- Candidate Action；
- Preconditions；
- Required Context；
- Affected Documents；
- Expected Versions；
- Text Edit Plan；
- Conflict/Warning；
- Preview Summary；
- Risk Level；
- Reversibility Claim。

宿主事务层负责：
- 对所有目标文档验证版本；
- 校验编辑范围不重叠；
- 按统一 UTF-8 byte offset 转换；
- 原子提交；
- 失败回滚；
- Undo/Redo；
- 文件创建/移动/删除；
- 保存和外部变更冲突。

Refactoring Provider 不得自行写文件、调用 Android API 或绕过 document-engine。

### 3.8 Embedded Language Mapping Engine

嵌入语言不是简单地把一个范围切出来再调用另一个 Parser。必须支持：
- 一个 Host Document 内多个 Guest Region；
- 一个 Guest Document 由多个 Host Fragment 拼接；
- 转义字符和解码后坐标映射；
- 模板插值区与静态文本区交替；
- 嵌套 Injection；
- Region Overlap/Conflict；
- Host/Guest Revision 对应；
- 映射不可逆或不连续的区域；
- Guest Provider 对 Host 编辑范围的回写建议。

例如 SQL 字符串可能由多个字符串片段拼接；Markdown Fence、HTML Script/Style、Shell Here-doc、模板表达式和 Regex 字符串都需要不同映射规则。映射模型必须支持 Segment List，而不是只保存单一连续 TextRange。

### 3.9 Virtual / Remote / Generated Document Support

VS Code Virtual Workspaces 说明，文件不一定来自本地磁盘；某些语言功能可在单文件或静态库上下文下工作，跨文件 Workspace 功能则可能不可用。

ZeroStudio 应把 Document Source 与 Document URI Scheme 纳入 Provider Selector：
- Local File；
- Untitled / Scratch；
- Archive Entry；
- Remote URI；
- Generated Source；
- Decompiled / Read-only；
- In-memory Preview；
- Embedded Guest Document。

Provider 声明所需能力和适用来源。不能要求所有文档都拥有本地 File Path。只读/反编译文档可提供 Outline、Navigation、Documentation，但禁用 Rename/Refactor 等修改能力。

### 3.10 Language Extension Trust & Isolation

语言包/规则包需要安全边界：
- Manifest Schema 与签名/校验和；
- Provider 来源和许可证；
- 最小权限声明；
- 可访问的 Workspace Scope；
- 网络/进程/文件权限由宿主控制；
- CPU/内存/结果预算；
- 执行超时与强制取消；
- 扩展版本兼容；
- 卸载与缓存清理；
- 崩溃隔离与禁用策略。

第一阶段不建议支持任意第三方 JVM/Native 代码动态加载。先实现内置 Provider 与受限数据驱动 Rule Pack，再研究可信扩展执行环境。

## 4. 能力路由策略矩阵

每个 Capability 必须显式声明组合方式，不能把“Provider Priority”当成通用策略。

| 能力 | 推荐策略 | 说明 |
|---|---|---|
| Language Detection | BEST_MATCH | 综合文件、内容、项目证据并返回置信度/歧义 |
| Parse / Structure | AUTHORITATIVE_SINGLE 或 FALLBACK | 明确 Grammar/ABI，不能静默混合不同语法树 |
| Document Symbols | AUTHORITATIVE_SINGLE | 允许明确的 fallback，但必须保留完整性来源 |
| Folding | MERGE + NORMALIZE | 多来源合并后检查范围嵌套/交叉 |
| Completion | MERGE + RANK + DEDUPLICATE | 本地词汇、索引、Compiler Provider 可组合 |
| Hover | BEST_RESULT 或 COMPOSE | 同一目标的文档、类型、来源信息可组合 |
| Diagnostics | AGGREGATE | 按来源/规则 ID 去重并保留源信息 |
| Definition | AUTHORITATIVE 或 CANDIDATE_SET | 不确定绑定返回候选，不伪造唯一目标 |
| References | STREAMING_AGGREGATE | 支持取消、分页、部分结果和完整性 |
| Formatting | SINGLE | 同一范围通常只能有一个最终格式化权威 |
| Code Actions | MERGE + PRECONDITION_FILTER | 不同动作合并，冲突动作需分组 |
| Refactoring | AUTHORITATIVE_SINGLE + VALIDATION | 必须完成冲突和版本校验 |
| Indexing | PARTITIONED_PARALLEL | 按文档/模块分区，控制并发和内存 |
| Embedded Language | NESTED_ROUTING | 先 Region Mapping，再分派 Guest Provider |

每个策略还需要定义：超时行为、Provider 失败是否继续、是否返回部分结果、结果排序稳定性、去重键、缓存键和错误呈现语义。

## 5. 请求上下文、结果与生命周期统一契约

建议所有语言能力请求共享一个不可变上下文，但不把所有业务字段堆成巨型 DTO。

### 5.1 AnalysisRequestContext

- RequestId；
- WorkspaceId / ProjectId / DocumentId；
- DocumentVersion；
- LanguageEnvironmentRevision；
- ProjectContextRevision；
- RequestedRange；
- TriggerKind（Typing、Explicit、Save、Open、Background、User Action）；
- Cancellation；
- Deadline；
- ResourceBudget；
- ResultLimit；
- ConsistencyRequirement。

### 5.2 AnalysisResultEnvelope

- RequestId；
- Document/Workspace Revision；
- CapabilityId；
- ProviderId / ProviderVersion；
- Result Schema Version；
- Completeness；
- Provenance；
- Confidence；
- Diagnostics；
- Metrics；
- ProducedAt / Duration；
- Cache State。

结果必须区分：
- Empty：成功且确实没有结果；
- Partial：结果有明确未覆盖范围；
- Truncated：触发预算上限；
- Unavailable：没有兼容 Provider；
- Failed：Provider 计算失败；
- Cancelled：请求已取消；
- Stale：结果版本不再适用。

不能用 null 同时表达空结果、未实现、无 Provider 和失败。

### 5.3 生命周期状态机

Provider 生命周期：
`DISCOVERED → VALIDATING → READY → DEGRADED → DRAINING → CLOSED`

请求生命周期：
`CREATED → QUEUED → RUNNING → PARTIAL* → COMPLETED | FAILED | CANCELLED | STALE`

关闭 Provider 时先停止接收新请求，再取消或等待 in-flight 请求，最后释放 Parser/Native/Compiler 资源。关闭动作幂等；异常聚合；一个 Provider 的 close 失败不能阻止其他 Provider 被释放。

## 6. 增量分析与大文档策略

ZeroStudio 的 Document API 使用 UTF-8 byte offset 和版本化 Snapshot/Bounded Read。语言层必须尊重该契约，不能为了兼容传统 Parser 而默认把整个 100 MiB 文档转换成单个 String。

### 6.1 三种分析尺度

- **Viewport / Range Analysis**：围绕光标、可见区域和用户请求范围，优先低延迟；
- **Document Analysis**：完整 Outline、文件内声明摘要、文件级诊断；
- **Workspace Analysis**：跨文件符号、引用、依赖和全项目诊断，后台运行并支持部分结果。

### 6.2 增量失效

每次编辑生成 Change Set，传播到受影响的：
- Parser Region；
- Declaration Summary；
- Scope；
- Reference；
- Type Query；
- Diagnostics；
- Index Records；
- Embedded Regions。

失效粒度由语言 Provider 能力决定。Provider 必须声明增量更新可靠性；不能可靠增量时，回退到有界、可取消的局部/文件重建。

### 6.3 100 MiB 文件约束

- 文档读取必须使用 Bounded Snapshot/Range；
- 大型 AST 不得默认常驻；
- 结构索引采用声明摘要或按需解析；
- 结果数量、节点访问数、深度和内存估算必须有上限；
- 语义分析按需运行，不能自动全文件类型推断；
- 超长行、跨页 UTF-8 字符、CRLF、混合换行和多字节偏移必须测试；
- 取消旧版本分析，结果版本不匹配立即丢弃；
- 缓存只保留可复用的轻量结果，缓存命中必须校验所有输入 Revision。

## 7. 功能场景补充目录

在原有 18 个领域之外，增加以下规划能力：

1. **Compiler Pipeline Integration**：Parse/Declaration/Bind/Type/Diagnostic 的分层访问。
2. **Call Hierarchy & Data Flow**：调用图、入/出调用、变量读写、Def-Use。
3. **Type Hierarchy & Inheritance**：父类型、子类型、实现关系、扩展方法。
4. **Macro / Preprocessor / Conditional Compilation**：宏展开来源、条件分支、编译配置视图。
5. **Generated Source Awareness**：生成文件来源、生成器、只读策略、源映射。
6. **Binary / Library Symbol Awareness**：外部依赖符号、反编译来源、文档和导航。
7. **Semantic Search**：按符号类型、调用关系、继承关系、注解/属性和结构模式查询。
8. **Code Metrics**：复杂度、圈复杂度、依赖耦合、重复结构、可维护性指标。
9. **Security / Taint Analysis Contracts**：来源/传播/汇点模型、规则证据和误报抑制；引擎可由独立分析模块提供。
10. **Test Intelligence**：测试发现、测试与生产代码映射、覆盖率锚点；测试执行归测试模块。
11. **API Compatibility Analysis**：公共 API 变更、弃用、版本差异和调用影响。
12. **Documentation Intelligence**：符号文档、文档链接、示例代码、文档缺失检查。
13. **Notebook / Cell Language**：Cell 身份、执行顺序元数据、跨 Cell 符号环境；执行引擎归 Notebook/Runtime 模块。
14. **Configuration Schema Intelligence**：JSON/YAML/TOML/XML/INI/Properties/Manifest 的 Schema、引用和验证。
15. **Build Script Intelligence**：Gradle/Kotlin DSL/Groovy DSL 等语言能力；构建执行和工程模型归 Build 模块。
16. **Accessibility / Localization Metadata**：资源 Key、字符串引用和本地化完整性；Android 资源模型归 Android Project 模块。
17. **Cross-Language Navigation**：Java↔Kotlin、JNI、C/C++ Header/Implementation、资源 Key↔代码引用。
18. **AI Context Assembly**：按符号/范围/依赖收集上下文，权限过滤和来源追踪；模型调用归 AI 模块。

## 8. 推荐的逻辑模块边界

以下为逻辑分区，不要求立即拆成 Gradle 子模块：

| 逻辑分区 | 核心职责 | 关键依赖 |
|---|---|---|
| foundation | LanguageId、Descriptor、Matcher、Profile、Environment | editor-api |
| syntax | Grammar 元数据、Parser SPI、Syntax Snapshot | editor-api、外部 Parser Adapter |
| semantic | Symbol、Scope、Reference、Type Facts、Resolve | syntax、Workspace Context |
| capability | Capability ID、Descriptor、Availability、Dependency | foundation |
| provider | Provider SPI、Registry、Lifecycle、Health | capability |
| routing | Selector、Composition、Fallback、Merge | provider |
| scheduler | Queue、Priority、Budget、Cancellation、Metrics | routing |
| index-contracts | Declaration/Reference/Call/Type Index API | semantic |
| query-engine | Query Key、Dependency Graph、Invalidation、Cache | semantic、index-contracts |
| features | Completion、Navigation、Inspection、Actions、Formatting | semantic、provider |
| embedded | Region、Segment Mapping、Nested Routing | syntax、features |
| extension-model | Manifest、Rule Pack、Trust、Compatibility | foundation、provider |
| testkit | Provider Harness、Golden Fixture、Property Test | 全部中立契约 |

不要在尚无真实调用链前拆分过多 Gradle module。第一阶段可保留一个 editor-language 模块，通过 package 和 API 边界治理。

## 9. P0 审计结果与修正事项

P0 不应只生成文件列表，还要生成“契约复用与边界迁移表”。

| 审计项 | 当前观察 | 后续处理 |
|---|---|---|
| 生产源码 | 仅 DocumentSymbolResolverImpl | 复用并审查，不重写成重复 Resolver |
| 测试 | 仅 Resolver 测试 | 扩展路由策略、并发、取消、边界和性能测试 |
| Symbol API | editor-api 已有完整请求/结果/Provider/Resolver 基础契约 | 不重复定义 |
| Language API | EditorLanguage.kt 已有 Descriptor/Capabilities/Feature/Session 和多个功能模型 | 先拆分审计，不复制 |
| Folding/API Feature | EditorFeatureContracts.kt 已有 Folding/Decoration/Workspace Edit 等契约 | 复用并检查是否应归 editor-api |
| Syntax Highlight | editor-api 有独立 SyntaxHighlighting API | editor-language 不接入 TSH 高亮 |
| LSP API | editor-api/api/lsp/LspContracts.kt 直接依赖 LSP4J | 单独迁移至 editor-lsp 的边界任务 |
| Gradle 依赖 | 声明 document-engine 和 coroutines.android | 用引用扫描与 dependency insight 核实是否必要 |
| Grammar-Kit | 插件已应用，模块树无 flex/bnf 文件 | 不能报告语法生成已实现 |
| ATS | 当前模块无真实 ATS Provider | 后续独立 Adapter 真实接入 |
| Workspace Index | 当前无索引实现 | 新建契约前先确认现有项目索引设施 |
| Host Wiring | 当前无完整功能宿主接线证据 | 后续逐能力记录 WIRED 状态 |

### 9.1 DocumentSymbolResolver 的后续审查重点

当前 resolver 自行进行结果校验，而 editor-api 的 `SymbolResolution.kt` 已提供 `validateAgainst(request)` 和 `resolveValidated(request)`。后续应检查两套验证是否存在覆盖差异，并统一唯一权威校验入口。

重点测试：
- requestedRange 与返回 Symbol 的关系；
- includeChildren=false 时拒绝带子节点结果；
- 父子范围包含关系；
- 重复节点/多父节点/循环结构；
- selectionRange 和 document bounds；
- Provider close 期间并发请求；
- Provider 抛异常后的资源释放；
- 取消发生在 Provider 执行期间；
- 低优先级 Provider 是否允许作为明确声明的 fallback；
- 不同 Provider 结果是否允许合并。

不能仅因 API 有 `validateAgainst` 就断言 resolver 已调用它；当前生产实现有独立的 validateResult 逻辑。

## 10. 阶段计划扩展

在既有 P0–P16 的基础上，增加更明确的依赖顺序和验收产物：

| 阶段 | 主题 | 关键交付 | 进入条件 |
|---|---|---|---|
| P0-A | editor-language 源码/API 审计 | 完整文件地图、导出签名、依赖报告 | 立即 |
| P0-B | editor-api 边界审计 | LSP 专属 API、语言模型重复/聚合清单 | P0-A |
| P0-C | DocumentSymbol Resolver 审查 | 验证统一方案、路由语义决策 | P0-A |
| P1 | Language Environment | Identity、Matcher、Profile、Revision | P0 完成 |
| P2 | Capability/Provider Platform | Descriptor、Registry、Selector、Lifecycle | P1 |
| P3 | Scheduler & Result Envelope | Budget、Cancellation、Completeness、Metrics | P2 |
| P4 | Syntax & Structure | Parser Contract、Partial Tree、Syntax Snapshot | P1–P3 |
| P5 | Declaration Index | Stub/Declaration Record、Index Schema | P4 |
| P6 | Semantic Query Engine | Query Graph、Invalidation、Cache | P4–P5 |
| P7 | Symbol/Scope/Reference | Resolve、Import、Find Usages | P5–P6 |
| P8 | Core Local Features | Outline、Folding、Completion、Hover、Signature | P2–P7 |
| P9 | Inspection & Diagnostics | Rules、Diagnostics、Suppression、Fix | P6–P8 |
| P10 | Edit Plan & Refactoring | Rename、Extract、Move、Conflict Detection | P7–P9 |
| P11 | Workspace Intelligence | Call/Type/Reference/Dependency Graph | P5–P7 |
| P12 | Embedded/Polyglot | Region Segment Mapping、Nested Routing | P4、P8 |
| P13 | Compiler/Project Bridge | Compiler Facts、Project Context Adapter | P6、P11 |
| P14 | Templates & Code Generation | Snippet、Live/Postfix、Generate | P2、P8 |
| P15 | Extension Trust | Manifest、Rule Pack、Compatibility、Isolation | P2、P9 |
| P16 | Host Integration | Runtime、Presentation、Project、editor-lsp 宿主组合 | P8–P15 |
| P17 | Advanced Analysis | Dataflow、Taint、API Compatibility、Metrics | P11、P13 |
| P18 | Quality & Performance | 100 MiB、Workspace、设备、压力和回归基线 | 全阶段 |

每个阶段的完成状态必须拆分为 SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INTEGRATION_TEST、DEVICE、PERF。一个接口文件只能证明 CONTRACT，不证明功能完成。

## 11. 非功能验收指标

具体阈值必须通过目标设备基线测量后确定，不先虚构统一毫秒数。必须建立以下可测指标：

- 输入后 Outline/Folding/Completion 的 P50/P95 延迟；
- 输入连续变化时旧请求取消延迟；
- 100 MiB 文件的最大临时文本分配、最大 AST/Native 内存；
- Workspace 初始索引吞吐和增量索引延迟；
- 索引命中率、缓存命中率、失效范围；
- Provider 队列等待时间、执行时间、超时率、失败率；
- 取消后资源释放时间；
- 低内存回收后可恢复性；
- 版本过期结果被拒绝的比例；
- 结果完整性/截断状态正确率；
- 大量文件并行打开时的线程和协程数量上限。

基准测试至少覆盖：小文件、典型项目、多模块项目、超大单文件、超长行、深层嵌套、生成文件、虚拟文档、嵌入语言、多语言混合、频繁编辑和 Provider 崩溃。

## 12. 官方研究资料

### IntelliJ Platform
- [Platform Architecture](https://plugins.jetbrains.com/docs/intellij/intellij-platform.html)
- [Indexing and PSI Stubs](https://plugins.jetbrains.com/docs/intellij/indexing-and-psi-stubs.html)
- [PSI References](https://plugins.jetbrains.com/docs/intellij/psi-references.html)
- [Language Injection](https://plugins.jetbrains.com/docs/intellij/language-injection.html)
- [Background Processes](https://plugins.jetbrains.com/docs/intellij/background-processes.html)

### Visual Studio Code
- [Language Extensions Overview](https://code.visualstudio.com/api/language-extensions/overview)
- [Document Selectors](https://code.visualstudio.com/api/references/document-selector)
- [Language Configuration Guide](https://code.visualstudio.com/api/language-extensions/language-configuration-guide)
- [Virtual Workspaces](https://code.visualstudio.com/api/extension-guides/virtual-workspaces)
- [VS Code API](https://code.visualstudio.com/api/references/vscode-api)

### Roslyn / Visual Studio
- [Compiler API Model](https://learn.microsoft.com/en-us/dotnet/csharp/roslyn-sdk/compiler-api-model)
- [Workspace Model](https://learn.microsoft.com/en-us/dotnet/csharp/roslyn-sdk/work-with-workspace)
- [Syntax Model](https://learn.microsoft.com/en-us/dotnet/csharp/roslyn-sdk/work-with-syntax)
- [Semantic Model](https://learn.microsoft.com/en-us/dotnet/csharp/roslyn-sdk/work-with-semantics)

### Eclipse JDT
- [ASTParser API](https://help.eclipse.org/latest/topic/org.eclipse.jdt.doc.isv/reference/api/org/eclipse/jdt/core/dom/ASTParser.html)
- [Java Search Engine](https://help.eclipse.org/latest/topic/org.eclipse.jdt.doc.isv/guide/jdt_api_search.htm)
- [JDT DOM/AST](https://help.eclipse.org/latest/topic/org.eclipse.jdt.doc.isv/reference/api/org/eclipse/jdt/core/dom/package-summary.html)

### rust-analyzer
- [Architecture](https://rust-analyzer.github.io/book/contributing/architecture.html)
- [Contributor Guide / Salsa](https://rust-analyzer.github.io/book/contributing/guide.html)
- [Three Architectures for a Responsive IDE](https://rust-analyzer.github.io/blog/2020/07/20/three-architectures-for-responsive-ide.html)

## 13. 最终架构结论

ZeroStudio 的 editor-language 应建设为一个**按需、增量、可组合、可降级、可追溯的语言智能平台**：

- 以 editor-api 的文档身份、版本、坐标和快照作为唯一文档契约；
- 以 Syntax/Declaration/Binding/Semantic 分层避免把语法树误当语义模型；
- 以 Declaration Index 与 Semantic Query Engine 分离解决大型 Workspace 的索引和增量计算；
- 以 Capability Selector、Composition Policy 和 Scheduler 取代仅按 priority 的简单 Provider 选择；
- 以 Project Context Bridge 接收工程事实，但不依赖 Gradle/AGP/Android 宿主；
- 以 Edit Plan 输出修改建议，所有写入通过 runtime/document transaction；
- 以 Segment Mapping 支持真实的 Embedded/Injected/Polyglot；
- 以 Trust、Budget、Cancellation 和 Health 控制扩展风险；
- TSH 高亮实现继续留在独立引擎/高亮边界；
- 所有 LSP 协议和运行实现唯一归属 editor-lsp，editor-api 中现有 LSP4J 专属契约需要单独审计迁移；
- 不因设计规模大就拆出大量空模块，按真实实现和依赖形成 Gradle 模块。

**下一步不是立即创建几十个接口，而是完成 P0-A/P0-B/P0-C：逐文件导出签名审计、editor-api/LSP 边界核对、Resolver 验证统一审查，以及依赖使用证明。随后输出基于真实仓库的完整源码地图，再进入 P1。**
