# editor-language：编程语言能力平台完整架构与开发计划

> 状态：DESIGN / SPEC。本文定义目标边界、能力模型、扩展机制、应用场景、实施顺序与验收标准；不表示本文列出的功能已经实现或接入。
>
> 目标模块：`:editor-core:editor-language`
>
> 本文特别约束：**editor-language 不承载 TSH 引擎及其语法高亮实现源码，也不承载任何 LSP 协议、客户端、服务器、传输或适配实现源码**。它建设的是面向编程语言的通用能力平台。ATS 可以作为一种结构事实提取技术，为折叠、内联、符号、代码分析等功能提供输入，但 ATS/TSH 不是整个模块的唯一技术路线。所有 LSP 相关源码统一归 `:editor-core:editor-lsp`。

## 1. 模块定位

`editor-language` 是 ZeroStudio 编辑器体系中的语言能力平台（Language Capability Platform）。它负责把“某种编程语言”与“该语言能够提供的编辑器/IDE 功能”连接起来，并为不同实现技术提供统一的发现、注册、路由、生命周期、结果校验和版本管理机制。

它不等同于：
- 语法高亮引擎；
- Tree-sitter 或 TSH/ATS 引擎；
- LSP 协议/客户端/Provider/Adapter 或语言服务器进程管理器；
- 编译器、完整类型系统或项目索引数据库；
- 编辑器渲染器、文档存储或命令执行器。

它解决的核心问题是：**对于同一个语言或语言家族，如何统一描述和路由本地语法分析、ATS 结构查询、编译器分析、规则引擎和用户扩展提供的语言能力。LSP 服务由 editor-lsp 实现，并由上层宿主与本模块能力组合，不进入本模块源码或依赖图。**

语言功能既可以依赖 ATS，也可以完全不使用 ATS。例如：
- ATS/语法树 Provider 提取代码块边界，供 Folding 使用；
- editor-lsp 可在宿主层提供跨文件定义、引用、类型信息；editor-language 不实现或适配 LSP；
- 编译器 Provider 提供精确诊断、类型推断或格式化；
- Regex/词法扫描 Provider 提取简单结构或标记；
- 自定义规则 Provider 处理 DSL、配置语言、模板语言；
- 项目模型 Provider 结合构建配置解析模块、依赖和源码集。

## 2. 核心设计原则

1. **Language-first, capability-oriented**：先识别语言与运行环境，再按能力路由 Provider，不将某个解析器绑定为语言唯一实现。
2. **Provider 可替换**：同一能力允许多个 Provider；按兼容性、优先级、来源可信度和运行状态确定执行策略。
3. **语法事实与语义结论分层**：语法树/ATS 匹配是结构证据，不自动等于类型、符号身份或跨文件语义结论。
4. **ATS 是可选技术**：ATS 可支撑结构查询和语言特征提取，但不应成为所有语言能力的强制依赖。
5. **外部语义服务是可选增强**：本地编辑、基础语言识别和可用的本地功能不能依赖独立语义服务在线；LSP 服务及其实现完全由 editor-lsp 管理。
6. **版本化结果**：所有异步结果携带文档版本、语言配置版本、Provider 版本及适用范围；过期结果不得直接应用。
7. **大文档有界处理**：使用稳定快照、范围读取和增量结果；禁止默认把整份文档展平为 String/ByteArray。
8. **平台边界清晰**：核心契约尽量平台无关；Android Uri、Context、进程启动和文件访问由宿主/平台适配层负责。
9. **不重复造轮子**：文档模型、Piece Tree、分页缓存、渲染、LSP 协议、事件总线均复用现有模块。
10. **能力缺失可解释**：明确报告 Unsupported、Unavailable、Partial、Stale、TimedOut、Cancelled 等状态，不用空结果伪装成功。

## 3. 责任范围

### 3.1 editor-language 负责

- 语言身份、语言别名、文件扩展名、MIME、shebang、文件名模式及语言家族元数据。
- 语言 Profile、语言配置版本、语言环境和项目级语言覆盖。
- 语言能力描述、能力依赖、能力冲突和能力可用性。
- Grammar/解析方案的描述性元数据与选择策略；不拥有 Tree-sitter native parser 实现。
- 语言 Provider 的注册、发现、优先级、能力路由、组合策略和生命周期契约。
- 统一的语言功能输入/输出模型、范围模型、诊断来源、置信度和结果完整性。
- 本地语言功能的编排契约：符号/Outline、Folding、Bracket/Delimiter、Text Object、语法结构导航、注入语言映射等。
- 语言级规则、配置、功能开关、Provider 选择策略及扩展点；Provider SPI 不包含任何 LSP 专用协议或适配类型。
- ATS/Tree-sitter/Regex/Compiler 等实现与编辑器功能之间的中立适配契约；不定义 LSP 协议、LSP Provider 或 LSP Adapter 契约。
- 语言能力的测试夹具、兼容性检查、能力矩阵和可观测性规范。

### 3.2 明确不负责

| 不负责的内容 | 正确归属 |
|---|---|
| TSH parser、ATS 编译器/执行器、Tree-sitter JNI、Native parser 生命周期、语法树内存管理 | Windbell TSH / Tree-sitter 外部引擎及其独立适配边界 |
| TSH/ATS 高亮规则执行、Highlight Capture、语法颜色映射、主题色解析、语法高亮缓存 | 独立语法高亮适配/呈现模块；不得迁入本模块 |
| 最终像素绘制、TextStyle、Decoration 绘制、Viewport 绘制 | `:editor-core:editor-presentation` |
| Piece Tree、文档事务、快照存储、分页与缓存 | `:editor-core:document-engine`、`:editor-core:document-paging` |
| LSP4J 协议模型、JSON-RPC、传输、客户端、Provider/Adapter、Server 进程启动/重启和会话管理 | `:editor-core:editor-lsp`（全部 LSP 源码唯一归属） |
| 诊断列表 UI、Problems 面板、Decoration 显示 | analysis/presentation/宿主 UI |
| 跨文件符号持久化索引、依赖图数据库和 Workspace 文件监视 | 项目分析/索引服务；本模块只定义语言侧输入输出与 Provider 契约 |
| 执行编辑命令、应用 WorkspaceEdit、保存文件和多文件事务 | editor-runtime、document-engine、document-io、editor-lsp 宿主集成 |
| 终端、构建任务、调试器、包管理器 | 对应工程工具模块 |

### 3.3 与 TSH/ATS 的关系

ATS 是可被语言 Provider 使用的一种结构查询能力。它可以从语法树中提取函数声明、类型声明、区域边界、嵌套块、调用表达式、注解、导入项等结构事实，再由上层 Provider 解释为折叠区域、符号、内联候选、导航目标或静态规则结果。

但本模块不得复制或内嵌 TSH 引擎源码，也不得承载 TSH 的高亮执行链。ATS Provider 只通过稳定适配接口消费外部引擎提供的结构事实；引擎依赖、ABI、Native 生命周期和高亮管线由独立适配边界管理。若未来需要保留独立 `editor-language-ats` 工程模块，它也不得将 TSH 高亮实现搬入 `editor-language`。

## 4. 语言身份与 Profile

### 4.1 LanguageId

采用稳定、规范化的语言标识，例如：
- `java`、`kotlin`、`kotlin-script`
- `c`、`cpp`、`rust`、`go`
- `python`、`javascript`、`typescript`
- `html`、`css`、`json`、`yaml`、`toml`
- `bash`、`sql`、`markdown`
- 项目自定义 DSL、模板语言和嵌入语言。

LanguageId 不应直接使用显示名称、扩展名或 Grammar 文件名作为主键。别名需要归一化；扩展名冲突必须允许按项目上下文、shebang、文件内容特征和用户选择消歧。

### 4.2 LanguageDescriptor

描述语言的静态信息：
- canonical ID、显示名称、语言家族、别名；
- 文件扩展名、复合扩展名、文件名模式、MIME、shebang；
- 是否大小写敏感、注释语法、字符串/标识符基础元数据；
- 支持的语言能力声明；
- 关联 Grammar/编译器生态标识；不保存或解析 LSP 协议配置。
- 默认 Profile 和兼容版本范围；
- 来源、许可证、维护者和版本信息。

Descriptor 只描述能力和元数据，不应直接持有 Parser、Activity、Context 或长生命周期 Native 对象。

### 4.3 LanguageProfile

Profile 表达某个语言在当前工作区/文件中的实际配置：
- LanguageId 与 Profile ID；
- Grammar/Parser Provider 选择；
- ATS、Regex、Compiler 等本模块 Provider 组合；LSP 服务配置与生命周期由 editor-lsp 管理。
- 功能启用/禁用及覆盖规则；
- 语言版本、工具链版本、目标平台和构建配置；
- 格式化、缩进、注释、括号和命名约定；
- 嵌入语言/模板区域映射；
- 配置来源（内置、项目、用户、插件）及优先级；
- Profile revision、内容哈希和兼容性信息。

配置优先级建议：显式文件覆盖 > 项目配置 > 用户配置 > 内置默认值。覆盖合并必须可解释并可追踪来源。

## 5. 语言能力目录

能力应使用稳定的 Capability ID，而不是以某个实现类名作为功能标识。

### 5.1 语言识别与基础结构

- 文件/内容语言识别、别名消歧、混合语言识别；
- 注释、字符串、标识符和基础词法区域；
- Grammar 选择、语言版本兼容性；
- 结构节点查询、语法错误区域和不完整输入容错；
- 嵌入语言/模板语言的宿主-子语言范围映射。

### 5.2 代码结构与编辑体验

- Outline / Document Symbols；
- Folding Ranges：函数、类、对象、注释、区域、导入组等；
- Bracket/Delimiter Matching；
- Syntax-aware Selection / Expand Selection；
- Text Objects：函数、参数、语句、块、注释、表达式；
- Smart Enter / Smart Backspace / Indentation；
- Auto Indent、Comment Toggle、Import Region；
- 代码区域导航、上一个/下一个结构、结构边界定位；
- Inlay Anchor/Inline Region 的结构候选提取；
- 语法感知的多光标/批量编辑辅助。

这些功能由 Provider 提供语言结构信息；具体编辑命令和 UI 行为由 editor-runtime/宿主执行。

### 5.3 符号与导航

- Declaration / Definition；
- References / Implementations；
- Workspace Symbols；
- Type Hierarchy / Call Hierarchy；
- Import/Export、模块和包关系；
- 文件内符号作用域和局部绑定；
- 符号身份、来源范围、容器、可见性、置信度和解析状态。

文件内语法提取可由 ATS/Tree-sitter 等提供；跨文件引用和类型级结果通常需要项目索引、编译器或 editor-lsp 提供的外部语义服务，必须由宿主标注结果来源与精度。

### 5.4 代码智能

- Completion、Completion Resolve；
- Hover；
- Signature Help；
- Semantic Tokens（由独立语义服务提供，呈现仍不属于本模块）；
- Code Actions / Quick Fix；
- Code Lens；
- Rename / Prepare Rename；
- Formatting / Range Formatting / On-Type Formatting；
- Linked Editing；
- Document Highlights；
- Diagnostics；
- Inlay Hints。

这些能力可以由编译器、本地索引或自定义 Provider 提供。LSP 实现可由 editor-lsp 独立提供，但 editor-language 不定义 LSP 协议模型、LSP Provider/Adapter 或专用路由契约；需要组合时由 editor-core/App 等上层宿主完成映射与调度。

### 5.5 工程级语言分析

- Import 解析与依赖提取；
- 声明/引用/调用/继承/实现关系；
- 模块、包、源码集和构建目标映射；
- 变更影响分析；
- 规则检查、复杂度和代码质量事实；
- 重构候选及其风险信息；
- 语言与构建系统的一致性检查。

需要区分“语法提取事实”“静态启发式结果”“索引解析结果”“编译器确认结果”，不可把低置信度猜测标记为确定语义。

## 6. Provider 扩展体系

### 6.1 Provider 分类

| Provider 类型 | 输入 | 输出示例 | 是否必须 ATS |
|---|---|---|---|
| Grammar/Parser Provider | 语言、Grammar 配置、文档快照 | 语法结构/错误节点 | 否 |
| ATS Structural Provider | 语法事实、ATS 规则集 | 匹配节点、结构事实、范围 | 是 |
| Regex/Text Provider | 有界文本窗口、规则 | 文本匹配、标记、简单结构 | 否 |
| Compiler Provider | 工程模型、源码、工具链 | 类型、诊断、符号和格式化 | 否 |
| 外部语义能力（由宿主提供） | 宿主映射后的能力请求/结果 | Completion、Hover、Definition 等 | 否；LSP 实现位于 editor-lsp |
| Index Provider | Workspace/文件版本 | 跨文件符号、引用和关系 | 否 |
| Rule Provider | 语言 Profile、源码事实 | 规则诊断、修复建议 | 否 |
| User Extension Provider | 受限输入和授权能力 | 自定义语言功能 | 否 |

### 6.2 Provider 契约要求

每个 Provider 至少声明：
- Provider ID、版本、语言匹配条件；
- 支持的 Capability ID；
- 输入类型、输出类型和坐标单位；
- 适用 Grammar/语言/工具链版本；
- 优先级、来源可信度、确定性和是否可并行；
- 资源预算、超时策略、取消支持；
- 是否支持增量输入、范围请求和多文件请求；
- 线程/Dispatcher 要求；
- 生命周期与 close 语义；
- 错误分类、诊断信息和可观测指标。

Provider 不得私自保留无限期文档快照或 Native 对象。对文档快照的引用必须遵循借用/租约生命周期；close 后不再接受新请求，正在执行的请求必须按约定完成或取消后再释放底层资源。

### 6.3 路由与组合

路由不应简单采用“最高 priority 永远胜出”。建议分为：
1. Capability 支持过滤；
2. Language/Profile/Grammar/工具链兼容性检查；
3. Provider 健康状态、可用性和资源预算检查；
4. 根据能力定义选择 SINGLE、FALLBACK、MERGE、AGGREGATE 或 BROADCAST 策略；
5. 对结果执行来源、版本、范围、预算和完整性校验；
6. 按稳定规则合并结果并保留 provenance。

示例：
- Folding：本模块内的 ATS/其他结构 Provider 可按配置选择单一来源或合并；若宿主另行接入 editor-lsp 的外部结果，合并逻辑必须留在宿主层，不得实现 LSP Provider。
- Completion：优先语义 Provider，超时/不可用时回退到本地词汇 Provider；结果需区分来源。
- Diagnostics：编译器和本地规则 Provider 可在本模块能力模型内描述；editor-lsp 的诊断结果由宿主跨模块聚合，并保留 source、severity、code 和版本。
- Outline：本地结构 Provider 可快速给出初始结果，语义 Provider 后续补充；不能让过期的慢结果覆盖新版本。

## 7. ATS 可复用的语言功能场景

ATS 不应被限定为高亮。其合理用途是“基于语法树的结构匹配与事实提取”。

| 场景 | ATS 可提取的事实 | 上层能力 |
|---|---|---|
| 代码折叠 | 函数/类/块/注释的起止节点 | Folding Provider |
| 结构导航 | 声明节点、父子关系、范围 | Outline / Structure Navigation |
| 内联提示候选 | 参数、调用、声明、注解位置 | Inline Hint Provider（实际提示内容可来自语义服务） |
| 代码内联重构候选 | 函数调用点、声明/表达式结构 | Refactoring Analyzer；不能仅凭 ATS 自动确认语义安全 |
| 符号提取 | 声明名、类型、修饰符、容器 | Document Symbol Provider |
| Import 分析 | import/export 节点和路径文本 | Import Analyzer / Project Index |
| 代码质量规则 | 禁止语法模式、危险 API 结构、复杂语法形态 | Rule Provider |
| 语法感知选择 | 参数、表达式、语句、块边界 | Text Object Provider |
| 嵌入语言 | 模板中的子语言范围与边界 | Embedded Language Router |
| 代码区域定位 | 函数、测试、注解、宏、声明区域 | Navigation / Test Discovery |

限制：
- ATS 结构匹配不能独立证明重载目标、符号绑定、动态分派、类型兼容或跨文件引用。
- 结构查询不能替代完整 Parser 的语法树生命周期管理。
- 复杂重构必须由语义 Provider 和事务执行层共同确认。
- ATS 查询执行、TSH 高亮 Capture 与颜色/主题映射不得混入 editor-language 核心。

## 8. 不使用 ATS 的语言扩展场景

必须从架构上支持不使用 ATS 的 Provider：
- 仅依赖外部语义服务的语言：由 editor-lsp 提供服务，宿主负责将结果呈现给编辑器；editor-language 不承载该服务的 Provider 实现。
- Compiler-backed 语言：使用 Kotlin/Java/C/C++/Rust 编译器或分析 API。
- Regex/Text DSL：轻量配置语言、日志格式、脚本片段和简单模板。
- Handwritten parser：特定 DSL 使用自定义 Parser，不需要 Tree-sitter。
- Generated metadata：协议文件、数据库 Schema、API 描述文件通过生成器元数据提供符号和导航。
- External index：由项目索引或构建系统返回跨文件关系。
- AI-assisted provider：可提供解释、建议或候选，但输出必须标记为非权威/建议性，不能覆盖确定性编译器或语言服务结果。
- 混合能力组合：宿主可组合 editor-language 的本地结构/编译器/索引/规则能力与 editor-lsp 的外部语义服务。

## 9. 主要应用场景

### 9.1 代码编辑器
打开文件后识别语言，加载 Profile，按需启用缩进、注释、括号、折叠、Outline、结构选择、补全和诊断等能力。即使语言服务器未安装或不可用，仍可使用本地 Provider 支持的功能。

### 9.2 Android IDE 工程
根据 Gradle/Android 项目模型识别 Kotlin、Java、XML、Manifest、Gradle Kotlin DSL、资源 XML、JSON、ProGuard/R8 规则等语言。将语言能力与 source set、classpath、SDK、依赖和生成源码信息关联，提供更准确的符号、导航和重构。

### 9.3 Native/C/C++ 工程
按 C/C++ 方言、编译参数、include path、宏定义和目标 ABI 选择 Provider。ATS 可提取声明和结构，Clang 或 editor-lsp 提供的外部语义服务可提供类型与跨文件语义；这些服务不由 editor-language 实现。不能只按扩展名推断编译环境。

### 9.4 脚本与终端工具
Shell、Python、Lua、JavaScript 等脚本支持结构折叠、命令/函数 Outline、语法诊断、参数提示和脚本导航。Shell 运行环境与编辑器语言分析分离。

### 9.5 配置与数据语言
JSON/YAML/TOML/XML/SQL/Markdown 等支持 Schema 验证、键/表/标题导航、折叠、格式化和规则诊断。Schema Provider 不要求 ATS。

### 9.6 DSL 与插件语言
插件可注册新的 LanguageDescriptor、Profile 和 Provider，扩展特定语法的 Outline/Folding/Completion/Diagnostics，而不修改编辑器核心。必须经过版本、权限、资源预算和来源校验。

### 9.7 混合语言文件
HTML + JavaScript + CSS、Markdown + fenced code、Kotlin string template、XML 中嵌入表达式等需要建立父子语言区间和版本映射。父语言与子语言 Provider 不能争用同一范围的结果，必须定义边界优先级和嵌套深度预算。

## 10. 与其他模块的关系

| 模块 | 依赖方向/协作内容 |
|---|---|
| `:editor-core:editor-api` | 使用统一文档、范围、版本、快照和功能契约；editor-language 不重新定义文档真相 |
| `:editor-core:document-engine` | 通过 editor-api 快照/事务边界消费文档；不直接操作 Piece Tree 内部结构 |
| `:editor-core:document-paging` | 通过有界文本窗口或快照租约访问大文档；不维护第二套分页缓存 |
| `:editor-core:editor-runtime` | 提供能力结果，运行时将用户动作转为命令；不在 Provider 内直接修改编辑器状态 |
| `:editor-core:editor-presentation` | 输出结构范围/语义事实；由呈现层转换为折叠、Decoration、Inline UI |
| `:editor-core:editor-tools` | Search/Diff 可消费语言识别、结构范围和符号 Provider |
| `:editor-core:editor-lsp` | 与 editor-language 无直接依赖；LSP 协议、客户端、Provider/Adapter、传输和服务器生命周期全部由 editor-lsp 独立实现，上层宿主负责跨模块组合 |
| `:editor-core:editor-core` | 宿主装配 LanguageRegistry、Profile、Provider 和用户配置，不直接实现语言解析 |
| Windbell TSH / Tree-sitter | 通过外部引擎和独立适配边界提供结构事实；TSH 高亮实现不进入本模块 |

依赖规则：
- editor-language 可依赖 editor-api 的稳定契约。
- 避免依赖 editor-core UI/Compose。
- 避免依赖 editor-presentation 的具体绘制实现。
- `editor-language` 不得依赖 `editor-lsp`，也不得定义面向 LSP 的 SPI/Adapter；上层宿主可同时依赖两者并负责能力映射，禁止循环依赖。
- Native 引擎依赖应通过独立实现适配，不把 JNI 绑定变成所有语言 Provider 的基础依赖。

## 11. 建议的包结构与文件地图

以下为目标包结构，不代表文件已经创建。优先按能力边界组织，不为每个小接口单独创建 Gradle 模块。

```text
editor-core/editor-language/
├── README.md
├── docs/
│   ├── editor-language.md
│   └── editor-language-comprehensive-design.md
└── src/
    ├── main/
    │   └── kotlin/com/zerostudio/idea/editor/language/
    │       ├── identity/
    │       │   ├── LanguageId.kt
    │       │   ├── LanguageDescriptor.kt
    │       │   ├── LanguageMatcher.kt
    │       │   └── LanguageDetectionResult.kt
    │       ├── profile/
    │       │   ├── LanguageProfile.kt
    │       │   ├── LanguageProfileRegistry.kt
    │       │   └── LanguageConfigurationSnapshot.kt
    │       ├── capability/
    │       │   ├── LanguageCapability.kt
    │       │   ├── CapabilityDescriptor.kt
    │       │   ├── CapabilityAvailability.kt
    │       │   └── CapabilityDependency.kt
    │       ├── provider/
    │       │   ├── LanguageFeatureProvider.kt
    │       │   ├── LanguageProviderDescriptor.kt
    │       │   ├── LanguageProviderRegistry.kt
    │       │   ├── LanguageCapabilityRouter.kt
    │       │   └── ProviderLifecycle.kt
    │       ├── feature/
    │       │   ├── symbol/
    │       │   ├── folding/
    │       │   ├── navigation/
    │       │   ├── delimiter/
    │       │   ├── textobject/
    │       │   ├── completion/
    │       │   ├── formatting/
    │       │   ├── diagnostics/
    │       │   ├── inline/
    │       │   └── refactoring/
    │       ├── result/
    │       │   ├── LanguageFeatureResult.kt
    │       │   ├── LanguageResultProvenance.kt
    │       │   ├── LanguageResultStatus.kt
    │       │   └── LanguageResultValidation.kt
    │       ├── embedded/
    │       │   ├── EmbeddedLanguageRegion.kt
    │       │   └── EmbeddedLanguageRouter.kt
    │       └── rules/
    │           ├── LanguageRule.kt
    │           └── LanguageRuleRegistry.kt
    └── test/
        └── kotlin/com/zerostudio/idea/editor/language/
            ├── identity/
            ├── profile/
            ├── capability/
            ├── provider/
            ├── feature/
            └── embedded/
```

实际实现时应先核对 editor-api 现有类型，复用已有 DocumentSymbolProvider、DocumentSymbolResolver、DocumentRange、DocumentVersion 等契约，禁止创建重复模型。当前已有的 `analysis/symbol/DocumentSymbolResolverImpl.kt` 属于现有 Provider 路由实现，应审计后保留/归位，而不是重写一套并行 Resolver。

## 12. 核心数据与执行约束

### 12.1 统一结果元数据

语言功能结果应包含：
- document identity 与 document revision；
- 请求范围及返回范围；
- LanguageId、Profile revision；
- Provider ID/version；
- Grammar/Compiler/Server 版本（适用时）；
- completeness：完整、部分、预算截断；
- confidence/evidence：确定性、编译器确认、结构事实、启发式、AI 建议；
- 状态、诊断、耗时和可取消信息。

范围必须使用 editor-api 统一坐标定义。若底层 Provider 使用 UTF-16、Code Point 或 Native byte offset，必须在适配层明确转换；不得把不同坐标直接混合。

### 12.2 大文档与增量处理

- 只请求可见范围、结构范围或有界窗口，按能力决定是否需要全文件扫描。
- 结果范围使用全局文档坐标，跨页结构不能被错误截断为多个独立文档。
- Provider 必须声明是否支持增量更新及其失效范围。
- 缓存键至少包含 DocumentId、document revision、LanguageId、Profile revision、Provider version 和 Grammar/toolchain version。
- 文档编辑后优先使受影响范围失效；无法可靠增量时退化为受控重建。
- 对超长行、深层嵌套、恶意规则和复杂 Regex 设置时间、节点、结果数及内存预算。
- 后台任务支持取消、去重、优先级和过期结果丢弃。
- UI 主线程不得执行 Parser、Compiler 或大型索引查询；LSP 请求调度由 editor-lsp 管理。

### 12.3 安全与稳定性

- 外部 Provider/插件不得获得不必要的文件、网络、进程或项目写权限。
- 对规则包、Grammar 元数据和 Provider 二进制执行来源/哈希/版本校验。
- 对 Regex 回溯风险、ATS 规则复杂度和查询资源耗尽设置限制。
- Native Provider 必须明确线程约束、句柄所有权、取消和释放时机。
- Server/Compiler 崩溃不应破坏文档缓冲区。
- Provider 输出必须做范围、版本、数量、深度和来源校验。
- 不可信 AI/外部结果只作为建议，不能直接执行重构或写入文件。

## 13. 配置、扩展与生态

### 内置语言包
随应用提供常见语言的 Descriptor、默认 Profile、能力声明和经过验证的 Provider 配置。

### 项目语言配置
允许项目声明语言版本、格式化规则、编译参数、Schema、忽略路径和嵌入语言规则。LSP 配置由 editor-lsp 管理；项目配置不得静默覆盖用户安全策略。

### 用户扩展
允许用户安装/启用语言 Profile、规则包、Provider 插件。扩展包需要 manifest、版本范围、依赖、权限声明、校验和、冲突处理、禁用/回滚策略。

### Profile 调试
提供可观测信息：最终识别的语言、匹配依据、Profile 来源、激活的 Provider、未激活原因、路由顺序、耗时、缓存命中和结果完整性。诊断界面属于宿主工具 UI，不属于语言模块核心。

## 14. 测试策略

### 单元测试
- LanguageId 归一化、别名和扩展名冲突；
- 语言识别优先级、shebang、MIME 和用户覆盖；
- Profile 合并、版本升级、配置冲突；
- Capability 依赖、缺失和降级状态；
- Provider 注册/注销、优先级、确定性路由和生命周期；
- SINGLE/FALLBACK/MERGE/AGGREGATE 策略；
- 过期版本、跨文档结果、越界范围和超预算结果拒绝；
- Provider 异常、超时、取消和 close 与 in-flight 竞争；
- 嵌入语言范围嵌套、重叠和边界转换。

### 功能集成测试
- ATS 结构 Provider 提供 Folding/Outline/Text Object，不调用高亮管线；
- 无 ATS 的语言仍可由编译器、索引或 editor-lsp 外部语义服务提供语义功能，宿主负责跨模块接线；
- 编译器 Provider 与 editor-lsp 外部语义结果由宿主组合时的冲突处理；
- Regex/Text Provider 在大文档窗口下受预算约束；
- 文档编辑期间旧结果不得覆盖新版本；
- Grammar/Profile 更新后缓存正确失效；
- 混合语言文件正确路由父/子语言 Provider。

### 大文档与性能测试
- 100 MiB 文档、数百万行、超长行；
- 结构稀疏/密集、深层嵌套、恶意查询；
- 首次构建、增量更新、滚动可见区请求；
- JVM Heap、Native Heap、PSS、缓存占用；
- 输入延迟、滚动帧时间、Provider 队列等待和取消响应；
- 结果范围正确性与完整性，不允许通过丢弃数据伪造性能提升。

### 设备验收
Android 设备上验证生命周期切换、后台/前台、低内存、进程回收、Native Provider 崩溃恢复和语言服务不可用降级。源码存在或 JVM 测试通过不能代替设备验收。

## 15. 分阶段实施计划

| 阶段 | 目标 | 交付 |
|---|---|---|
| P0 — Source Audit | 审计 editor-api、当前 Resolver、旧 editor/ide-language、ATS/TSH、editor-lsp 和 Grammar-Kit 配置 | 现有 API 复用清单、冲突清单、迁移表 |
| P1 — Language Identity | 建立 LanguageId、Descriptor、Matcher、DetectionResult | 语言识别与元数据注册 |
| P2 — Profile & Capability | 建立 Profile、Capability、配置合并和可用性模型 | 可解释的语言能力快照 |
| P3 — Provider SPI | 建立 Provider Descriptor、Registry、Lifecycle、Router 和结果校验 | 可替换、可组合的能力路由 |
| P4 — Local Structural Features | 接入符号、Folding、Delimiter、Text Object、结构导航 Provider | 不依赖 LSP 的本地代码结构能力 |
| P5 — ATS Structural Adapter | 审计 TSH/ATS API，仅接入结构事实提取；不迁移高亮实现 | ATS 驱动的折叠/符号/结构 Provider |
| P6 — Non-ATS Providers | 增加 Regex/Text、Compiler、Metadata、Custom DSL Provider | 多技术路线能力组合 |
| P7 — Host Semantic Integration | 在 editor-core/App 宿主层组合 editor-language 通用能力模型与 editor-lsp 的独立实现 | Completion/Hover/Definition/References/Diagnostics 等跨模块功能接线；不向 editor-language 添加 LSP 代码 |
| P8 — Embedded Language | 父子语言 Profile、范围映射和嵌套 Provider 路由 | HTML/JS/CSS/Markdown 等混合语言 |
| P9 — Project Language Intelligence | 对接 Workspace、构建模型、符号索引和依赖关系 | 跨文件/跨模块语言能力 |
| P10 — Extension Ecosystem | Profile 包、规则包、Provider 安全和调试诊断 | 可维护的语言扩展生态 |
| P11 — Quality Gate | 设备、稳定性、大文档和性能验收 | 可发布的语言能力平台 |

阶段依赖必须遵循：稳定文档契约 → 语言身份/Profile → 通用 Provider SPI → 本地结构能力 → ATS/非 ATS 实现 → 编译器/索引语义 → 工程级分析。LSP 实现由 editor-lsp 独立开发；跨模块接线属于 editor-core/App 宿主工作，不作为 editor-language 内部阶段。可以并行审计，但不应在基础契约未稳定时批量创建无实现的接口文件。

## 16. 当前基线与缺口

本分支当前已知模块配置：
- Android Library；
- namespace：`com.zerostudio.idea.editorcore.editor.language`；
- 对外 API 依赖：`:editor-core:editor-api`；
- 实现依赖：`:editor-core:document-engine`；
- Kotlin Coroutines Android；
- Grammar-Kit convention plugin 已应用。

当前可确认的实现基线来自既有仓库审计：`DocumentSymbolResolverImpl` 是现有符号 Provider 路由实现，具有 Provider 选择、结果版本/范围/预算校验和关闭期间 in-flight 请求处理等职责。它不代表完整 Language Registry、Profile、Capability Router 或 ATS Provider 已实现。

需要注意：
- Grammar-Kit 插件已配置不代表 Grammar 输入文件或语言 Grammar 已存在。
- 模块目录/包名存在不代表功能已接线。
- ATS/TSH 外部项目存在不代表 ZeroStudio 已集成。
- editor-lsp 已有基础代码不代表 editor-language 内部存在 LSP Provider；LSP 能力与通用语言能力的组合必须在 editor-core/App 宿主层完成。
- 当前文档只定义目标架构和验收，不将 SOURCE、WIRED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF 状态混为一谈。

## 17. 完成定义

某项语言能力只有满足以下条件才可标记完成：
1. 有稳定契约和清晰的坐标/版本语义；
2. 至少一个真实 Provider 实现；
3. 已通过注册、路由和宿主调用链；
4. 正确处理取消、超时、错误、版本过期和资源释放；
5. 有正向、负向、边界、并发和回归测试；
6. 大文档能力有界且结果完整性可验证；
7. 需要 Native/Android 行为的功能通过相应设备验证；
8. 有性能基线、降级策略和维护文档（适用时）。

**禁止以“接口已定义”“ATS 能匹配语法树”“LSP 模块存在”作为折叠、内联、重构或语义功能完成的证据。**

## 18. 最终边界总结

`editor-language` 是“编程语言能力的统一定义、扩展和调度平台”，不是某个语法引擎。

- 它知道文件属于什么语言；
- 它知道该语言有哪些能力；
- 它知道每项能力有哪些 Provider 可用；
- 它能按语言、Profile、版本和能力选择/组合 Provider；
- 它统一校验结果并把结构/语义事实交给编辑器和其他模块；
- 它允许 ATS，也允许不使用 ATS 的实现；
- 它不实现 TSH 高亮引擎，不绘制文本，不管理文档存储，也不包含或依赖任何 LSP 协议/客户端/服务器/Provider/Adapter 源码；LSP 相关实现全部归 editor-lsp；
- 它为代码编辑器、IDE 工程分析、DSL、脚本、配置语言和未来扩展应用提供语言能力基础。
