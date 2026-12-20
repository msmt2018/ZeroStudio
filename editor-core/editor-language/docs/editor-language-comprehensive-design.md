# editor-language：完整语言智能平台架构、能力目录、应用场景与实施路线

> 状态：DESIGN / SPEC。本文定义目标架构和验收标准，不表示所列能力已经实现。
> 模块：`:editor-core:editor-language`
> 参考：IntelliJ IDEA / IntelliJ Platform、Visual Studio Code Extension API、Android Studio 公开产品与开发者文档。
> **硬边界：不包含 TSH/Tree-sitter 高亮执行引擎及绘制；不包含任何 LSP 协议、Client、Server、Transport、JSON-RPC、LSP Provider/Adapter 或服务器进程管理源码。全部 LSP 源码唯一归属 `:editor-core:editor-lsp`。**

## 0. 目标：从语言能力注册表升级为 Language Intelligence Platform

本模块是 ZeroStudio 面向代码编辑器、IDE、DSL、脚本、配置文件和工程分析的长期语言基础设施。它不是 LanguageId + Profile + 几个 Provider 的轻量注册表。

参考成熟产品时借鉴能力和架构思想，不照搬内部实现：
- **IntelliJ IDEA / IntelliJ Platform**：PSI/AST 思想、Resolve、Reference、Stub Index、Code Insight、Inspection、Intention、Quick Fix、Refactoring、Structure View、Language Injection、Live Templates。
- **Visual Studio Code**：Declarative/Programmatic Language Features、Document Selector、Completion、Hover、Signature Help、Definition、References、Code Actions、CodeLens、Inlay Hints、Folding、Document Links、Formatting、Semantic Tokens、Snippets、Workspace Symbols 和扩展贡献模型。
- **Android Studio**：继承 IntelliJ 平台语言能力，并在宿主/Android 专用模块增加 Android Project Model、Gradle、Manifest、资源、布局、Compose、Lint 和构建上下文。

产品功能不等于模块所有权。编辑器绘制、文档写入、LSP、Android 工程模型和 UI 工具窗口必须留在各自模块；editor-language 提供语言侧模型、分析、能力契约和本地 Provider 基础。

### 0.1 设计原则

1. Language-first：以语言身份、版本、方言和文件上下文组织能力。
2. Structure + Semantics：语法结构事实与语义结论分层，AST 节点不等于语义解析结果。
3. Capability-oriented：以稳定 Capability ID 描述功能。
4. Provider-neutral：ATS、Regex、Compiler、Metadata、Index、规则和自定义引擎可以提供能力；LSP 实现不属于本模块。
5. Incremental by design：支持增量、范围请求、失效传播和版本校验。
6. Large-document safe：使用 editor-api 稳定快照/范围读取，不默认展平整份文档。
7. Read/compute separated from mutation：分析 Provider 不直接改文档；修改交给 runtime/document transaction。
8. Deterministic and explainable：结果包含来源、证据、置信度、版本、完整性和失败原因。
9. Degradable：索引未就绪、编译器缺失或规则超预算时保留本地编辑能力。
10. Host-neutral：不将 Android Context、Activity、Intent、Service、UI、文件系统和进程启动塞入核心语言模型。
11. Extensible but safe：扩展具备版本、能力声明、预算、权限边界、冲突处理和卸载语义。
12. No false completion：SPEC、API、实现、接线、测试、设备验证和性能验收分别记录。

## 1. 模块职责和硬边界

### 1.1 editor-language 负责

- 语言身份、别名、语言家族、方言、文件匹配和语言识别。
- Language Descriptor、Profile、配置继承/覆盖、版本和兼容性。
- Grammar/Parser 描述性元数据、结构模型契约和外部结构引擎适配契约。
- 中立语言结构模型：节点、Token/Trivia 元数据、声明、作用域、Reference、语法错误和结构范围。
- 语言能力目录、依赖关系、可用性和功能开关。
- Provider SPI、注册、发现、选择、路由、组合、调度、取消和生命周期。
- 文件内结构分析、符号提取、作用域/引用分析及语言级规则。
- Folding、Outline、Delimiter、Text Object、结构导航、Completion 等可由本地 Provider 实现的能力。
- 通用语义结果模型：Definition、References、Diagnostics、Code Actions 等中立结果；不定义 LSP 协议或专用适配契约。
- Inspection、Quick Fix 建议、重构分析、格式化分析和 Edit Plan 模型。
- 语言级索引模型/Provider 契约；实际 Workspace 持久化索引引擎可独立实现。
- 嵌入语言、模板语言、注入语言及多语言文档范围映射。
- Snippet/Template、代码生成模板、Postfix/Live Template 的语言侧定义。
- 语言包、规则包、Profile 包和自定义 DSL 扩展模型。
- 性能预算、缓存键、结果 provenance、观测数据和测试夹具。

### 1.2 明确不负责

| 内容 | 正确归属 |
|---|---|
| TSH Parser/Compiler/Executor/Native Runtime、Tree-sitter JNI/NDK、Native Tree 生命周期 | Windbell TSH / 独立 Tree-sitter 引擎及其独立适配边界 |
| TSH/ATS 高亮 Query 执行、Highlight Capture、高亮缓存、语法颜色和主题映射 | 独立高亮模块/现有高亮引擎 |
| TextStyle、Decoration、Canvas、Viewport、Inline UI 绘制 | `:editor-core:editor-presentation` |
| 文档真相、Piece Tree、文档事务、分页、文件读写和恢复 | editor-api、document-engine、document-paging、document-io |
| LSP 协议、LSP4J、JSON-RPC、Client、Server、Transport、会话、进程管理、LSP Provider/Adapter | **`:editor-core:editor-lsp`，全部 LSP 源码统一归属** |
| Android Context/Activity/Service/Intent、Android 文件/权限和进程启动 | App/Android 宿主适配模块 |
| Gradle Tooling、Android Project Model、Manifest/资源/Compose 专用模型 | Android/Project 专用模块 |
| 终端、构建、调试器、包管理器、设备管理 | 对应工程工具模块 |
| 应用 WorkspaceEdit、写文件、跨文件事务和撤销栈 | editor-runtime、document-engine、document-io、宿主事务 |
| 诊断列表、Problems 面板、工具窗口和设置 UI | editor-presentation / App |

### 1.3 LSP 严格边界

editor-language 不依赖 editor-lsp，不定义 LSP 专用 SPI、Provider、Adapter、Session、Protocol DTO 或 Transport API。上层宿主可同时依赖两个模块，负责把 editor-lsp 结果映射到编辑器中立功能展示/动作模型。该映射属于宿主集成层或 editor-lsp 对外 facade，不得放入 editor-language。

不得以“通用 Provider”名义创建实际承载 LSP 请求/响应的接口；通用语言模型不得暴露 LSP 方法名、协议对象或生命周期。

## 2. 总体架构

逻辑层次（不意味着立即拆成 Gradle 子模块）：

1. **Language Foundation**：Identity、Descriptor、Profile、Version、Language Matching。
2. **Syntax & Structure**：Grammar metadata、Syntax Model、Structure Snapshot、Embedded Language。
3. **Semantic Model**：Symbol、Scope、Reference、Type Fact、Resolution、Import/Module。
4. **Capability Platform**：Capability Catalog、Provider SPI、Registry、Router、Scheduler、Lifecycle。
5. **Code Intelligence**：Completion、Navigation、Inspection、Quick Fix、Refactoring、Formatting。
6. **Workspace Intelligence Contracts**：Index、Project Context、Dependency/Call/Type Graph 的语言侧契约。
7. **Language Extension Ecosystem**：Language Pack、Rule Pack、Template、Custom DSL、Extension Manifest。
8. **Runtime Support**：Incremental Invalidation、Cache、Budget、Metrics、Trace、Cancellation。
9. **Host Integration Boundary**：中立 facade/结果；宿主装配 editor-lsp、Project Model、Runtime 和 Presentation。

```text
Document / Project Context
          |
 Language Detection
          |
 Descriptor + Profile
          |
 Capability Snapshot
          |
 Provider Registry
          |
 Capability Router / Scheduler
     /       |        \
   ATS     Regex    Compiler
 Structure  Text     / Index
     \       |       /
     Neutral Language Results
          |
 Version / Range / Budget Validation
          |
 editor-runtime / Host
          |
 Presentation / Document
```

LSP 不出现在 Provider 实现树中。宿主可旁路组合 editor-lsp 结果，但不得将其实现塞入本模块。

## 3. Language Foundation

### 3.1 Language Identity

Canonical LanguageId、Display Name、Aliases、Language Family、Dialect、Variant、Version Range、Extension、Compound Extension、File Name Pattern、MIME、Shebang、有限前缀 Content Signature、扩展名冲突消歧、用户显式覆盖、文件/项目/嵌入区域识别、Unknown/Ambiguous/Unsupported/Detected 状态、识别证据和 ID 迁移。

### 3.2 Language Descriptor

描述 ID、名称、家族、方言、别名、版本、文件匹配、注释/括号/缩进元数据、声明/作用域/导入结构元数据、Grammar/Compiler/Schema 标识、默认能力、兼容性、语言包版本、来源、许可证和校验和。不得持有 Parser 实例、Android Context、文档快照或 Native handle。

### 3.3 Language Profile

表达当前文件/项目的有效语言环境：LanguageId、Dialect、Language Version、Grammar/Parser 选择元数据、编译目标/参数/宏/include path、缩进/换行/注释/括号/格式化规则、Feature Flags、Provider 策略/预算、Embedded Language 规则、配置来源、Profile Revision/Hash。优先级：显式文件设置 > 项目 > 用户 > 内置默认；安全限制不可被项目配置静默放宽。

### 3.4 Language Configuration

借鉴 VS Code declarative configuration：Line/Block Comment、Brackets、Auto Closing/Surrounding Pairs、Indentation/On Enter Rules、Word Pattern/Boundary、Folding Marker、Electric Characters、Auto Indent、Comment Toggle、Smart Enter 规则元数据。颜色绘制不属于本模块。

## 4. Syntax & Structure

### 4.1 中立结构模型（借鉴 PSI 思想，不复制 PSI）

SyntaxNode（类型、父子关系、全局范围、语法状态）、Token/Trivia、Declaration、Scope、Reference、Import/Export、Syntax Error、Embedded Region。支持 partial tree、error recovery、lazy materialization 和按需结构访问；不要求每个 Provider 生成完整常驻对象密集 PSI 树。

### 4.2 Grammar / Parser

Grammar 元数据和兼容性、Parser Provider 选择、全量/增量/范围解析、错误恢复、不完整输入、Parse Snapshot、增量 Edit Mapping、坐标转换、Grammar ABI、预算、深度限制、取消和故障隔离。Tree-sitter/ATS 是外部结构引擎；本模块只消费结构事实。

### 4.3 ATS 使用范围

ATS 可用于 Folding、Outline、结构导航、声明/导入/调用/注解提取、Text Object、Expand/Shrink Selection、结构规则、Embedded Language 边界、Inline Candidate 锚点、Test/Function/Region 发现。

ATS 不能单独证明类型正确性、重载解析、符号唯一身份、跨文件引用完整性、宏展开语义、重构行为安全或运行时行为。TSH 高亮 Query/Capture 不属于 ATS 结构 Provider 实现范围。

## 5. Semantic Model

### 5.1 Symbol

SymbolId、Name、Qualified Name、Kind、Declaration/Name/Selection Range、Container、Parent、Visibility、Modifiers、Source Document/Revision、Origin、Confidence、Resolution State、Completeness。类型覆盖 Class、Interface、Object、Function、Method、Constructor、Property、Field、Variable、Parameter、Type Alias、Enum、Namespace、Module、Package、Macro、Label、Type Parameter、Annotation、Trait、Extension 等。

### 5.2 Scope / Resolve / Reference

Lexical/Block/Function/Class/Module Scope、Shadowing、Visibility、Import Alias、Declaration-to-Reference、Reference Candidates；状态 Resolved、Unresolved、Ambiguous、Partial、Stale；区分局部绑定和跨文件解析来源；支持增量失效。

### 5.3 Type Facts

Inferred/Declared/Expected Type、Generic Parameter/Argument、Subtype/Assignable Relation、Overload Candidate、Nullability、Mutability、Constness、Type Evidence/Provenance。必须标记来源和可信度，不能把 ATS 推断冒充 Compiler 结论。

### 5.4 Module / Import

Import、Export、Package、Namespace、Module Graph、Dependency Edge、Alias、Wildcard/Static Import、Unused/Unresolved Import、Circular Dependency Candidate、Build Target/Source Set 元数据。

## 6. 完整语言功能目录

### 6.1 语言识别和基础编辑
Language/Dialect Detection、Language Configuration、Comment Toggle、Block Comment、Auto Indent、Smart Enter/Backspace、Bracket Matching、Pair Completion、Surround With、Word/Identifier Boundary、Folding Marker、Snippets、Tab Stops、Placeholder Navigation、Language-specific Key Action Metadata。

### 6.2 结构分析与编辑
Document Symbols/Outline、Folding Ranges、Breadcrumb Structure、Structure Navigation、Syntax-aware Expand/Shrink Selection、Text Objects（函数/参数/表达式/语句/块/注释）、Declaration/Statement Boundary、Import Grouping、Region Detection、Structural Search/Replace Pattern、Multi-cursor Structural Anchors、Embedded Region Navigation。

### 6.3 Completion / IntelliSense
Word/Symbol/Member/Type/Import/Keyword/Grammar/Path/File/Resource/Snippet Completion、Ranking、Filtering、Deduplication、Resolve/Detail/Documentation、Commit Character、Insert/Replace Range、Expected Type、Context-aware Completion、Session、Partial Result、Cancellation。

### 6.4 Hover / Signature / Context
Hover Documentation、Symbol Quick Documentation、Signature Help、Parameter Information、Type Information、Error Explanation、API/Library Documentation、Usage Examples、Resolve-on-demand Detail。

### 6.5 Navigation / Find Usages
Go to Declaration/Definition/Type Declaration/Implementation、Find References/Usages、File/Project Usages、Go to Symbol/Workspace Symbol、Related Symbol、Call Hierarchy、Type Hierarchy、Inheritance/Implementation Hierarchy、Super/Sub Declaration、Import/Module Navigation。

### 6.6 Diagnostics / Inspections / Lint
Syntax/Semantic/Compiler Diagnostics、Static Analysis、Code Style、Probable Bug、Performance、Security、Deprecated API/Compatibility、Unused Symbol/Import、Duplicate/Dead Code Candidate、Complexity/Maintainability、Suppression、Inspection Profile/Severity/Scope、Incremental/On-the-fly Analysis。Android Lint、Compiler 和外部工具可在对应模块实现。

### 6.7 Quick Fix / Intention / Code Actions
Quick Fix、Intention、Context/Refactor Action、Add/Remove Import、Add Annotation/Modifier、Convert Syntax、Generate Missing Member、Implement/Override、Inspection Fix、Fix All、Availability Predicate、Preview、Risk、Confirmation Requirement。

### 6.8 Refactoring
Rename、Change Signature、Extract Method/Function/Variable/Constant、Inline Variable/Function/Method、Move Declaration/Class/File、Safe Delete、Introduce Parameter/Field、Pull Up/Push Down、Extract Interface/Superclass、Convert Anonymous/Lambda/Function、Encapsulate Field、Optimize Imports、Organize Declarations、Package/Module Refactoring、Structural Search & Replace、Preview、Conflict Detection、Impact Analysis。

Provider 负责分析、候选和 Edit Plan；多文件修改、原子性、Undo/Redo、保存和回滚由 editor-runtime/document-engine/document-io 宿主事务负责。ATS 不能单独保证重构安全。

### 6.9 Formatting / Code Style
Whole Document/Range/On-Type Formatting、Format-on-Save 策略元数据、Indentation/Tabs/Spaces、Line Wrapping、Brace/Blank Line Rules、Import Layout/Optimize Imports、Code Style Profile、Formatter Capability Negotiation、Format Diff/Edit Plan、Idempotence Tests。

### 6.10 Inlay / CodeLens / Inline Data
Parameter Name、Inferred/Return Type、Chained Call Hints、Reference/Usage Count、Test Count、CodeLens Command Descriptor、Inline Completion Candidate、Inline Value/Annotation Anchor、Linked Editing Ranges。仅提供数据与锚点；UI、绘制和点击行为归 presentation/runtime。

### 6.11 Documentation / API Knowledge
Symbol Documentation、Doc Comment Parsing、Documentation Link Resolution、Markdown/HTML Documentation Model、External API Reference Metadata、Deprecated/Since/Experimental Tags、Example Snippet Association、Documentation Search Index Contract、Quick Documentation Content Model。

### 6.12 Code Generation / Templates
Generate Constructor/Getter/Setter/Override/Implement/Test/Documentation Stub、File/Class/Module Templates、Live/Postfix/Surround Templates、Template Variables、Context Predicate、Expansion Plan、Generated Code Provenance。

### 6.13 Embedded / Injected / Polyglot
Host/Guest Language、Injection Rule、Template String Injection、HTML/CSS/JS/SQL/Regex in String、Markdown Fenced Code、XML Attribute/Script Region、Nested Regions、Host↔Guest Range Mapping、Nested Provider Routing、Cycle Prevention、Overlap Validation。

### 6.14 Structural Search / Pattern Rules
AST/Structure Pattern、Declaration/Call/Annotation/Import Pattern、Structural Search Query、Structural Replace Template、Rule Pack、Match Explanation、False-positive Suppression、Bounded Query Execution。

### 6.15 Test / Framework Awareness
Test Declaration Discovery、Framework Metadata、Test Method/Case/Parameterized Structure、Test/Production Source Relationship、Test Navigation Anchors、Naming/Annotation Rules、Framework Inspections/Templates。运行测试归测试模块。

### 6.16 Build / Project Context
Language Version、Source Set、Module、Compile Target、Macro/Include/Classpath Metadata、Dependency/Library Symbols、Generated Source、Build Variant、Project Profile、Build Configuration Diagnostics。Gradle Tooling 和 Android Project Model 不属于本模块。

### 6.17 DSL / Config / Data Languages
JSON/JSONC/YAML/TOML/XML/HTML/CSS/SQL/Regex/Shell/Markdown/Protocol Schema/Build DSL/Custom DSL：Schema Validation、Key/Value Completion、Path Navigation、Duplicate Key、Required Property、Value Type、Enum Completion、Schema Hover、Formatting/Sorting、Cross-file Reference Candidate、Embedded Expression。

### 6.18 AI-assisted Features（可选）
Explain Code、Suggested Refactoring、Generate Documentation/Tests、Natural Language to Code Action、Error Explanation、API Usage Suggestion。AI 结果标记建议性和置信度；默认不直接执行修改，必须经宿主确认并走 Edit Plan/事务。

## 7. Provider Platform

### 7.1 Provider 分类
Language Detector、Grammar/Parser、Structural、Symbol/Scope/Reference、Completion、Documentation、Navigation、Inspection/Diagnostic、Code Action/Refactoring Analyzer、Formatter、Template/Snippet、Schema/Metadata、Compiler、Project Index、Custom Rule。**不定义 LSP Provider 类型或 LSP Adapter。**

### 7.2 Provider Descriptor
ProviderId/Version/Source/License、Language/Dialect/Version 匹配、Capability ID、输入输出模型版本、Grammar/Compiler ABI、Document/Project/Workspace Scope、Incremental/Range/Partial 能力、确定性/可信度/优先级、Dispatcher、时间/节点/内存/结果预算、Cancel/Close/in-flight 生命周期、健康状态和降级策略。

### 7.3 Registry / Router / Scheduler
1. 按 Language/Profile/Capability 过滤；
2. 检查版本、Grammar ABI、工程上下文和权限；
3. 检查健康状态及预算；
4. 按能力选择 SINGLE、FALLBACK、MERGE、AGGREGATE、BROADCAST；
5. 调度并发、去重、取消旧请求；
6. 校验文档版本、Profile revision、范围、结果数和来源；
7. 合并、稳定排序、去重并保留 provenance；
8. 记录 metrics/trace 并释放临时资源。

不同 Capability 必须声明合并语义，不能用一个全局 priority 解决所有冲突。

### 7.4 Lifecycle
Registration、Unregistration、Activate/Deactivate、Warm-up/Ready/Degraded/Failed、in-flight tracking、Close admission、Cancel/Drain、Resource release、Failure isolation、Recovery。Provider close 不得提前释放仍被请求使用的 Native/Compiler 资源。

## 8. Workspace Intelligence / Index Contracts

借鉴 IntelliJ File-Based Index、Stub Index 思想：File Metadata、Declaration/Symbol、Name/Qualified Name、Import/Dependency、Reference、Type/Inheritance、Call、Test Discovery、Documentation、Schema/Resource Reference Index。

索引必须增量、分片、版本化和可重建；支持未就绪状态（类似 Dumb Mode），基础编辑继续可用；结果携带 Index/Workspace Revision 和 completeness；删除/重命名清理旧索引；不长期驻留全项目文本；持久化索引引擎与语言侧契约分离。

## 9. Embedded Language / Polyglot

Document 可包含多个 Language Region：RegionId、ParentRegionId、LanguageId、Host/Guest Range、映射方向、Nesting Depth、Priority、Ownership、Detection Evidence、Overlap Resolution、Incremental Boundary Invalidation。示例：HTML 中 CSS/JS、Kotlin/Java 字符串中的 SQL/Regex、Markdown fenced code、模板表达式、XML 脚本。分页边界不是语言 Region 边界；范围始终使用 editor-api 全局坐标。

## 10. 模块协作

| 模块 | 职责 |
|---|---|
| editor-api | DocumentId、Revision、Range、Snapshot、统一坐标 |
| document-engine / paging | Piece Tree、分页、有界读取 |
| document-io | 编码、外部变更、保存/恢复事务 |
| editor-runtime | 命令、Code Action、Edit Plan、撤销和事务 |
| editor-presentation | Outline、Folding、Inlay、Diagnostics、Completion 展示 |
| editor-lsp | 独占全部 LSP 源码；宿主组合，不反向依赖 |
| project/index modules | Workspace、模块、依赖、索引上下文 |
| Android/Gradle modules | Android Project Context、Gradle、Manifest、资源、Compose 元数据 |
| TSH/Tree-sitter | 外部结构引擎，通过独立 Adapter 提供结构事实 |

editor-language 不依赖 editor-lsp、presentation、runtime UI、Android App 或具体 TSH Native 实现。依赖必须无环。

## 11. 缓存、增量和版本一致性

缓存键包含 DocumentId/Revision、LanguageId/Profile Revision、ProviderId/Version、Grammar/Compiler/Schema Version、Project/Workspace/Index Revision（适用时）、Capability ID 和 Request Scope。

编辑后按 Provider 声明的影响范围失效；结构树、符号、引用、诊断和索引分层失效；无法可靠增量时受控重建；旧结果不得覆盖新版本；重复请求合并；快速输入时取消或降级低优先级任务。缓存必须有容量、TTL/版本淘汰和观测指标。

## 12. 大文档与性能

- 默认按可见范围、结构范围和按需查询；全文件扫描显式声明并受预算限制。
- 使用 Piece Tree/Document Snapshot 有界读取；分页不丢失全局坐标和跨页结构。
- 长行、深层嵌套、极端符号数量和恶意 Regex 有预算。
- Parser/Compiler/Index 不在 UI 主线程运行。
- 请求支持优先级、取消、去重和 backpressure。
- Partial 必须明确标记，不伪装完整；故障、超时、内存压力触发隔离/降级。

测量输入到结构结果延迟、Folding/Outline 首次结果、增量解析/索引耗时、Completion p50/p95、队列等待/取消响应、JVM/Native Heap/PSS、缓存命中和重建成本，以及 100 MiB、多百万行、超长行、深层嵌套表现。先建立设备基线，再设回归阈值，不虚构性能指标。

## 13. 安全、扩展和兼容性

Language Pack/Rule Pack/Provider Manifest 声明版本、来源、许可证、哈希和依赖；外部 Provider 默认不获得任意文件/网络/进程/写权限；Regex/ATS 查询设置复杂度、时间、节点、结果预算；Compiler/Native 崩溃不得影响编辑；插件卸载取消请求、失效缓存、释放资源；Profile 升级失败保留最后有效版本；AI/外部建议不得绕过用户确认和文档事务。

## 14. Android Studio 能力的正确边界

Android 专用模块提供领域模型并消费本模块语言能力：Gradle Build Model/Variant/Source Set、Manifest 结构/属性/权限/组件导航、Resource XML/资源 ID/引用/补全、Layout XML、Compose 结构与预览关联、Kotlin/Java Android API 检查、Android Lint 映射、Navigation Graph、Data/View Binding、AIDL/Protobuf/Room Schema、SDK/AGP/compileSdk/minSdk/targetSdk 兼容性、NDK/CMake/C++ 项目上下文。

editor-language 只提供通用语言能力和中立结果契约；Android 专用语义/工程模型归 Android/Project 模块，构建执行归 Build 模块，预览归 UI/Preview 模块。

## 15. 应用场景矩阵

| 场景 | 组合能力 | 主要 Provider/模块 |
|---|---|---|
| Kotlin/Java/C++ 文件打开 | 识别、Profile、结构、符号 | Foundation + Parser |
| 编辑时折叠 | 增量结构、Folding | ATS/Parser Structural |
| 大文件 Outline | 有界解析、符号快照 | Structural + Symbol |
| Go to Declaration | Scope/Reference/Resolve | Compiler/Index/宿主语义服务 |
| Find Usages | Symbol Index + Reference | Workspace Index |
| 补全 | Context、Symbol、Type、Ranking | Local/Compiler |
| 错误提示 | Syntax/Inspection/Compiler Diagnostics | Inspection/Compiler |
| 快速修复 | Diagnostic + Action + Edit Plan | Rule/Compiler + Runtime |
| Rename | Symbol Identity + Reference Search + Conflict | Semantic/Index + Runtime |
| Extract Method | Structure + Scope + Type + Control Flow | Parser/Compiler + Runtime |
| Optimize Imports | Import Model + Usage Analysis | Structure/Index |
| Format on Save | Formatter + Profile + Save Transaction | Formatter + document-io/runtime |
| 参数提示 | Call Structure + Type Facts | Structural/Compiler |
| CodeLens | Symbol/Reference/Test Metadata | Index/Test |
| SQL in String | Embedded Language + SQL Provider | Injection + SQL |
| Markdown Code Fence | Region Detection + Child Language | Embedded Router |
| JSON Schema | Schema + Validation + Completion | Schema Provider |
| Android Manifest | XML Structure + Android Context | XML + Android module |
| Compose Kotlin | Kotlin Structure + Compose Metadata | Kotlin + Android module |
| C/C++ 工程 | Compile Context + Macro + Include + Index | Compiler/Project |
| DSL 插件 | Descriptor + Grammar + Rule Pack | Extension Platform |
| AI 代码解释 | Symbol Context + Documentation + AI | Host AI integration |

## 16. 测试与验收

**单元测试**：LanguageId/alias/dialect/matcher、Profile merge/revision/conflict、Capability dependency、Provider registry/router/lifecycle、Scope/Reference/Resolve、Symbol identity/range/provenance、Embedded Region、Cache invalidation、Result validation、Cancellation/timeout/close race。

**功能测试**：Folding/Outline/Text Object、Completion/Resolve/Ranking、Hover/Signature、Definition/References/Workspace Symbols、Inspection/Quick Fix、Rename/Extract/Inline Edit Plan、Formatting、Snippet/Template、Schema/Embedded Language、索引未就绪和故障降级。

**架构测试**：
- editor-language 无 editor-lsp Gradle 依赖；
- 无 LSP4J/JSON-RPC/Transport/Server 类型；
- 无 TSH Highlight Capture/Renderer 依赖；
- 不依赖 Android UI；
- 不重复定义 editor-api 文档身份/坐标；
- Gradle 依赖无环；
- API 不泄漏具体 Native 类型。

**大文档/设备测试**：100 MiB、多百万行、超长行、混合语言、深层嵌套、连续输入/撤销/大范围粘贴、取消并发、前后台/低内存/Native 崩溃、版本一致性、JVM/Native/PSS 和延迟回归。

## 17. 分阶段开发计划

| 阶段 | 主题 | 主要交付 |
|---|---|---|
| P0 | 仓库和 API 审计 | Resolver/API/依赖/重复实现清单 |
| P1 | Language Foundation | Identity、Descriptor、Matcher、Profile、Configuration |
| P2 | Capability Platform | Capability Catalog、Provider Descriptor、Registry、Router、Scheduler |
| P3 | Syntax & Structure | 中立结构模型、Parser Contract、增量/范围语义 |
| P4 | Symbol & Scope | Symbol、Scope、Reference、Resolve、Import |
| P5 | Core Editor Features | Folding、Outline、Delimiter、Text Object、Navigation |
| P6 | ATS Structural Integration | 外部 ATS 结构适配，真实 Folding/Outline，不接高亮 |
| P7 | Local Intelligence | Completion、Hover、Signature、本地 Diagnostics、规则 |
| P8 | Inspection & Actions | Inspection、Quick Fix、Intention、中立 Action 模型 |
| P9 | Refactoring & Formatting | Edit Plan、重构分析、Formatter、Import Organizer |
| P10 | Index & Workspace Contracts | Symbol/Reference/Import/Call/Type 索引契约 |
| P11 | Embedded & Polyglot | Injection、Template、Markdown/HTML/SQL |
| P12 | Templates & Code Generation | Snippet、Live/Postfix Template、Generate Actions |
| P13 | Extension Ecosystem | Language Pack、Rule Pack、Manifest、安全卸载 |
| P14 | Host Integration | Runtime/Presentation/Project/editor-lsp 宿主组合；不向本模块加入 LSP 代码 |
| P15 | Android/Project Expansion | Android/Gradle/Manifest/Compose 专用模块协作 |
| P16 | Quality & Performance | 大文档、设备、稳定性和性能基线 |

阶段可并行审计，但公共契约按依赖顺序稳定；禁止先建大量空接口，再把接口存在当成功能完成。

## 18. 源码地图规划原则

P0 审计当前目录、导出 API、包名、Gradle 依赖和测试后，再生成最终逐文件地图。逻辑目录建议：

- `identity/`：LanguageId、Descriptor、Matcher、Detection；
- `profile/`：Profile、Configuration、Merge、Revision；
- `capability/`：CapabilityId、Descriptor、Availability、Dependency；
- `provider/`：Provider API、Descriptor、Registry、Lifecycle；
- `routing/`：Router、Selection、Composition、Fallback；
- `runtime/`：Scheduler、Budget、Cancellation、Metrics；
- `syntax/`：Syntax Model、Parser Contract、Parse Snapshot；
- `structure/`：Folding、Outline、Text Object、Navigation；
- `semantic/`：Symbol、Scope、Reference、Resolve、Type Facts；
- `completion/`：Completion Context、Item、Ranking、Resolve；
- `documentation/`：Hover、Signature、Documentation Model；
- `diagnostics/`：Diagnostic、Inspection、Severity、Suppression；
- `actions/`：Intention、Quick Fix、Code Action、Edit Plan；
- `refactoring/`：Rename/Extract/Inline/Move 分析模型；
- `formatting/`：Formatter Contract、Style、Format Result；
- `index/`：Index Contract、Symbol/Reference Query；
- `embedded/`：Language Region、Injection、Range Mapping；
- `templates/`：Snippet、Live Template、Postfix、Generation；
- `rules/`：Rule Descriptor、Rule Pack、Rule Execution；
- `extensions/`：Manifest、Compatibility、Trust、Install Metadata；
- `testing/`：Fixtures、Golden Tests、Provider Test Harness。

以上是逻辑边界，不要求全部形成 Gradle 子模块。禁止空壳目录、重复已有契约或将 LSP/TSH 高亮源码混入。

## 19. 当前基线与完成定义

已知现有实现包含 `DocumentSymbolResolverImpl`，先审计其 API 和职责，再决定复用/扩展/迁移，不能重复建设 Resolver。Grammar-Kit 插件存在不等于 Grammar 已实现；ATS 外部项目存在不等于 ZeroStudio 已接入。

每项功能分别记录 SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INTEGRATION_TEST、DEVICE、PERF。完成必须有真实 Provider、宿主调用链、版本/取消/错误处理、边界测试和性能证据（适用时）。不能以接口定义、文档描述、ATS 查询成功或 LSP 模块存在作为 IDE 功能完成证据。

## 20. 官方参考资料

- IntelliJ Platform SDK：<https://plugins.jetbrains.com/docs/intellij/intellij-platform.html>
- IntelliJ Parser and PSI：<https://plugins.jetbrains.com/docs/intellij/implementing-parser-and-psi.html>
- IntelliJ Indexing and PSI Stubs：<https://plugins.jetbrains.com/docs/intellij/indexing-and-psi-stubs.html>
- IntelliJ Modifying PSI：<https://plugins.jetbrains.com/docs/intellij/modifying-psi.html>
- IntelliJ Code Inspections：<https://plugins.jetbrains.com/docs/intellij/code-inspections.html>
- VS Code Extension Capabilities：<https://code.visualstudio.com/api/extension-capabilities/overview>
- VS Code Programmatic Language Features：<https://code.visualstudio.com/api/language-extensions/programmatic-language-features>
- VS Code Extension API：<https://code.visualstudio.com/api/references/vscode-api>
- Android Studio UI：<https://developer.android.com/studio/intro/user-interface>
- Android Studio Overview：<https://developer.android.com/studio/intro>

---

**最终定义：editor-language 是 ZeroStudio 的通用语言智能平台，负责语言身份、结构/语义模型、语言能力、Provider 扩展与路由、代码分析和语言级工程能力契约。它借鉴 IntelliJ 的结构/索引/语义体系、VS Code 的语言功能与扩展体系、Android Studio 的工程语言场景，但不复制它们的内部实现；不包含 TSH 高亮实现，不包含任何 LSP 源码，不替代文档、运行时、渲染和工程宿主模块。**
