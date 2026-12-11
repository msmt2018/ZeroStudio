# Editor Core 源码文件地图

> 更新日期：2026-12-11。此地图按当前架构职责建立。路径是源码导航入口；模块存在不代表所有列出的能力都已接通或通过测试。实现状态以源码、CI 与设备测试证据为准。

## 0. 全模块审计与完整规划入口

本文件保留为源码导航索引。26 个模块的当前源码盘点、每个现有文件的职责、缺失能力、目标生产源码文件及其职责、依赖方向和实施顺序，统一维护在：

- [EDITOR_CORE_COMPREHENSIVE_DEVELOPMENT_PLAN.md](EDITOR_CORE_COMPREHENSIVE_DEVELOPMENT_PLAN.md)
- [EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md](EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md)

2026-12-12 main 分支审计发现：当前只有 document-storage、document-paging、editor-api、editor-analysis、editor-compose、editor-lsp、editor-lsp-client、editor-lsp-model 存在 Kotlin/Java 生产源码。editor-ui 与 editor-view 物理目录存在但未由 settings.gradle.kts include；editor-view 按新架构退役，editor-ui 目标迁移为 editor-core 集成模块。editor-compose 当前的 Sora AndroidView wrapper 仅是过渡适配，不符合原生 Compose 主编辑器目标。

本文件中出现的目录职责不能替代新地图中的 [EXISTING]/[MOVE]/[REFACTOR]/[NEW]/[RETIRED] 状态。不得把计划路径当成现有源码。

## 1. 权威文档与架构入口

| 路径 | 用途 |
|---|---|
| `editor-core/README.md` | 模块边界、强制架构规则、大文件约束 |
| `docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md` | 新编辑器总体架构 |
| `docs/Development-Plan/editor/EDITOR_API_COMPREHENSIVE_PLAN.md` | API 能力规范、LSP4J 约束、测试矩阵与里程碑 |
| `docs/Development-Plan/editor/COMPOSE_EDITOR_API_AND_SORA_ADAPTER.md` | Compose 主编辑表面与 Sora 适配边界 |
| `docs/Development-Plan/editor/EDITOR_FEATURES_AND_ATS_ROADMAP.md` | 编辑功能、ATS/TSH 与语言智能路线 |
| `ZERO_STUDIO_CAPABILITY_GAP_MAP.md` | 能力现状与缺口状态汇总 |
| `editor-core/IMPLEMENTATION_STATUS.md` | Editor Core 实施清单；不是完整文件清单 |

## 2. 文档存储、快照、分页和 I/O

| 模块/源码入口 | 责任 |
|---|---|
| `:editor-core:piecetable` | Piece Tree 底层文本存储实现 |
| `editor-core/document-storage/PieceTreeDocumentBuffer.kt` | Piece Tree 文档缓冲适配、历史、快照与存储操作 |
| `editor-core/document-storage/` | Piece Tree-backed snapshot、坐标索引、历史适配及 fragment cache 等实现 |
| `editor-core/document-model/` | 公共文档身份、版本、事务与模型集成；需继续核实具体 owner 实现完整度 |
| `editor-core/document-paging/PieceTreePageCache.kt` | 版本感知的有界页面 LRU 缓存 |
| `editor-core/document-io/` | 流式打开/保存及编码/EOL 元数据职责 |
| `editor-core/document-recovery/` | 检查点、编辑日志与恢复职责 |

**不变量：** Piece Tree 是文本权威来源；分页窗口不是独立文档；全局位置为 64 位 UTF-8 byte offset；不得为大文件路径无条件创建全文件 String/ByteArray 副本。

## 3. 公共 API、会话和命令

| 模块/文件入口 | 责任 |
|---|---|
| `editor-core/editor-api/` | 平台无关公共领域契约 |
| `editor-core/editor-api/src/main/.../model/EditorCursor.kt` | 方向性 anchor/active 光标、多光标集合与位置映射模型 |
| `editor-core/editor-api/src/main/.../document/MultiCursorEditPlanner.kt` | 多光标冲突归并与版本绑定事务计划 |
| `editor-core/editor-api/src/main/.../document/EditDeltaTransformer.kt` | 实际事务提交后 cursor/selection offset rebasing；mapRange 提供两端独立 insertion affinity |
| `editor-core/editor-api/src/main/.../document/DocumentHistory.kt` | 历史语义与资源预算契约 |
| `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/textboundary/TextBoundaryContracts.kt` | Grapheme/word/subword 分段、版本化 delimiter matching、inner/outer text object 的公共契约与预算/完整性模型 |\n| `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/textboundary/TextBoundaryResultValidation.kt` | 将 segmentation/delimiter/text-object provider 结果与请求的文档版本、范围、能力及预算进行边界校验 |
| `editor-core/editor-api/src/main/.../document/DocumentLifecycle.kt` | Open/Save/SaveAs/Reload/外部修改生命周期契约 |
| `editor-core/editor-api/src/main/.../command/AdvancedEditorCommands.kt` | 高级编辑命令契约 |
| `editor-core/editor-command/` | 命令执行与协调 |
| `editor-core/editor-model/` | 编辑器会话与呈现无关状态 |
| `editor-core/editor-event/` | 类型化领域事件 |

注：上述 API 文件的路径后缀来自现有计划/源码索引；若包目录调整，需同步更新本地图。

## 4. 输入、布局、视口和渲染

| 模块 | 责任/导航方向 |
|---|---|
| `editor-core/editor-input/` | IME composing、硬件键盘、指针、剪贴板输入映射 |
| `editor-core/editor-layout/` | 文本测量、视觉行、软换行、逻辑/视觉坐标映射 |
| `editor-core/editor-viewport/` | 可见区间、滚动、折叠协调 |
| `editor-core/editor-rendering/` | Compose-facing 文本、token 与 decoration 绘制原语 |
| `editor-core/editor-decoration/` | 版本化诊断、搜索、Diff、断点等装饰 |
| `editor-core/editor-core/` | 编辑器集成编排和可嵌入 Compose 编辑器入口 |
| `editor-core/sora-editor/` | Sora 语言/分析原语适配；不得暴露 Sora View/Content 到公共 API |

Compose 主表面不得以 AndroidView 包装 Sora CodeEditor；根目录旧 `editor/` 为 deprecated 历史源码，不能作为新实现复制来源。

## 5. 搜索、分析、语言和 LSP

| 模块/源码入口 | 责任 |
|---|---|
| `editor-core/editor-search/` | 文档/跨页搜索能力 |
| `editor-core/editor-analysis/DocumentSymbolResolverImpl.kt` | 版本化文档符号 Provider 路由与结果校验 |
| `editor-core/editor-treesitter/` | Tree-sitter runtime、grammar 与增量语法树职责 |
| `editor-core/editor-language-ats/` | Windbell TSH/ATS adapter；需以真实 provider 接通状态为准 |
| `editor-core/editor-language/` | 语言身份、能力与服务路由契约 |
| `editor-core/editor-lsp-model/` | LSP4J 位置、编辑、同步与能力映射 |
| `editor-core/editor-lsp-client/` | LSP4J Launcher、客户端与传输 |
| `editor-core/editor-lsp/` | LSP 会话生命周期、注册与编排 |
| `.github/workflows/editor-core-validation.yml` | Editor Core 构建/测试验证入口；具体通过状态须查看 Actions |

LSP 标准协议、DTO、JSON-RPC 和 launcher 均以 Eclipse LSP4J 为唯一实现；ZeroStudio byte offset 与 LSP UTF-16 Position 必须通过版本绑定 mapper 转换。

## 6. 本次需求覆盖的待建设源码域

以下是功能域地图，不表示已有对应具体文件：

- `editor-api/text-boundary/`：Grapheme、word/subword、delimiter、text object contracts。
- `editor-core/editor-input/`：multi-cursor runtime、IME composition isolation、smart pair/overtype。
- `editor-core/editor-command/`：line operations、transpose、incremental selection、modal operators、macro/dot-repeat。
- `editor-core/editor-search/`：regex replacement、workspace parallel search、trigram index、fuzzy quick-open。
- `editor-core/document-io/`：encoding detection/conversion、per-line EOL preservation、external file watcher/conflict merge。
- `editor-core/editor-rendering/` 与 `editor-core/editor-layout/`：Gutter、Minimap、BiDi、ligatures、grapheme width、whitespace rendering、long-line mitigation。
- `editor-core/editor-api/clipboard/` 或既有剪贴板模块：registers、kill-ring、black-hole register、typed paste payload。
- `editor-core/editor-analysis/`：AST text objects、structural selection、slurp/barf/splice/raise/node swap，需依赖真实 Tree-sitter/TSH provider。

新增目录前必须先检查 settings.gradle.kts 与物理源码目录，优先归入现有职责模块，避免模块重复。

## 7. 源码地图维护规则

1. 新建、迁移、删除源码或模块后同步更新本文件及 Editor API comprehensive plan。
2. 具体路径需以当前 main 分支实际源码为准；省略的 `...` 表示包路径需在 IDE/GitHub 树中展开，不是可直接定位的完整路径。
3. 将状态分为 SPEC、CONTRACT/API、IMPLEMENTED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF；禁止把接口定义等同于功能完成。
4. 通过 CI 或设备验证的状态需注明 workflow/run、提交 SHA、设备与测试数据；没有证据时只标注源代码存在或待验证。
5. 不把 deprecated 根目录 `editor/` 的历史实现误标为新 Editor Core 实现。
