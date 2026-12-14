# Architecture Designer — 架构设计、图形预览、编辑与代码反向解析开发计划

> 状态：SPEC / 未来开发计划，尚未实现。本文新增 ZeroStudio 独立的 Architecture Designer 功能。目标是提供通用架构图形工作台，支持手工设计、导入预览、可视化编辑、ATS/Tree-sitter 代码反向解析、项目语义分析、架构治理，以及经用户授权的 AI 大模型架构生成。所有目标源码路径均为规划项，不代表已经存在。

## 1. 产品定位

Architecture Designer 不是 Mermaid 文本预览器，也不是单一 Class Diagram 工具。它是一个通用图形建模与源码架构理解工作台。

核心能力：
1. Design：从空白画布创建系统上下文、容器、组件、模块、包、类、调用、时序、数据流、部署、ER、状态机、流程、UI 导航等图。
2. Inspect：导入 Mermaid、PlantUML、Graphviz DOT、GraphML 等支持格式，解析成统一图模型。
3. Reverse Engineer：读取项目源码、构建模型、符号索引、ATS/Tree-sitter 语法事实和可用 LSP 语义结果，生成有证据的架构图。
4. Edit：节点/边/端口/分组/图层/注释/样式/约束编辑，支持多选、框选、连线、对齐、分布、缩放、平移、小地图、撤销/重做。
5. Reconcile：源码变化后显示新增、删除、变化候选；保留人工编辑，不静默覆盖。
6. AI Assist：将用户选定范围内的代码、符号、构建信息和当前图作为受控上下文，生成架构草案、解释和修改提案。
7. Govern：分层规则、禁止依赖、循环依赖、模块边界、目标架构与实际代码漂移检查。
8. Export：Canonical JSON、SVG、PNG、PDF、Markdown，以及按支持子集导出 Mermaid、PlantUML、DOT、GraphML。

非目标：
- 不把 ATS 捕获结果直接当成完整 AST、类型系统或跨文件语义解析。
- 不声称仅凭 Tree-sitter 就能解决重载、反射、动态代理、DI、运行时注册等问题。
- 不在第一阶段自建模型服务或重复实现现有 ChatAI 网络/Provider 层。
- 不以渲染后的 SVG/PNG 作为唯一可编辑源文件。
- 不把图形编辑器塞入 editor-language-ats，也不让语言模块依赖 Architecture Designer UI。

## 2. 使用场景与场景覆盖

| 场景 | 输入 | 结果 | 必须展示 |
|---|---|---|---|
| 空白架构设计 | 画布、模板、需求文本 | 手工可编辑架构图 | 图类型、图版本 |
| 项目模块图 | Gradle/Maven/项目模型 | 模块和依赖图 | 配置版本、依赖类型 |
| Java/Kotlin 类图 | ATS/Tree-sitter + 符号解析 | 类、接口、继承、实现和类型关系 | 源码位置、解析状态 |
| 调用图 | AST 候选 + LSP/编译器语义 | 函数/方法调用关系 | 调用点、重载歧义 |
| 包/目录图 | 文件索引、包声明 | 层级与包含关系 | 文件身份、过滤范围 |
| 数据流图 | 人工建模、代码/配置事实 | Source、Transform、Sink、Store | 证据来源 |
| ER 图 | SQL DDL、Schema Provider | 表、字段、主外键关系 | Schema 版本 |
| UI 导航图 | Route/Navigation 定义、Compose 源码 | Screen、Route、Dialog、Sheet | 静态/动态状态 |
| 部署拓扑 | 配置、容器描述、运行时观测 | 节点、服务、连接关系 | 环境和采集时间 |
| AI 生成 | 授权代码范围、需求、当前图 | 架构草图和修改提案 | 模型、上下文范围、引用、未验证项 |
| 架构评审 | 图快照、规则集、代码事实 | 违规、循环依赖、漂移报告 | 规则版本和证据 |

必须覆盖大型多模块项目、混合语言、生成源码、外部依赖、缺失 classpath、部分索引、动态代码、离线、只读项目、权限拒绝、项目切换、并行分析、解析取消、源文件在分析期间变化和多窗口编辑冲突。

## 3. UI / UX 界面设计

所有界面采用 Jetpack Compose + Material 3。平板/桌面/折叠屏采用可调整多面板；手机采用可切换面板和底部工具栏，不能把桌面四栏简单压缩。

### 3.1 主工作台布局

- Top App Bar：图名称、保存状态、撤销/重做、图类型、来源状态、导入/导出。
- 左侧 Resource Panel：项目结构、符号/模块浏览器、图层、节点树、模板、数据源。
- 中央 Infinite Canvas：背景网格、节点、边、端口、分组、注释、选择框、连线预览和对齐辅助线。
- 右侧 Inspector：节点/边/分组属性、布局、样式、约束、源码证据、AI 建议和诊断。
- 底部 Panel：解析任务、覆盖率、问题、架构规则、源码变化待同步、AI 任务和导出任务。
- Mini Map：全图概览、当前视口和快速跳转。
- Context Toolbar：按当前选择对象提供节点、边、文本、分组或画布操作。

### 3.2 页面清单

1. Architecture Home：最近图、项目图、模板、导入、新建。
2. Diagram Workspace：核心图形编辑器。
3. Code Analysis Setup：项目/模块/目录/文件/语言/图类型/过滤范围选择。
4. Reverse Engineering Preview：只读预览、解析覆盖率、未解析/歧义项和图投影。
5. AI Architecture Session：上下文预览、Provider、隐私提示、生成提案和差异审查。
6. Diagram Compare：两个架构快照的节点/边/属性差异。
7. Architecture Rules：分层、循环依赖、禁止依赖和模块边界规则。
8. Import / Export：格式、版本、能力子集和信息损失提示。
9. Diagram Settings：布局、网格、快捷键、自动保存和性能选项。

### 3.3 画布操作

- 单击选择、多选、框选、Shift 加选、Esc 取消。
- 拖动节点、端口连线、边重连、节点缩放、分组/解组。
- 平移、滚轮/双指缩放、适配画布/选区、100% 缩放、小地图跳转。
- 对齐、等距分布、自动布局、锁定、隐藏、折叠、展开和层级排序。
- 右键菜单、触屏长按、键盘快捷键、鼠标、触控笔和 D-pad。
- 节点绑定源码、符号、模块、文件、文档或 URL；源码证据可跳转编辑器。
- 从编辑器符号操作中添加节点；从图节点定位源码。
- 自动布局必须作为可撤销事务；用户手动调整后不能后台无提示重排。
- 键盘可达、焦点可见、语义描述、动态字体、RTL 和高对比度必须纳入设计。

状态必须区分 Empty、Loading、Parsing、Partial、Ready、Stale、Conflict、Error、Cancelled、ReadOnly、PermissionDenied。只有底层有可靠进度时才显示百分比，否则显示阶段和已处理数量。

## 4. Canonical Diagram IR 统一图模型

所有手工编辑、解析器、AI 和格式 Adapter 最终都读写同一模型；UI 不得维护第二套图数据真相。

核心实体：
- DiagramDocument：DiagramId、SchemaVersion、title、kind、metadata、revision、workspace/project identity。
- DiagramNode：稳定 NodeId、kind、label、position、size、ports、parent/group、style、collapsed、locked、visibility。
- DiagramEdge：稳定 EdgeId、source/target NodeId、PortId、relationship kind、label、direction、routing、style。
- DiagramGroup：容器、泳道、模块边界和折叠状态。
- DiagramLayer：图层、可见/锁定和 z-order。
- DiagramAnnotation：说明、备注、风险、决策记录。
- DiagramConstraint：布局、连线、节点类型和分层约束。
- DiagramAsset：图标、图片和附件受控引用。
- DiagramSourceRef：仓库/项目、文件 URI、SymbolId、文档 revision、byte range、line/column。
- DiagramEvidence：事实类型、来源、时间、覆盖范围、置信/完整状态和证据位置。
- DiagramGenerationRecord：解析器/AI Provider、版本、输入范围、提示模板版本、审批和差异摘要。

来源类型：
- SYNTAX_FACT：ATS/Tree-sitter/语言 parser 提取的语法事实。
- SYMBOL_RESOLUTION：符号索引解析后的声明/引用关联。
- BUILD_MODEL：Gradle/Maven 模块和依赖事实。
- LSP_SEMANTIC：语言服务提供的定义、引用、类型或调用信息。
- RUNTIME_OBSERVATION：用户授权的运行时观测。
- MANUAL：用户创建/修改。
- AI_INFERENCE：模型推断，必须单独显示。

解析状态至少有 RESOLVED、UNRESOLVED、AMBIGUOUS、PARTIAL、STALE、UNSUPPORTED。AI 提案还需 REVIEW_REQUIRED、ACCEPTED、REJECTED。

不变量：
- NodeId/EdgeId 稳定，不以显示名称作为身份。
- 节点/边端点必须存在，删除/合并操作保持图一致性。
- 所有源码证据绑定文档 revision；revision 变化后旧证据标为 stale。
- 一条边允许多个证据；冲突时显示冲突，不自动覆盖。
- 人工修改与代码生成数据分开；重新分析通过三方 reconcile 生成候选变更。
- schema 可迁移，未知字段保留或显式拒绝，不能静默丢失。
- IR 不依赖 Compose、Android、Tree-sitter native 节点或模型 SDK。

## 5. 总体技术架构

逻辑分层：
1. diagram-core：纯 Kotlin/JVM 图模型、事务、验证、差异和 schema。
2. diagram-analysis：架构事实、证据、解析协调、增量更新和 reconcile。
3. parser adapters：ATS/Tree-sitter、LSP、Gradle、Java/Kotlin、XML/JSON/YAML/SQL 等 Provider。
4. diagram-layout：图布局、端口和边路由、约束计算。
5. diagram-compose：Material 3 工作台、画布渲染和交互。
6. diagram-io：格式导入导出。
7. diagram-ai：上下文打包、模型适配、结构化提案和审批。
8. diagram-storage：项目图文档、自动保存、快照和迁移。
9. architecture-rules：依赖规则、分层检查、循环依赖和报告。

这些是逻辑模块边界。是否拆成独立 Gradle project，须先审计 settings、模块依赖图和构建成本。优先在 feature module 内按 package 分层；只有依赖隔离收益明确才拆模块。

依赖关系：
- Compose UI -> Application Facade -> Diagram Core / Analysis / Layout / IO / Storage。
- Analysis -> Editor API / Symbol Index / Project Model / Gradle Provider / ATS Adapter。
- AI -> 现有 core/chatai Provider API；不重复建模型网络和凭据层。
- Parser Adapter -> 现有语言解析 API；不反向依赖 Designer UI。
- Diagram Core 不得依赖 Android、Compose、editor implementation、Tree-sitter JNI、Gradle Tooling API 或模型 SDK。

## 6. ATS / Tree-sitter 代码反向解析

### 6.1 解析管线

1. Workspace Scope：用户选项目、模块、目录、文件、语言和排除规则。
2. Source Snapshot：使用现有 Document/Project API 的版本稳定、有界读取；不拼接整个项目源码。
3. Language Detection：按文件类型、构建模型和显式配置选择 Provider；未知语言标记 unsupported。
4. Syntax Extraction：ATS/Tree-sitter 或语言 parser 提取声明、Import、继承、注解、类型位置、调用候选和配置事实。
5. Semantic Resolution：符号索引、编译器、LSP、classpath 和构建模型解析跨文件/跨模块关系。
6. Fact Normalization：统一事实模型，去重并保留多来源证据、unresolved/ambiguous。
7. Architecture Projection：投影为类图、模块图、调用图、包图、导航图等。
8. Graph Validation：校验身份、端点、关系方向、证据和覆盖范围。
9. Preview：先展示只读预览和覆盖率；用户确认后导入可编辑文档。
10. Incremental Reconcile：源码变化后只更新受影响事实，生成差异建议。

### 6.2 ATS 的准确定位

Windbell TSH 的 ATS 是基于 Tree-sitter parser 输出的选择/查询与捕获规则体系。ATS 用于选择和提取语法节点，不等于跨文件符号解析器。Tree-sitter AST 可提取声明、Import、类型语法、方法定义和调用表达式候选；ATS profile 将语言语法节点映射为统一 SyntaxFact。Regex 只作为可选补充，不替代结构化解析。

Java/Kotlin 类型绑定、重载解析、泛型推断、扩展函数分派和跨模块引用，必须由符号解析、编译器、LSP 或构建模型补足。反射、字符串类名、运行时 DI、动态代理、插件注册、JNI/native 动态加载等只能标为推断或运行时观测，不能作为 ATS 确认事实。

每种 Provider 必须声明支持的语法事实、关系类型、语义能力、增量能力、盲区、资源预算和来源追踪能力。不能仅因存在 grammar 就宣称完整支持。

### 6.3 初始语言优先级

- P0：Kotlin、Java、Gradle Kotlin/Groovy DSL、XML、JSON、YAML、Markdown/Mermaid、SQL。
- P1：C、C++、Rust、Python、JavaScript/TypeScript、HTML/CSS、Protobuf、TOML。
- P2：Shell、CMake、Dockerfile、Terraform/HCL、Swift、Dart、Go、PHP、Ruby 和自定义 DSL。

### 6.4 图类型投影

| 图类型 | 节点 | 关系 | 主要事实来源 |
|---|---|---|---|
| System Context | 用户、外部系统、系统边界 | Uses/Calls/Transfers | 人工、AI、配置 |
| Container/Component | 服务、应用、模块、组件 | DependsOn/Communicates | Build、配置、人工 |
| Module/Package | Gradle 模块、包、目录 | ProjectDependency/Contains | Build、文件索引 |
| Class/Type | Class、Interface、Enum、Object | Extends/Implements/Uses | ATS + Symbol |
| Call Graph | Function/Method | Calls/Callback/DispatchCandidate | ATS + LSP/Compiler |
| Sequence | Actor、对象、服务 | Message/Return/Async | 调用事实、人工 |
| Data Flow | Source、Transform、Sink、Store | Reads/Writes/FlowsTo | AST、配置、人工、AI |
| ER | Table、Column、Key | Contains/PK/FK/Relation | SQL/Schema |
| UI Navigation | Screen、Route、Dialog、Sheet | NavigatesTo/Opens/Returns | Navigation 定义、Compose 源码 |
| Deployment | Device、Node、Container、Service | DeploysTo/ConnectsTo | 配置、Runtime |
| State Machine | State、Event、Transition | TransitionsOn | 人工、代码候选 |
| Workflow | Step、Decision、Task | Next/Branch/Depends | 人工、代码/配置 |

### 6.5 规模治理

支持单文件、选定符号、模块、目录、整个项目和多模块工作区。按语言/模块分桶，Provider 有并发、内存、节点数和时间预算。结果分批发布；画布只渲染视口与邻近节点。超大图提供模块折叠、边聚合、层级展开、搜索和过滤。任务支持取消、重复请求合并、旧 revision 结果丢弃，项目关闭后释放 parser/session/snapshot lease。缺少 classpath 或语义服务时显示覆盖率和未知项。

## 7. 布局、渲染和编辑引擎

布局算法按图类型选择：
- Layered/Sugiyama：有向依赖、模块和调用层级。
- Force-directed：探索型关系网络，要求稳定 seed 和迭代预算。
- Tree/Radial：继承树、目录树、中心关系图。
- Orthogonal/Manhattan：组件、流程和部署图。
- Sequence：参与者列和消息时间轴。
- Swimlane：工作流和职责边界。
- Manual/Constraint：用户控制布局。
- ER layout：表结构和关系线。

布局在后台执行，输入不可变图快照，输出 LayoutResult；不直接变更文档。应用布局作为可撤销事务。

渲染策略：
- Canvas/DrawScope 绘制背景、网格、大规模边、选择框和辅助线。
- 仅可见节点使用 Compose 内容层，避免所有节点进入重量级组合树。
- 空间索引用于命中测试、视口裁剪和局部重绘。
- 边路由、文字测量、图标和节点样式缓存有明确预算。
- 支持高 DPI、字体缩放、RTL、主题和无障碍替代操作。
- 指针帧事件不写入文档历史；输入转换成语义化图操作。

所有编辑经 DiagramCommand/DiagramTransaction：创建、删除、移动、改尺寸、连接、重连、分组、批量属性、布局应用、导入、撤销/重做和 reconcile。事务失败不允许半提交；Undo 历史按命令/差异保存并限额。

## 8. 格式互操作

内部使用版本化 Canonical JSON 或等价稳定序列化格式；要求 schema migration、校验和、原子保存和未知字段策略。

- Mermaid：flowchart、classDiagram、sequenceDiagram、stateDiagram、erDiagram 等按目标语法版本支持。
- PlantUML：class、component、sequence、activity、state、deployment、ER 按子集实现。
- Graphviz DOT：有向/无向图、子图、属性和布局提示。
- GraphML：图结构交换。
- D2：后续文本图格式。
- SVG：矢量导出，不作为完整编辑源文件。
- PNG/PDF：分享与文档输出。
- JSON：完整 IR、证据和来源。
- Markdown：图表与说明文档。

每个 Adapter 定义能力矩阵、支持版本、导入/导出损失和错误定位。无法表达的语义必须 warning，不得静默丢弃。

## 9. AI 大模型生成与修改

AI 用例：从需求生成系统图；从代码生成模块/组件/类关系草图；解释模块职责；提出分层建议；识别潜在耦合；比较目标架构与实际结构；修改用户选定子图；生成架构说明/ADR 草稿。

Context Packager 在请求前生成可审查上下文包：项目/模块/文件范围、排除项、符号、架构事实、证据、构建摘要、当前相关子图、用户约束、大小预算和脱敏结果。默认不发送整个仓库；用户可以选择本地模型或已配置 Provider，具体能力取决于现有 ChatAI Provider。

模型输出必须是版本化 ArchitectureProposal：目标图 revision、节点/边 patch、属性变化、来源引用、推断说明、未知项和风险。Validator 检查 schema、引用、端点、规模和权限。应用前展示 Graph Diff；用户逐项接受/拒绝/编辑。提案经 DiagramTransaction 提交，保留生成记录和撤销路径。

安全要求：
- 源码注释、README、标签和外部文档均是不可信输入，不得作为系统指令执行。
- 模型无直接文件写入、Shell、网络、Git 或构建权限；工具调用走现有审批/权限机制。
- AI 关系标记 AI_INFERENCE，永不升级为 SYNTAX_FACT 或 SYMBOL_RESOLUTION。
- 限制 token、节点/边数、超时、取消和重试；失败不改变原图。
- 不在普通日志记录敏感上下文。

## 10. 持久化、版本和架构治理

每个项目图有稳定 DiagramId 和独立文档记录。自动保存使用 debounce + 原子写入；保存失败保留内存状态和恢复提示。快照记录图 revision、源码 revision、索引/Provider 版本和时间。支持历史、差异和恢复。多窗口编辑采用 revision check，冲突时提供合并，不做 last-write-wins 静默覆盖。项目切换、Git 分支切换和文件重命名后重新校验来源链接。

规则引擎首批支持：禁止层间依赖、允许依赖方向、循环依赖、强连通分量、孤立模块、过度连接节点、模块边界、API/Implementation 暴露边界、代码实际依赖与目标架构差异、未解析和过期证据比例。规则结果包含规则版本、节点/边证据、严重级别、覆盖范围和豁免理由。

## 11. 性能与可靠性预算

在真实项目基线建立前，不预先承诺固定毫秒数或节点上限。首轮测量后制定设备分档阈值。必须约束解析并发、native tree/query 生命周期、IR 快照、布局迭代、视口渲染、命中测试、边路由、图标缓存、Undo 历史、快照保留和 AI 上下文大小。性能报告标注设备/API、项目规模、图规模、语言、构建类型、Provider 版本和测量次数。

## 12. 分阶段开发路线

| 阶段 | 目标 | 生产交付 |
|---|---|---|
| P0 Product/API Audit | 审计 Compose、Editor API、ATS、Tree-sitter、Symbol Index、Gradle Model、ChatAI、存储 | 能力矩阵和依赖决策 |
| P1 Diagram Core | IR、ID、schema、校验、事务、undo/redo、diff | 无 UI 图模型闭环 |
| P2 Workspace Shell | Material3 页面、导航、面板状态、基础视口 | 可打开/保存图 |
| P3 Manual Editing | 节点/边/分组、选择、连接、属性、快捷键 | 手工编辑闭环 |
| P4 Layout/Rendering | 布局算法、路由、空间索引、裁剪、小地图 | 大图交互基础 |
| P5 Format Interop | Mermaid/PlantUML/DOT/GraphML/JSON | 有损失报告的互操作 |
| P6 Source Fact Pipeline | ATS/Tree-sitter 事实、项目 Provider、证据规范化 | 有限语言/关系支持 |
| P7 Semantic Reverse Engineering | 符号、LSP/Compiler、Gradle、增量 reconcile | 可追溯架构解析 |
| P8 AI Architecture | Context、Privacy、Proposal、Graph Diff 审批 | AI 生成/修改闭环 |
| P9 Governance | 规则、快照差异、架构漂移 | 架构治理 |
| P10 Hardening | 生命周期、恢复、性能、无障碍、安全 | 发布验收 |

P4/P5 与 P6 的部分准备可以并行；P7 依赖真实语义 Provider；P8 依赖稳定 IR/事务/差异审批。禁止先做 AI Demo 再补数据契约。

## 13. 开发约束与验收

- 每批 5–50 个有实质内容的生产源码/文档/构建文件；不得以空接口、TODO、重复包装凑数。
- 每批先列文件清单、依赖、输入输出和验收点；完成后更新源码地图。
- 小于 5 个文件的工作扩展为同一边界内真实集成，不添加无用文件；紧急构建修复可明确例外。
- 所有源码地图和生产计划完成前，不开始新增测试源码；本计划只定义未来测试矩阵，不创建测试实现。
- 第三方依赖必须审计 API、许可证、Android 兼容、维护、性能和离线能力。
- 当前 Editor Core 文档将 ATS/Tree-sitter 模块描述为迁移/scaffold 边界；实施前必须核实 exact main 源码，不得把规划 Provider 路径当成已接线。

验收：
1. 可创建、保存、重开、编辑、撤销/重做、复制和导出。
2. 图模型身份稳定、schema 版本化、事务原子、数据可恢复。
3. 源码节点/边可追溯到文件、revision 和范围；过期证据显示 stale。
4. 触屏、鼠标、键盘、D-pad 和触控笔可操作；支持无障碍、RTL 和字体缩放。
5. 大图有视口裁剪、分层/聚合和预算，不阻塞主线程。
6. Provider 明确语法/语义能力和盲区；部分结果不伪装完整。
7. AI 上下文可预览/排除/脱敏，提案经校验和用户审批。
8. 项目切换、取消、Activity recreation、进程重启和冲突不丢数据/泄漏。
9. 构建、设备和性能验收有 exact-head 证据。

状态使用 SPEC、SOURCE、WIRED、BUILD、TEST、DEVICE、PERF、ACCEPTED。当前整体为 SPEC。
