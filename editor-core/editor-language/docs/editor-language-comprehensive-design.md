# editor-language：PSI 级语言平台长期战略与重构路线

> 状态：STRATEGY / ARCHITECTURE / ROADMAP。本文是 editor-language 的长期目标基线，不代表其中任何未实现能力已经落地。
> 模块：`:editor-core:editor-language`
> 产品目标：让 ZeroStudio 从代码编辑器逐步发展为可承载多语言、多工程、多工具链的 IDE 平台。
> 架构关键词：PSI-like Program Structure Platform、Semantic Model、Language Frontend、Workspace Intelligence、Code Insight、Refactoring。
> 硬边界：TSH 高亮实现不属于本模块；LSP 协议和实现唯一归属 `:editor-core:editor-lsp`。

---

## 0. 战略方向变更

旧路线的隐含模式是：

`ATS → 自己写 Parser → 自己写 Analyzer → 为每个功能开发一套逻辑`

这不是 ZeroStudio 的长期路线。它把语言支持和功能实现耦合在一起：每新增语言都要重新造结构能力，每新增功能又要重复遍历和分析语法树。最终形成多个 Parser、Analyzer、Symbol、Index 和 Feature Provider 的碎片化集合。

新路线改为：

`成熟语言前端 / 编译器 / PSI / AST / Metadata`
`                 ↓`
`       ZeroStudio Program Structure Platform`
`                 ↓`
`   Symbol / Reference / Scope / Type / Index`
`                 ↓`
` Completion / Navigation / Inspection / Refactoring / Code Generation / ...`

**核心不是让 editor-language 自己解析所有语言，而是让它统一承载、组织、组合和消费不同语言前端提供的程序结构与语义能力。**

长期目标是获得 IntelliJ PSI 级别的开发体验和能力覆盖，而不是在短期内复刻 IntelliJ Platform 的全部内部实现。

### 0.1 目标定义

editor-language 是 ZeroStudio 的长期语言平台。它为 IDE、代码编辑器、源代码、编程语言、DSL、脚本和配置语言提供：

- 可遍历、可查询、可定位、可映射回源代码的程序结构模型；
- 从词法/语法结构到声明、作用域、引用、符号和语义的完整能力层次；
- 可跨文件、跨模块、跨语言、跨工程上下文查询的索引与解析能力；
- 统一的代码智能功能基础设施；
- 安全的源码修改、重构、生成和批量转换能力；
- 可持续接入成熟编译器、PSI、AST、语义引擎和外部工具的语言前端生态。

### 0.2 不再以 ATS 为中心

ATS/Tree-sitter 可以是某些语言的结构前端，但不再是平台的核心，也不是所有语言必须经过的入口。

语言前端可来自：

1. **Native PSI Frontend**：直接复用成熟 PSI，例如 Kotlin Kt PSI。
2. **Compiler Frontend**：复用编译器提供的 AST、Symbol、Type、Resolve 等。
3. **IDE Platform Frontend**：在适当运行环境中复用 IntelliJ PSI/语言插件能力。
4. **Parser Frontend**：ANTLR、Grammar-Kit、手写 Parser 等成熟解析器。
5. **Incremental Syntax Frontend**：Tree-sitter/ATS 等增量结构引擎。
6. **Metadata Frontend**：Schema、IDL、配置描述、反射元数据和生成代码描述。
7. **External Analysis Frontend**：独立分析服务或工具提供的结果；LSP 的协议与客户端实现仍归 editor-lsp，不进入本模块。
8. **Hybrid Frontend**：组合上述多种来源，例如语法结构来自 Parser，类型与 Resolve 来自 Compiler。

前端是能力来源，不是 editor-language 的架构中心。平台必须避免绑定某个 Parser 的节点类型或生命周期。

---

## 1. IntelliJ PSI 的能力本质与 ZeroStudio 的目标

IntelliJ Platform 的价值不只是“有一棵 AST”。PSI 是一套程序结构访问体系，围绕文件、元素、树遍历、引用、Resolve、索引、语义检查、修改和重构建立了统一的 IDE 编程模型。

ZeroStudio 应以这些能力作为长期目标。

### 1.1 PSI 级核心能力矩阵

| PSI 领域 | ZeroStudio 长期目标 | 典型上层功能 |
|---|---|---|
| PsiFile / Language File | 统一源文件与语言视图 | 文件结构、语言注入、多视图 |
| PsiElement | 统一程序结构元素 | 遍历、祖先、子节点、查找 |
| AST / Syntax Tree | 具体语法结构与错误恢复 | 结构导航、代码分析 |
| Text Range | 节点到文档坐标的精确映射 | 光标定位、选择、编辑 |
| Visitor / Tree Traversal | 结构访问和筛选 | Inspection、索引、转换 |
| Named Element | 可命名声明与身份 | Rename、Outline、Search |
| Reference | 源码引用关系 | Go to Declaration、Find Usages |
| Resolve | 名称/调用/导入绑定 | Navigation、Completion、Inspection |
| Scope | 词法、成员、模块和工程作用域 | 名称查找、可见性判断 |
| Stub / Declaration Index | 轻量跨文件声明索引 | 快速符号查找 |
| Semantic Model | 类型、继承、调用和数据流事实 | 类型提示、检查、重构 |
| Modification / Edit Plan | 结构化修改和替换 | Quick Fix、Rename、Refactoring |
| Formatter / Code Style | 语言格式化规则 | Format Document/Selection |
| Inspection / Intention | 可组合的检查和动作 | Problems、Quick Fix |
| Injection / Polyglot | 宿主/嵌入语言映射 | SQL、HTML、Regex、Template |
| Workspace Model | 项目、模块、依赖和源集上下文 | 跨文件语义和工程导航 |

### 1.2 目标是 PSI 级平台，不是 IntelliJ 二进制兼容层

不要求 ZeroStudio 直接实现 `com.intellij.psi.PsiElement` 的二进制兼容，也不要求把整个 IntelliJ Platform 搬进 Android App。

原因：
- IntelliJ PSI 依赖 IntelliJ Platform 的项目、文件系统、索引、读写动作、生命周期和扩展体系；
- Kotlin PSI 的结构 API 与 IntelliJ Platform PSI 概念紧密相关；
- 直接把 IntelliJ Platform 全量运行时放入 Android App，会引入平台适配、依赖体积、类加载、线程模型和生命周期风险；
- Android 应用运行环境与桌面 JVM IDE 环境不同，不能把“Standalone JVM 可运行”直接等同于“Android ART 可运行”。

因此采用 **PSI-like Platform Contract**：保留 PSI 的关键抽象与开发体验，底层允许不同前端适配；不复制 IntelliJ 的所有内部 API，也不强行复用其内部实现。

---

## 2. Kotlin PSI 平替研究结论

Kotlin 是 ZeroStudio 自身的主要开发语言，Kotlin 语言支持应成为第一优先级。首选研究路线不是自己编写 Kotlin Parser，而是评估并复用 JetBrains 官方 Kotlin PSI + K2 Analysis API。

### 2.1 JetBrains 官方组件的分工

- **Kotlin PSI（Kt*）**：提供 Kotlin 源码结构，例如 `KtFile`、`KtElement`、`KtDeclaration`、`KtExpression`。
- **K2 Analysis API（Ka*）**：在 PSI 之上提供语义查询，例如 Symbol、Type、Resolve、继承和调用相关语义。
- **Standalone Analysis API**：允许普通 JVM 工具在没有 IDE 的情况下建立分析 Session；需要调用方提供 Module、Source Roots、Libraries、Classpath 和 Compiler Options。
- **IntelliJ Kotlin Plugin**：在 IntelliJ Platform 内提供 IDE 环境下的 Kotlin PSI 和 Analysis API 集成。

Kotlin PSI 负责“源码是什么结构”；K2 Analysis API 负责“这些结构在当前工程环境下意味着什么”。两者不可混为一层。

### 2.2 可行性结论

**技术上存在比自研 Kotlin Parser 更成熟的复用路线。** 官方 Kotlin Analysis API 已提供 Standalone 使用方式；其核心分析 API 稳定部分可用于普通 JVM 工具，但 Standalone Session/Project Setup API 当前仍标记为 Experimental，升级时需要隔离适配层。

但这不等于可以直接把整套 Kotlin PSI/K2 依赖放进 Android App 并宣称完成：

- Standalone 文档描述的是普通 JVM 应用，不是 Android ART 兼容承诺；
- Kotlin Analysis API 依赖 Kotlin 编译器和 IntelliJ Platform 的部分组件；
- 项目结构、文件系统、模块、库、生命周期等仍需平台组件和宿主提供；
- API/Compiler 版本需要和被分析 Kotlin 语言版本匹配；
- 分析 Session、Symbol、Type 等对象存在生命周期约束，不能任意跨 Session 缓存；
- 必须实测 DEX、R8、反射、类加载、资源占用、启动开销和目标 Android API。

### 2.3 Kotlin 前端实施策略

建立独立的 Kotlin Frontend Adapter，不把 JetBrains 类暴露到 editor-api 或 editor-language 的公共中立模型：

`Document Snapshot`
`      ↓`
`Kotlin PSI Adapter (KtFile / KtElement)`
`      ↓`
`K2 Analysis Adapter (KaSession / KaSymbol / KaType)`
`      ↓`
`ZeroStudio PSI-like Structure + Semantic Facade`
`      ↓`
`Editor Features`

Adapter 负责：
- Document Snapshot 到 Kotlin PSI 文件的输入映射；
- KtElement 到 ZeroStudio Structure Element 的身份/范围映射；
- KtDeclaration 到中立 Declaration/Symbol 的映射；
- KaSymbol/KaType/Resolve 结果到中立语义事实的映射；
- Kotlin 文件、Script、Snippet、Fragment、Generated Source 的不同环境；
- Session 与 Symbol/Type 的生命周期约束；
- DocumentVersion、ProjectContextRevision 和分析结果一致性；
- PSI 修改建议到 ZeroStudio Edit Plan 的转换；
- Kotlin Compiler/Analysis API 版本兼容和能力声明。

不能把 `KtElement`、`KaSymbol`、`KaType` 存入跨请求、跨 Session 的长期公共缓存。可持久化的是经过映射的中立摘要、稳定 SymbolKey、源位置和版本化索引记录。

### 2.4 Kotlin 前端的候选部署形态

必须通过真实原型比较，不能预先假定其中一种可行：

| 方案 | 运行位置 | 优势 | 风险/限制 | 定位 |
|---|---|---|---|---|
| A. Android App 内嵌 | App/ART 进程 | 调用链直接、无 IPC | ART/依赖兼容、体积、内存、启动、类冲突 | 优先验证，未验证不承诺 |
| B. 独立 JVM 服务 | 桌面/远端 JVM | 与官方 Standalone 使用模型接近 | Android 本机不一定有 JVM；部署和 IPC | 可用于桌面/远端分析 |
| C. Android 子进程隔离 | Android 独立进程 | 可隔离崩溃和内存峰值 | 仍是 ART，不解决 JVM/ART 兼容问题 | 仅在 A 可运行后验证 |
| D. 编译器/分析离线任务 | CI/开发机/远端 | 完整工具链环境、版本控制容易 | 实时编辑体验受 IPC/网络影响 | 补充能力，不替代本地实时前端 |
| E. Kotlin 语言服务 | 通过 editor-lsp 接入 | 复用外部工具生态 | LSP 实现归 editor-lsp；能力和部署独立 | 可选宿主方案 |

### 2.5 Kotlin POC 必须验证的事项

1. 官方 Kotlin PSI 是否能在项目目标 Android API/ART 上安全初始化和解析文件。
2. K2 Analysis API Standalone Session 能否在 Android 环境构建并稳定释放。
3. 是否存在不可用的 JVM 文件系统、反射、类加载、线程或服务组件。
4. R8/ProGuard 是否需要 keep 规则；是否有动态加载和 ServiceLoader 限制。
5. 解析 1 MiB、10 MiB、100 MiB Kotlin 文本的内存峰值与耗时。
6. 编辑后增量更新是否可用；Standalone Session 是否必须重建。
7. Kotlin 多模块、Gradle Variant、Classpath、JDK、Android SDK、KMP Module 的环境如何提供。
8. Kt PSI / Ka Symbol / Ka Type 的有效期和线程约束如何转换为 ZeroStudio 请求模型。
9. 许可证、依赖传递、发布方式和 Android 分发合规。
10. Kotlin Compiler/Analysis API 每个目标版本升级的兼容测试矩阵。

若 A/B 不能满足 Android 实时编辑的内存、延迟或兼容性要求，则采用本地轻量结构能力 + 外部/隔离语义分析的分层降级方案；不能退回到自研完整 Kotlin Parser。

---

## 3. ZeroStudio PSI-like Platform：核心对象模型

以下是目标模型，不代表现有 editor-api 已提供全部接口。新增契约前必须先审计并复用现有 API。

### 3.1 Program Structure 层

建议提供下列稳定概念：

- **ProgramFile**：文档在某个语言视图下的根结构。
- **ProgramElement**：统一结构节点。
- **ElementKind**：语言无关的元素分类。
- **LanguageElementKind**：语言专属细分类，由 Frontend Adapter 映射。
- **ElementIdentity**：在 DocumentId + DocumentVersion + FrontendRevision 范围内稳定。
- **ElementRange**：与 editor-api UTF-8 byte offset 契约一致。
- **ElementParent/Children**：结构关系。
- **ElementVisitor**：深度优先/广度优先/短路遍历。
- **ElementQuery**：按 Kind、Name、Range、Flags、Ancestor 查找。
- **ElementOrigin**：源文件、生成文件、注入区域、反编译文件等来源。
- **SyntaxError**：错误节点、错误位置、错误恢复信息。
- **Trivia**：注释、空白、分隔符等源代码附属结构；具体保留能力由 Frontend 声明。

不要要求所有前端必须构建完全相同的树形结构。中立层保证公共操作与语义；保留 Frontend-Specific Payload 供语言专用功能在受控 Adapter 内使用。

### 3.2 Declaration / Symbol 层

- NamedDeclaration；
- SymbolKey；
- SymbolKind；
- QualifiedName；
- Signature / Callable Signature；
- Visibility / Modifiers；
- Container / Owner；
- Declaration Site；
- Source Origin；
- Export / Public API；
- Generated / Synthetic；
- Partial / Incomplete；
- Symbol Equivalence / Alias。

SymbolKey 必须跨索引重建稳定，并区分重载、模块、方言、目标平台和编译配置。不得仅用名称作为身份。

### 3.3 Reference / Resolve 层

- ProgramReference；
- ReferenceRange；
- ReferenceKind；
- ResolveTarget；
- ResolveCandidate；
- ResolveStatus：Resolved、Ambiguous、Unresolved、Incomplete、Unsupported；
- ResolveEvidence；
- ResolveScope；
- Reference Search；
- Rename Safety。

必须允许一个引用拥有多个候选结果；动态语言、宏、反射和条件编译环境下不能伪造唯一 Resolve。

### 3.4 Scope / Semantic 层

- Lexical Scope；
- Member Scope；
- Package/Namespace Scope；
- Module Scope；
- Project Scope；
- Import/Using Scope；
- Type Facts；
- Inheritance Facts；
- Call Facts；
- Data Flow Facts；
- Constant Evaluation；
- Macro/Preprocessor Facts；
- Nullability/Mutability/Ownership Facts。

语义模型必须声明来源和精度：Compiler-Exact、Frontend-Resolved、Heuristic、Syntax-Only、Unknown。不能把弱推断伪装为编译器结果。

### 3.5 PSI Modification / Edit 层

IntelliJ PSI 的重要价值是结构化修改。ZeroStudio 不应让前端直接修改真实文档，而应输出：

- Element Replacement；
- Child Insertion/Removal；
- Declaration Rename；
- Import Update；
- Qualified Name Rewrite；
- Formatter Result；
- Refactoring Edit Plan；
- Multi-document Edit Plan；
- Preconditions / Expected Versions；
- Conflict / Risk Report。

最终文本变更必须由 document-engine/runtime 的统一事务提交，保障版本校验、原子性、Undo/Redo 和外部变更冲突处理。

---

## 4. Language Frontend Platform：多前端，而非单解析器

### 4.1 Frontend SPI 的职责

Frontend 不是“Parser Provider”的同义词。一个 Frontend 可提供一项或多项能力：

- Parse / Syntax Tree；
- Structure Query；
- Declaration Extraction；
- Reference Extraction；
- Resolve；
- Type Analysis；
- Diagnostics；
- Completion；
- Formatting；
- Refactoring；
- Index Contribution；
- Embedded Language Mapping。

每项能力独立声明版本、范围、上下文要求、增量支持、预算、生命周期和完整性。

### 4.2 Frontend 适配层级

| 层级 | 说明 | 示例 |
|---|---|---|
| L0 Text | 纯文本能力 | 搜索、基础词汇补全 |
| L1 Lexical | Token/Trivia | Lexer |
| L2 Syntax | AST/PSI/CST | Kt PSI、ANTLR、ATS |
| L3 Structure | Declaration/Scope/Reference | 语言结构 Provider |
| L4 Semantic | Resolve/Type/Call/Inheritance | K2 Analysis API、Compiler |
| L5 Workspace | Cross-file Index/References | Stub Index、Compiler Index |
| L6 Transform | Safe Edit/Refactoring | PSI/AST transformation + Edit Plan |

语言可以从 L0/L1 起步，逐步增加能力；但平台不要求每个语言都从 L0 自己写到 L6。成熟前端可以直接提供 L2–L6。

### 4.3 多 Provider 组合

每个 Capability 明确声明：
- AUTHORITATIVE_SINGLE；
- FALLBACK；
- MERGE；
- AGGREGATE；
- RANKED_MERGE；
- CANDIDATE_SET；
- STREAMING_AGGREGATE；
- NESTED_ROUTING。

例如 Kotlin 的 Syntax 和语义可以由 Kotlin Frontend 权威提供；本地词汇补全与 Kotlin Semantic Completion 可以合并；Diagnostics 可以聚合编译器、规则和工程检查结果；Rename 必须有明确的语义绑定和事务校验。

### 4.4 Frontend 不得污染公共模型

公共模型不能直接暴露：
- `KtElement` / `KaSymbol` / `KaType`；
- `com.intellij.psi.*`；
- Tree-sitter Node/Tree/Query；
- ANTLR ParserRuleContext；
- LSP4J 类型；
- 任何 Native pointer/handle。

适配器可在内部保留短生命周期的原生句柄，但必须通过稳定 ElementIdentity、DocumentVersion 和 Session 生命周期控制访问。

---

## 5. IntelliJ PSI 能力域完整目标

长期发展不是只做 Outline 和 Completion。能力地图按 PSI 的真实价值组织。

### 5.1 结构理解
- AST/PSI Tree；
- Element Visitor / Query；
- Syntax Error Recovery；
- Declaration / Named Element；
- Scope / Parent / Owner；
- Structure View / Breadcrumb；
- Folding / Delimiter / Text Object；
- Language Injection / Embedded Region。

### 5.2 语义理解
- Reference / Resolve；
- Definition / Implementation；
- Find Usages；
- Symbol Search；
- Type Inference / Expected Type；
- Overload Resolution；
- Import / Package Resolution；
- Call Hierarchy；
- Type Hierarchy；
- Data Flow / Control Flow；
- Constant Evaluation；
- Macro / Preprocessor；
- Cross-Language Symbol Mapping。

### 5.3 Code Insight
- Completion；
- Smart Completion；
- Auto Import；
- Import Optimization；
- Hover / Quick Documentation；
- Signature Help；
- Parameter Info；
- Inlay Hints；
- Code Lens；
- Semantic Context；
- Documentation Lookup。

### 5.4 Code Quality
- Syntax Diagnostics；
- Compiler Diagnostics；
- Inspections；
- Lint Rules；
- Suppression；
- Quick Fix；
- Intentions；
- Error Recovery；
- Duplicate Code / Structural Search；
- Security/Taint Analysis；
- Complexity / Metrics；
- API Compatibility Inspection。

### 5.5 Code Transformation
- Rename；
- Safe Delete；
- Extract Method/Function/Variable；
- Inline；
- Move；
- Change Signature；
- Introduce Parameter/Property；
- Convert Syntax；
- Generate Constructor/Getter/Override；
- Implement Members；
- Import Rewrite；
- Format Code；
- Structural Replace；
- Multi-file Refactoring；
- Preview / Conflict / Rollback。

### 5.6 Workspace Intelligence
- File/Module/Project/Workspace Symbol；
- Declaration/Stub Index；
- Reference Index；
- Search Index；
- Call/Type/Inheritance Graph；
- Dependency Graph；
- Generated Source Map；
- Binary/Library Symbol；
- External Documentation；
- Build Variant / Target Context；
- Test-to-Production Mapping。

### 5.7 语言与工程拓展
- Kotlin / Java / Groovy；
- C / C++ / JNI；
- Rust / Go / Python / JavaScript / TypeScript；
- XML / JSON / YAML / TOML / Properties；
- SQL / Regex / Shell；
- Markdown / HTML / CSS；
- Gradle Kotlin DSL / Groovy DSL；
- Android Manifest / Resource / Compose DSL；
- Protocol/IDL/Schema；
- Template / Notebook / Embedded Languages。

具体语言支持以成熟前端复用和工程优先级决定，不意味着一次性实现所有语言。

---

## 6. Workspace、Index 与 Project Context

### 6.1 Project Context Bridge

editor-language 只消费中立工程事实，不拥有 Android/Gradle 工程模型。

输入包括：
- Workspace / Project / Module；
- Source Root / Test Root / Generated Root；
- Language Version / Compiler Options；
- Classpath / Library / SDK；
- Build Variant / Target；
- Dependency Graph；
- Conditional Compilation；
- File Origin / Read-only / Excluded。

Android/Gradle/Kotlin/Java/C++ 专用模块负责采集并转换这些信息。

### 6.2 Index 分层

1. File Index：文件元数据和文本搜索。
2. Declaration/Stub Index：跨文件声明摘要。
3. Reference Index：符号引用关系。
4. Semantic Query Cache：Resolve、Type、Call 等派生结果。
5. Graph Index：继承、调用、依赖和数据流图。

索引可重建，必须有 Schema Version、Frontend Version、Language Version、Project Context Revision 和内容指纹。索引损坏不能阻止文件编辑。

### 6.3 增量一致性

任何结构/语义结果必须关联：
- DocumentId；
- DocumentVersion；
- Language Environment Revision；
- Project Context Revision；
- Frontend/Compiler Version；
- Index Schema Version。

旧版本结果不能写回当前文档。无法增量更新的前端允许有界重建，但必须可取消并有明确成本声明。

---

## 7. 大文档与移动端运行时约束

ZeroStudio 目标包括 100 MiB 级文档，不能将传统 IDE 的“完整 PSI 树常驻内存”直接照搬。

必须提供：
- Lazy/Partial Structure；
- Range/Viewport Analysis；
- Declaration Summary；
- On-demand Semantic Session；
- Bounded Text Snapshot；
- Incremental Invalidation；
- Node/Depth/Time/Memory Budget；
- Result Truncation/Completeness；
- Cancellation；
- Native/Compiler Session 生命周期隔离。

对 100 MiB 源文件，不承诺所有语言前端都能构建完整 PSI。平台应按能力声明降级：文本编辑始终可用，结构功能按需启用，跨文件语义按资源预算启用。

---

## 8. 模块归属与硬边界

### 8.1 editor-language
拥有中立 PSI-like 模型、语言环境、Frontend SPI、Capability/Provider Platform、Semantic Facade、Index Contracts、Edit Plan、语言规则和语言功能调度。

### 8.2 editor-api
拥有文档身份、版本、范围、快照、基础编辑器功能契约。已有语言 API 必须审计、拆分和复用，不能复制第二套 DocumentSymbol/Diagnostic/LanguageId。

### 8.3 editor-lsp
唯一拥有 LSP 协议、LSP4J、JSON-RPC、Client/Server、Transport、Session、LSP Provider/Adapter 和进程生命周期。

### 8.4 editor-runtime / document-engine
拥有文档修改、事务、原子提交、Undo/Redo、跨文档 Edit 应用。

### 8.5 editor-presentation
拥有 UI 绘制、装饰、CodeLens/Inlay 的视觉呈现、Outline/Problems 面板。

### 8.6 TSH / Syntax Highlight
拥有 Tree-sitter/TSH 高亮执行、Query/Capture/Renderer/主题映射。editor-language 可消费与高亮无关的结构能力，但不能持有高亮实现。

### 8.7 Project / Build / Android
拥有 Gradle、AGP、Android SDK、Manifest、Resource、Build Variant 和工程导入。通过 Project Context Bridge 向语言平台提供中立数据。

---

## 9. 推荐的长期逻辑架构

逻辑分区，不要求立即拆成多个 Gradle 模块：

1. `psi.model`：ProgramFile、ProgramElement、ElementIdentity、ElementRange、Visitor。
2. `psi.frontend`：Frontend Descriptor、Frontend Session、Feature Contribution。
3. `language.foundation`：LanguageId、Dialect、Version、Descriptor、Environment。
4. `language.capability`：Capability Catalog、Availability、Dependency。
5. `language.provider`：Registry、Lifecycle、Health、Compatibility。
6. `language.routing`：Selector、Composition Policy、Fallback、Merge。
7. `semantic.symbol`：Declaration、SymbolKey、SymbolKind。
8. `semantic.scope`：Scope、Visibility、Import。
9. `semantic.reference`：Reference、Resolve、Candidate。
10. `semantic.type`：Type Facts、Inference、Substitution。
11. `semantic.query`：Query Graph、Dependency Tracking、Cache。
12. `workspace.index`：File/Stub/Reference/Graph Index Contracts。
13. `workspace.context`：Project Context Bridge。
14. `features.inspection`：Inspection、Diagnostic、Suppression、Quick Fix。
15. `features.refactoring`：Refactoring Analysis、Edit Plan、Safety。
16. `features.completion`：Completion、Ranking、Auto Import。
17. `features.navigation`：Definition、References、Hierarchy。
18. `polyglot`：Injection、Embedded Region、Segment Mapping。
19. `templates`：Snippet、Live Template、Code Generation。
20. `runtime`：Budget、Cancellation、Metrics、Version Validation。
21. `frontend.kotlin`：Kotlin PSI + K2 Analysis API Adapter（独立集成边界）。
22. `testkit`：Frontend Harness、Golden Tests、Property Tests、Performance Fixtures。

第一阶段保留单 Gradle 模块，通过 package 分层；只有当依赖、发布或平台隔离确实需要时再拆模块。

---

## 10. 重写后的实施路线

### Phase 0 — 现有契约与运行环境审计
- 审计 editor-api 的 Language、Symbol、Diagnostic、Folding、CodeAction、Document 坐标契约；
- 审计 editor-language 当前 Resolver 和 Provider；
- 审计 LSP4J 是否越界存在于 editor-api；
- 审计 TSH 与语言结构是否有不必要耦合；
- 审计 Gradle 依赖和 Android/ART 兼容边界；
- 输出完整源码地图、API 复用矩阵、模块依赖图。

验收：没有重复模型；所有权明确；没有未经证明的依赖兼容结论。

### Phase 1 — PSI-like Core Contract
- ProgramFile / ProgramElement / ElementIdentity / ElementRange；
- Visitor / Query / Tree Snapshot；
- Declaration / Named Element；
- Frontend Capability Descriptor；
- Source Mapping / Element Origin；
- Version / Lifetime Contract。

验收：能适配至少一个真实成熟前端，不只是手写 Mock Tree。

### Phase 2 — Kotlin PSI + K2 Feasibility Spike
- 建立独立 Kotlin Frontend 原型；
- JVM Standalone 跑通 Kt PSI + K2 Analysis；
- Android ART 兼容性独立验证；
- 版本、内存、启动、增量、生命周期和依赖冲突测试；
- 决定内嵌、隔离进程或外部服务的产品路线。

验收：给出设备实测报告；未通过的能力明确标记不可用，不做“理论可行”声明。

### Phase 3 — Frontend Platform
- Frontend Registry；
- Session/Lifecycle；
- Capability Contribution；
- Compatibility Selector；
- Result Envelope；
- Cancellation/Budget；
- Multi-Frontend Routing。

验收：同一中立接口可接入不同实现，不暴露前端私有类型。

### Phase 4 — Kotlin First-Class Language Support
- Kotlin PSI 结构树；
- Declaration/Symbol；
- K2 Resolve/Type；
- Completion/Navigation/Inspection；
- Rename/Refactoring Edit Plan；
- Kotlin Script/DSL；
- Gradle/Android Project Context。

验收：对真实 Kotlin 项目完成结构、语义和修改闭环。

### Phase 5 — Workspace Intelligence
- Project Context；
- Declaration/Stub Index；
- Reference Index；
- Symbol Search；
- Find Usages；
- Cross-file Resolve；
- Incremental Invalidation。

验收：多模块项目索引、增量更新、删除/移动/重命名和索引恢复。

### Phase 6 — Code Insight & Quality
- Completion、Hover、Signature、Auto Import；
- Diagnostics、Inspection、Suppression；
- Quick Fix、Intentions；
- Formatting；
- Inlay/CodeLens 数据契约。

验收：每个功能明确数据来源、完整性、延迟和版本一致性。

### Phase 7 — Safe Refactoring
- Rename；
- Extract/Inline/Move；
- Change Signature；
- Import Rewrite；
- Generate Members；
- Multi-file Edit Plan；
- Preview、Conflict、Rollback。

验收：所有修改通过 document transaction；无绕过文档引擎的写入。

### Phase 8 — Polyglot & Additional Languages
- Java 与 Kotlin 互操作；
- C/C++/JNI；
- XML/JSON/YAML/TOML/SQL/Regex；
- HTML/Markdown/Template；
- Language Injection；
- Segment Mapping；
- Compiler/Parser/ATS/Metadata 前端。

验收：至少两个不同类型前端共存，证明平台不是 Kotlin 专用包装层。

### Phase 9 — IDE Platform Expansion
- Call/Type Hierarchy；
- Structural Search/Replace；
- Code Generation；
- API Compatibility；
- Test Awareness；
- Build/Dependency Intelligence；
- Security/Taint Analysis；
- AI Context Assembly。

验收：能力按插件/Provider 可组合扩展，不将工程/UI/执行职责混入 editor-language。

### Phase 10 — Production Quality
- 大文件和多模块性能；
- 内存与并发预算；
- Provider 崩溃隔离；
- 索引损坏恢复；
- 版本兼容矩阵；
- 设备和集成测试；
- License/Supply Chain 审计。

---

## 11. 决策原则

1. **优先复用成熟前端，不重复实现成熟编译器。**
2. **平台抽象稳定，前端实现可替换。**
3. **PSI-like 结构和语义模型是长期资产，ATS 只是可选输入。**
4. **Kotlin 优先复用官方 Kt PSI + K2 Analysis API；Android 兼容性必须实测。**
5. **语言前端不直接拥有文档写入权。**
6. **语法结构不等于语义结论。**
7. **索引摘要与短生命周期 PSI/Compiler Session 分离。**
8. **LSP 实现只属于 editor-lsp。**
9. **高亮执行只属于独立 TSH/Highlight 模块。**
10. **任何能力都要区分 SPEC、CONTRACT、SOURCE、WIRED、BUILD、TEST、DEVICE、PERF。**
11. **不为了架构图好看而提前创建大量空模块。**
12. **不能以“支持 Kotlin PSI”掩盖只支持语法解析、没有工程语义的事实。**

---

## 12. 官方研究资料

### IntelliJ PSI / Platform
- [The IntelliJ Platform](https://plugins.jetbrains.com/docs/intellij/intellij-platform.html)
- [PSI Elements](https://plugins.jetbrains.com/docs/intellij/psi-elements.html)
- [Implementing Parser and PSI](https://plugins.jetbrains.com/docs/intellij/implementing-parser-and-psi.html)
- [Indexing and PSI Stubs](https://plugins.jetbrains.com/docs/intellij/indexing-and-psi-stubs.html)
- [Stub Indexes](https://plugins.jetbrains.com/docs/intellij/stub-indexes.html)

### Kotlin PSI / K2 Analysis API
- [Kotlin Analysis API](https://analysis-api.kotlinlang.org/)
- [Standalone Mode](https://analysis-api.kotlinlang.org/topics/Standalone/)
- [Standalone Project Structure](https://analysis-api.kotlinlang.org/topics/Standalone-Project-Structure/)
- [Kotlin PSI and Analysis API Reference](https://kotlin.github.io/analysis-api/api/)
- [KtPsiFactory](https://kotlin.github.io/analysis-api/api/psi-api/org.jetbrains.kotlin.psi/-kt-psi-factory/)
- [Analysis API in IntelliJ Plugins](https://analysis-api.kotlinlang.org/topics/IntelliJ-Plugins/)
- [Kotlin compiler repository](https://github.com/JetBrains/kotlin)

### 版本与平台事实
- Kotlin Analysis API 的核心分析接口与 Standalone Session Setup 的稳定性等级不同；Standalone Project Setup 当前为 Experimental。
- Standalone 模式面向普通 JVM 工具，不等于 Android ART 兼容认证。
- IntelliJ IDEA 的 Kotlin 插件已转向 K2 Analysis API；新集成应以 K2 为主线，不再围绕 K1 Binding Context 设计。

---

## 13. 最终定义

**editor-language 的长期目标，是成为 ZeroStudio 的 PSI 级程序结构与语言智能平台。**

它不以某一种 Parser 为中心，而以统一的程序结构、语义、索引、引用、修改和语言功能模型为中心；它可以接入 Kotlin PSI/K2、其他语言编译器、成熟 AST/PSI、ATS、Schema 和外部分析能力。

对于 Kotlin，优先研究并复用 JetBrains 官方 Kt PSI + K2 Analysis API；对于其他语言，优先复用成熟前端；只有没有可用成熟前端且确有产品价值时，才考虑自研 Parser/Analyzer。

这使 ZeroStudio 的长期投资集中在真正难以替代的平台能力上：统一结构访问、跨前端语义、Workspace Index、Code Insight、Safe Refactoring、Polyglot 和 IDE 扩展生态。
