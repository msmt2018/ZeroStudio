# Architecture Designer — 全面源码文件地图

> 状态：目标源码地图（SPEC / NEW），不是当前仓库文件清单。对应 ARCHITECTURE_DESIGNER_PLAN.md。所有目标路径必须先通过 main Git Tree、Gradle project graph 和 API 审计；禁止创建空壳或重复 API。

## 1. 模块归属

推荐先建立单一 feature 边界：候选 :core:architecture-designer。内部以 package 分层：model、transaction、application、analysis、parser、layout、compose、io、storage、ai、rules。

若纯 Kotlin/JVM Core 与 Android/Compose 之间确实存在依赖隔离收益，可后续拆为候选 :core:architecture:core、:core:architecture:compose、:core:architecture:integration。是否拆分必须依据实际依赖图和构建成本，不提前加入空模块。

依赖方向：
- Compose -> Application Facade -> Diagram Core / Analysis / Layout / IO / Storage。
- Analysis -> Editor API / Symbol Index / Project Model / Gradle Provider / ATS Adapter。
- AI -> 现有 core/chatai Provider API，不重复建立模型网络和凭据层。
- Parser Adapter -> 现有语言解析 API；不反向依赖 Designer UI。
- Diagram Core 不依赖 Android、Compose、editor implementation、Tree-sitter JNI、Gradle Tooling API 或模型 SDK。

包根建议：com.zerostudio.idea.architecture。

## 2. Canonical Model

| 目标文件 | 状态 | 职责 |
|---|---|---|
| model/DiagramIdentity.kt | NEW | Diagram/Node/Edge/Group/Layer/Port ID 与 revision |
| model/DiagramDocument.kt | NEW | 版本化图文档与不可变快照 |
| model/DiagramKind.kt | NEW | System/Component/Class/Module/Call/Sequence/ER/State/Flow/Deployment |
| model/DiagramNode.kt | NEW | 节点类型、标签、位置、尺寸、端口、父组、样式 |
| model/DiagramEdge.kt | NEW | 端点、关系类型、方向、标签、路由和样式 |
| model/DiagramGroup.kt | NEW | 容器、泳道、模块边界和折叠状态 |
| model/DiagramLayer.kt | NEW | 图层、z-order、可见/锁定 |
| model/DiagramAnnotation.kt | NEW | 备注、风险、决策和说明 |
| model/DiagramConstraint.kt | NEW | 布局/连接/层级约束 |
| model/DiagramPort.kt | NEW | 节点连接端口 |
| model/DiagramStyle.kt | NEW | 不耦合 Compose Color 的样式模型 |
| model/DiagramSourceRef.kt | NEW | 项目、文件、SymbolId、revision、byte range、行列 |
| model/DiagramEvidence.kt | NEW | 来源、事实类型、置信/完整状态和证据 |
| model/DiagramGenerationRecord.kt | NEW | Parser/AI Provider、版本、输入范围和审批 |
| model/DiagramSnapshot.kt | NEW | 不可变版本快照 |
| model/DiagramSchemaVersion.kt | NEW | schema 版本和迁移策略 |

## 3. Transaction / Diff

| 目标文件 | 状态 | 职责 |
|---|---|---|
| transaction/DiagramCommand.kt | NEW | 创建/删除/移动/连接/分组/属性等命令 |
| transaction/DiagramTransaction.kt | NEW | 原子应用命令和 revision 检查 |
| transaction/DiagramCommandHandler.kt | NEW | 命令验证与执行 |
| transaction/DiagramUndoManager.kt | NEW | 有界 undo/redo |
| transaction/DiagramPatch.kt | NEW | 节点/边/属性 patch |
| transaction/DiagramDiffEngine.kt | NEW | 稳定身份差异 |
| transaction/DiagramMergeEngine.kt | NEW | 人工/代码/AI 三方合并 |
| transaction/DiagramInvariantValidator.kt | NEW | 身份、端点、父子、层级和证据校验 |

## 4. Application / Lifecycle

| 目标文件 | 状态 | 职责 |
|---|---|---|
| application/ArchitectureDesignerFacade.kt | NEW | UI 用例入口 |
| application/DiagramSession.kt | NEW | 单图会话、revision、dirty 和 close |
| application/DiagramSessionRegistry.kt | NEW | 多图/多项目会话隔离 |
| application/DiagramWorkspaceState.kt | NEW | 面板、选择、视口、工具和过滤状态 |
| application/DiagramCommandDispatcher.kt | NEW | 用户操作统一进入事务 |
| application/DiagramTaskCoordinator.kt | NEW | 解析/布局/导入/AI 任务取消、合并和进度 |
| application/DiagramOpenCoordinator.kt | NEW | 创建、打开、恢复、关闭 |
| application/DiagramAutosaveCoordinator.kt | NEW | debounce、原子保存和失败恢复 |
| application/DiagramNavigationBridge.kt | NEW | 编辑器源码/项目/符号导航桥接 |

## 5. Analysis / Fact Pipeline

| 目标文件 | 状态 | 职责 |
|---|---|---|
| analysis/ArchitectureFact.kt | NEW | 语法/语义/构建/运行时事实统一模型 |
| analysis/ArchitectureFactKind.kt | NEW | Declaration/Import/Extends/Calls/DependsOn/Route |
| analysis/ArchitectureFactBatch.kt | NEW | 分批输出、覆盖范围和完成状态 |
| analysis/ArchitectureFactProvider.kt | NEW | Provider contract |
| analysis/ArchitectureAnalysisRequest.kt | NEW | 项目范围、语言、图类型、budget、revision |
| analysis/ArchitectureAnalysisResult.kt | NEW | 投影、诊断、覆盖率和部分状态 |
| analysis/ArchitectureAnalysisCoordinator.kt | NEW | Provider 调度、取消和 stale fencing |
| analysis/ArchitectureProjection.kt | NEW | 事实到 DiagramKind 投影 |
| analysis/ArchitectureEvidenceIndex.kt | NEW | 节点/边多来源证据索引 |
| analysis/ArchitectureIncrementalPlanner.kt | NEW | 文件/符号/构建变化影响范围 |
| analysis/ArchitectureReconcileEngine.kt | NEW | 当前图与新解析结果三方协调 |
| analysis/ArchitectureCoverage.kt | NEW | 已解析/未解析/歧义/不支持覆盖率 |
| analysis/ArchitectureDiagnostic.kt | NEW | 解析、证据、覆盖和冲突诊断 |

## 6. Parser Adapters

必须先审计实际 ATS/Tree-sitter API、editor-language contracts 和项目模型，不复制 native runtime。

| 目标文件 | 状态 | 职责 |
|---|---|---|
| parser/SourceScopeResolver.kt | NEW | 项目/模块/目录/文件范围 |
| parser/LanguageProviderRouter.kt | NEW | 语言能力路由 |
| parser/ats/AtsSyntaxFactProvider.kt | NEW | TSH ATS/Query 规则提取语法事实 |
| parser/ats/AtsFactProfileRegistry.kt | NEW | 图分析 profile/规则版本 |
| parser/treesitter/TreeSitterSyntaxFactProvider.kt | NEW | AST 事实适配，不拥有 JNI runtime |
| parser/java/JavaSemanticFactProvider.kt | NEW | Java 符号/类型/调用语义适配 |
| parser/kotlin/KotlinSemanticFactProvider.kt | NEW | Kotlin alias/extension/overload 语义适配 |
| parser/lsp/LspArchitectureFactProvider.kt | NEW | 定义/引用/调用 LSP 结果适配 |
| parser/gradle/GradleProjectFactProvider.kt | NEW | Gradle module/dependency facts |
| parser/xml/XmlArchitectureFactProvider.kt | NEW | Manifest/navigation/resource facts |
| parser/json/JsonArchitectureFactProvider.kt | NEW | JSON config/schema facts |
| parser/yaml/YamlArchitectureFactProvider.kt | NEW | YAML/CI/Kubernetes config facts |
| parser/sql/SqlSchemaFactProvider.kt | NEW | SQL DDL/ER facts |
| parser/web/WebArchitectureFactProvider.kt | NEW | Web route/component facts |
| parser/SourceRevisionFence.kt | NEW | 文档/索引/构建 revision 校验 |

## 7. Layout / Rendering Engine

| 目标文件 | 状态 | 职责 |
|---|---|---|
| layout/DiagramLayoutEngine.kt | NEW | 布局统一入口 |
| layout/DiagramLayoutRequest.kt | NEW | 图快照、算法、约束和预算 |
| layout/DiagramLayoutResult.kt | NEW | 节点位置、尺寸和边路由 |
| layout/LayeredLayoutStrategy.kt | NEW | 分层有向图布局 |
| layout/ForceDirectedLayoutStrategy.kt | NEW | 力导向布局 |
| layout/TreeRadialLayoutStrategy.kt | NEW | 树/径向布局 |
| layout/OrthogonalEdgeRouter.kt | NEW | 正交连线路由 |
| layout/SequenceDiagramLayout.kt | NEW | 时序图布局 |
| layout/SwimlaneLayoutStrategy.kt | NEW | 泳道/流程布局 |
| layout/DiagramSpatialIndex.kt | NEW | 命中测试和视口空间查询 |
| layout/DiagramViewportCuller.kt | NEW | 可见元素裁剪 |
| layout/DiagramLayoutCache.kt | NEW | revision-aware 布局缓存 |

## 8. Compose Material 3 UI

| 目标文件 | 状态 | 职责 |
|---|---|---|
| compose/ArchitectureDesignerRoute.kt | NEW | 导航入口 |
| compose/ArchitectureHomeScreen.kt | NEW | 最近图、模板、导入、新建 |
| compose/DiagramWorkspaceScreen.kt | NEW | 多面板工作台 |
| compose/DiagramTopAppBar.kt | NEW | 标题、保存、undo/redo、导入导出 |
| compose/DiagramResourcePanel.kt | NEW | 项目/符号/图层/模板 |
| compose/DiagramCanvas.kt | NEW | 画布容器和 viewport |
| compose/DiagramNodeContent.kt | NEW | 可见节点 Compose 内容 |
| compose/DiagramEdgeLayer.kt | NEW | Canvas 边渲染 |
| compose/DiagramSelectionOverlay.kt | NEW | 框选、选中框、端口和辅助线 |
| compose/DiagramMiniMap.kt | NEW | 小地图 |
| compose/DiagramInspectorPanel.kt | NEW | 属性检查器 |
| compose/DiagramContextToolbar.kt | NEW | 上下文操作 |
| compose/DiagramBottomPanel.kt | NEW | 解析、诊断、规则、AI 任务 |
| compose/DiagramWorkspaceScaffold.kt | NEW | 手机/平板/折叠屏自适应 |
| compose/DiagramPointerInput.kt | NEW | 触摸/鼠标/触控笔输入 |
| compose/DiagramKeyboardShortcuts.kt | NEW | 快捷键/D-pad |
| compose/DiagramAccessibilitySemantics.kt | NEW | 无障碍语义 |
| compose/DiagramStateAdapters.kt | NEW | UI state 映射 |

## 9. IO / Storage

| 目标文件 | 状态 | 职责 |
|---|---|---|
| io/DiagramFormat.kt | NEW | 格式能力声明 |
| io/DiagramFormatRegistry.kt | NEW | Adapter 注册 |
| io/DiagramImporter.kt | NEW | 输入校验与导入 |
| io/DiagramExporter.kt | NEW | 导出统一入口 |
| io/mermaid/MermaidImporter.kt | NEW | Mermaid 子集导入 |
| io/mermaid/MermaidExporter.kt | NEW | Mermaid 导出 |
| io/plantuml/PlantUmlImporter.kt | NEW | PlantUML 子集导入 |
| io/plantuml/PlantUmlExporter.kt | NEW | PlantUML 导出 |
| io/dot/DotImporter.kt | NEW | DOT 导入 |
| io/dot/DotExporter.kt | NEW | DOT 导出 |
| io/graphml/GraphMlImporter.kt | NEW | GraphML 导入 |
| io/graphml/GraphMlExporter.kt | NEW | GraphML 导出 |
| io/svg/DiagramSvgExporter.kt | NEW | SVG 导出 |
| io/raster/DiagramRasterExporter.kt | NEW | PNG 导出 |
| io/pdf/DiagramPdfExporter.kt | NEW | PDF 导出 |
| io/markdown/ArchitectureMarkdownExporter.kt | NEW | Markdown 图文导出 |
| io/FormatLossReport.kt | NEW | 格式能力和信息损失 |
| storage/DiagramStore.kt | NEW | 图存储 contract |
| storage/ProjectDiagramStore.kt | NEW | 项目路径/SAF 存储 |
| storage/DiagramCodec.kt | NEW | schema 序列化 |
| storage/DiagramMigrationRegistry.kt | NEW | schema migration |
| storage/DiagramSnapshotStore.kt | NEW | 历史快照 |
| storage/DiagramAtomicWriter.kt | NEW | 校验和与原子替换 |
| storage/DiagramRecoveryCoordinator.kt | NEW | 保存失败/崩溃恢复 |
| storage/DiagramAttachmentStore.kt | NEW | 图片/附件受控存储 |

## 10. AI / Rules

| 目标文件 | 状态 | 职责 |
|---|---|---|
| ai/ArchitectureAiRequest.kt | NEW | 目标、范围、图 revision 和约束 |
| ai/ArchitectureContextPackager.kt | NEW | 最小必要代码/符号/构建/图上下文 |
| ai/ArchitecturePrivacyFilter.kt | NEW | secrets、排除路径和敏感字段过滤 |
| ai/ArchitectureAiProvider.kt | NEW | 现有 ChatAI Provider 适配 |
| ai/ArchitectureProposal.kt | NEW | 版本化结构化提案 |
| ai/ArchitectureProposalValidator.kt | NEW | schema、身份、规模、引用验证 |
| ai/ArchitectureProposalReview.kt | NEW | Graph Diff 审查 |
| ai/ArchitectureGenerationRecordStore.kt | NEW | 生成来源与审批记录 |
| ai/ArchitectureAiCoordinator.kt | NEW | 请求、取消、响应和审查协调 |
| rules/ArchitectureRule.kt | NEW | 规则 contract |
| rules/ArchitectureRuleSet.kt | NEW | 项目规则集 |
| rules/ArchitectureRuleEngine.kt | NEW | 规则执行 |
| rules/CycleDependencyRule.kt | NEW | 循环依赖 |
| rules/LayerBoundaryRule.kt | NEW | 分层/禁止依赖 |
| rules/ModuleBoundaryRule.kt | NEW | 模块边界 |
| rules/ArchitectureDriftAnalyzer.kt | NEW | 目标架构与代码差异 |
| rules/ArchitectureRuleReport.kt | NEW | 诊断、证据和豁免报告 |

## 11. 页面与源码映射

| 页面 | 主要职责/源码 |
|---|---|
| Architecture Home | ArchitectureHomeScreen、图列表、模板注册 |
| Workspace | DiagramWorkspaceScreen、Scaffold、WorkspaceState |
| Canvas | DiagramCanvas、NodeContent、EdgeLayer、SelectionOverlay |
| Resource Panel | DiagramResourcePanel、Project/Symbol/Layer adapters |
| Inspector | DiagramInspectorPanel、属性编辑组件 |
| Code Analysis Setup | ArchitectureAnalysisRequest UI、SourceScopeResolver |
| Reverse Engineering Preview | ArchitectureAnalysisResult、Projection、Coverage UI |
| AI Session | ContextPackager、PrivacyFilter、ProposalReview |
| Compare | DiagramDiffEngine、DiagramMergeEngine |
| Rules | ArchitectureRuleEngine、Report UI |
| Import/Export | FormatRegistry、Importer/Exporter |
| Settings | Workspace preferences、layout settings |

## 12. 现有模块接线边界

| 现有模块 | 可消费能力 | 禁止事项 |
|---|---|---|
| editor-core/editor-api | 文档身份、revision、snapshot、SymbolId、语言能力 | 不引入图 UI/模型 SDK |
| editor-core/editor-language | 语言 Provider、ATS/Tree-sitter adapter contract | 不把图模型塞入语言模块 |
| editor-core/editor-analysis | 符号/引用/诊断（按实际 API 审计） | 不将语法捕获当成语义解析 |
| editor-core/editor-runtime | 任务/事件生命周期（按当前 API） | 不新增第二个 EventBus |
| core/projects | 项目/模块/文件范围和生命周期 | 不把 Tooling 对象暴露给图 Core |
| tooling/* | Gradle project/dependency Provider | 不在 UI 线程调用 Tooling API |
| core/chatai/* | 模型 Provider、会话和请求能力 | 不重复创建 AI 网络/凭据栈 |
| core/actions/* | 打开图、导入、布局、分析、导出入口 | Action Core 不拥有图编辑状态 |

当前仓库文档将 ATS/Tree-sitter 模块描述为迁移/scaffold 边界；实施前必须核实 exact main 源码和 Gradle graph。根目录 editor/ 是历史废弃材料，不可默认作为新实现来源。CLASS_IMPORT_DEPENDENCY_PLAN.md 已定义 Java/Kotlin 语法事实、符号解析、关系索引和增量更新边界；Designer 应消费这些能力，不重复造 Class Dependency 系统。

## 13. 实施批次

1. Batch A — Diagram Core：model、identity、schema、validator、snapshot、transaction、undo/redo、diff。
2. Batch B — Storage & Application：store、codec、migration、session、autosave、recovery、task coordinator。
3. Batch C — Canvas Foundation：Workspace、viewport、node/edge、selection、pointer/keyboard、inspector。
4. Batch D — Layout & Large Graph：layout、routing、spatial index、culling、mini map、cache。
5. Batch E — Format Interop：Mermaid/DOT/PlantUML/GraphML/JSON/SVG/PNG/PDF。
6. Batch F — ATS Fact Extraction：ATS/Tree-sitter syntax facts、profile、revision fence、normalization。
7. Batch G — Semantic & Build Integration：Java/Kotlin symbol resolution、LSP、Gradle/project facts、incremental invalidation。
8. Batch H — Reconcile & Rules：源码变化差异、人工修改保护、架构规则和 drift。
9. Batch I — AI Proposal Flow：context、privacy、provider、schema validation、Graph Diff approval。
10. Batch J — Hardening：性能、恢复、多窗口、权限、导入安全、可访问性和真实项目验收。

每批 5–50 个实质文件。若超过 50 拆分连续子批次；若少于 5，扩展为真实端到端集成，不填充无用文件。测试源码必须等全部源码地图和生产计划完成后再开发。

## 14. 后续测试地图（只规划，不创建测试源码）

生产实现完成后覆盖：IR/schema/transaction/undo/diff/merge；Store migration/recovery；每个 Parser Provider 的语法事实、revision fence 和部分结果；Symbol/Build integration；布局确定性/取消/预算/空间索引；画布触摸/鼠标/键盘/触控笔/无障碍；格式 round-trip 和 loss report；AI privacy/untrusted input/schema/approval/rollback；大图/大型项目/项目切换/进程重启/多窗口冲突；真实设备内存、帧时间、输入延迟和渲染性能。

## 15. 地图维护规则

EXISTING 只能由当前 main Git Tree 证实；NEW 代表规划路径。文件职责必须写明输入、输出、owner、revision、取消和错误行为。不得让 ATS 模块依赖 Designer UI；不得让 Core IR 保存 Compose State、Context、Activity、View、Native parser node 或 AI SDK 对象。新增 Gradle project 必须同步 settings、依赖目录、README 和 workflow。测试源码晚于所有计划/源码地图。
