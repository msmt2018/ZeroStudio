# ZeroStudio 编辑器完整开发地图

> **文档类型：未完成事项总路线图 / 实施文件清单**
>
> **适用范围：** `:editor-core:editor-api`、`:editor-core` 及其文档、存储、分页、IO、输入、布局、Compose、Sora 适配、语言分析、ATS/TSH、索引、重构和验证能力。
>
> **状态约定：** 本文描述目标、依赖顺序、验收标准和建议文件清单，不代表这些文件已经存在或功能已经实现。标注为“拟新增”的文件，必须先搜索当前分支是否已有等价实现；已有则扩展原文件，不得重复创建。实际状态必须分别记录 SPEC（规范）、SOURCE（源码）、WIRED（接线）、BUILD（构建）、TEST（测试）、DEVICE（设备）、PERF（性能）。

## 0. 总体目标与不可变架构约束

ZeroStudio 编辑器要形成一个完整、可嵌入、可扩展的 Android 文本/代码编辑系统，同时为后续桌面宿主保留平台无关内核。

核心目标：

1. 单一逻辑文档，支持至少 100 MiB 文本、数百万行和超长行。
2. Piece Tree 是权威文本存储；所有全局位置使用 64 位 UTF-8 byte offset。
3. 分页只是缓存与读取窗口，不是独立文档，不允许丢失编辑内容。
4. 流式打开、保存、搜索和差异计算；大文件路径不得完整物化为一个 String、CharArray 或 ByteArray。
5. 文档版本、快照、事务、历史、光标、语言解析、索引和异步结果必须具备一致的版本约束。
6. Android 编辑器 UI、工具栏、面板、设置、弹层、手势和交互采用 Jetpack Compose + Material 3。
7. `editor-api` 不依赖 Compose、Activity、Android View 或 Sora 类型；领域层保持平台无关。
8. 当前 Sora 集成边界按源码 README 执行：只适配经过审计的语言/输入基础能力；不得将 Sora `CodeEditor` View、`AndroidView`、Sora View renderer 或 Sora Content 作为新编辑器界面/权威存储。若架构决策改变，必须先更新架构文档和 ADR，再改实现。
9. TSH 负责 ATS 结构选择器 / Tree-sitter Query 与可选 Regex 高亮管线，不等同于语言服务器；Outline、语义分析、索引和重构由独立分析层承担。
10. 不复活根目录旧 `editor/` 实现，不复制旧 API 作为新实现。

## 1. 状态和文件清单使用规则

### 1.1 状态标签

| 标签 | 含义 | 通过条件 |
|---|---|---|
| SPEC | 设计/契约 | API、错误语义、生命周期、线程模型和边界已文档化 |
| SOURCE | 源码 | 有可维护的生产实现，不是空壳、Demo 或仅有接口 |
| WIRED | 接线 | 进入 Engine/Session/Command/Compose/Provider 实际调用链 |
| BUILD | 构建 | 对应模块和目标变体 Gradle 构建成功 |
| TEST | 自动化测试 | 单元、契约、集成或仪器测试覆盖关键行为 |
| DEVICE | 设备验收 | 真机 Android 版本/架构矩阵通过 |
| PERF | 性能验收 | 有可复现基准、内存预算和回归阈值 |

一个功能只有达到它所需的全部状态，才可以标记为完成。仅有 API 类型、README 说明或测试桩不得标记为 SOURCE/WIRED。

### 1.2 拟新增文件的落地规则

- 以下文件名是建议的目标清单，不是已确认仓库中不存在的文件。
- 实施每个阶段前，先审计对应模块的 `src/main`、`src/test`、`src/androidTest` 和 Gradle 配置。
- 若已有同职责文件，优先扩展；若职责不同，才新增。
- 生产源码放在对应模块的 `src/main/kotlin`；纯 JVM 测试放 `src/test/kotlin`；Android 设备测试放 `src/androidTest/kotlin`。
- 不要为了匹配本地图谱而创建大量空类、空接口或重复 Facade。
- 模块名以当前 settings.gradle / included build 实际存在的模块为准；本地图谱不授权擅自创建新的 Gradle 模块。

## 2. 全局依赖关系与实施阶段

```mermaid
flowchart TD
  A[API 契约与不变量] --> B[Piece Tree 文档事务]
  B --> C[快照与历史一致性]
  C --> D[分页窗口与流式 IO]
  D --> E[EditorEngine / Session]
  E --> F[命令与输入管线]
  F --> G[Compose 编辑器宿主与布局]
  G --> H[搜索 / Diff / Decoration]
  B --> I[版本化解析与 ATS / TSH]
  I --> J[符号 / 诊断 / 语言服务]
  J --> K[项目索引与静态分析]
  K --> L[重构 / 多文件事务]
  D --> M[100 MiB 验收]
  G --> M
  J --> M
```

| 阶段 | 目标 | 依赖 | 退出门槛 |
|---|---|---|---|
| P0 | API 契约、Piece Tree、版本、历史和资源生命周期可靠 | 当前 editor-api | 原子事务、快照一致性、历史保存点测试通过 |
| P1 | 分页、流式 IO、编码保真、恢复 | P0 | 100 MiB 字节完整性和内存预算测试通过 |
| P2 | Engine/Session、命令、键盘/IME、多光标 | P0/P1 | 用户输入全部经过统一事务和历史路径 |
| P3 | Compose 布局、视口、渲染、装饰、交互 | P2 | 真机输入/滚动/选择/大文件可用 |
| P4 | 搜索、替换、Diff、Merge | P1/P2 | 跨页、版本过期、取消和大文件测试通过 |
| P5 | ATS/TSH、增量解析、诊断、符号与语言能力 | P0/P2/P3 | 解析版本与文档版本一致，过期结果被拒绝 |
| P6 | 项目索引、静态分析、重构、LSP | P4/P5 | 多文件版本校验、预览和回滚通过 |
| P7 | Android 完整验收、性能回归、桌面共享层准备 | P0-P6 | 发布门禁全部通过 |

## 3. P0 — 文档模型、事务和 Piece Tree

### 3.1 必须完成的能力

- 单一逻辑文档身份与单调递增版本。
- 64 位全局 UTF-8 byte offset；拒绝越界、切开 UTF-8 scalar、错误 CRLF 边界。
- 不可变、版本一致、可关闭的 DocumentSnapshot。
- 原子多范围 EditTransaction；重叠编辑拒绝；从高偏移到低偏移提交。
- Piece Tree 节点聚合字节数、换行数、行映射等索引。
- 结构共享快照；历史条目持有 Piece Tree slice，不复制大段文本。
- 脏状态由保存点身份决定；异步保存只标记实际写出的历史状态。
- 锁顺序、并发读写、关闭行为、监听器回调和异常传播明确。
- 编辑事务后生成可用于光标/装饰/解析器的精确变更映射。

### 3.2 文件地图

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `document/DocumentChangeSet.kt` | 表达一次提交的旧/新版本、变更范围、插入/删除/替换片段和坐标映射 | 拟新增生产源码 |
| `document/DocumentOffsetTransformer.kt` | 将旧版本 byte offset / range 映射到新版本，定义插入边界亲和性和删除区间策略 | 拟新增生产源码 |
| `document/DocumentSnapshotValidator.kt` | 统一校验 snapshot 身份、版本、关闭状态、offset 和 scalar 边界 | 拟新增或并入现有 validator |
| `document/DocumentTransactionCoordinator.kt` | 协调 expectedVersion、事务锁、Piece Tree commit、版本发布和监听通知 | 拟新增；若 PieceTreeEditorDocument 已承担则扩展它 |
| `storage/PieceTreeInvariantChecker.kt` | 测试/调试时验证树平衡、聚合值、piece 范围和引用计数 | 拟新增生产诊断或 internal 工具 |
| `storage/PieceTreeMetrics.kt` | 记录节点数、piece 数、树高、保留字节、历史引用和快照数量 | 拟新增 |
| `document/DocumentLifecycle.kt` | 定义 owner、snapshot、lease、listener 的关闭与释放顺序 | 优先审计后合并到现有生命周期实现 |
| `document/DocumentChangeSetTest.kt` | 验证变更范围和版本映射 | 拟新增测试 |
| `document/DocumentOffsetTransformerTest.kt` | 验证插入/删除/替换、边界亲和性、反向选择区和多光标映射 | 拟新增测试 |
| `storage/PieceTreeInvariantTest.kt` | 随机操作后校验 Piece Tree 聚合值、平衡和内容一致性 | 拟新增测试 |
| `storage/PieceTreeConcurrencyTest.kt` | 并发 snapshot/read/apply/close、stale version 和锁竞争 | 拟新增测试 |

### 3.3 验收

- 随机生成编辑序列，与简单参考字符串模型逐步比对。
- 多范围事务全部成功或全部失败，不允许部分提交。
- 旧 snapshot 在新版本提交后仍读到旧内容，关闭后读操作明确失败。
- 历史撤销/重做恢复精确内容和保存点状态。
- 并发访问不出现死锁、重复版本、丢失更新或资源泄漏。

## 4. P1 — 无损分页、流式 IO、编码和恢复

### 4.1 分页窗口

必须实现单文档全局页索引、有限窗口缓存、lease pinning、LRU/策略淘汰、预取、脏页安全和跨页连续读取。页边界不得成为逻辑行、Unicode scalar、CRLF、token 或编辑事务边界。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `paging/DocumentPageIndex.kt` | 全局 byte offset 与 page/window 的双向索引 | 拟新增 |
| `paging/DocumentPageCache.kt` | 有界页缓存、容量预算、命中/淘汰统计 | 拟新增或扩展现有 FragmentServer |
| `paging/PageLeaseRegistry.kt` | 追踪页面 pin/unpin，避免活跃读取或编辑窗口被淘汰 | 拟新增 |
| `paging/DocumentPrefetchCoordinator.kt` | 按视口方向、滚动速度和访问局部性预取相邻页 | 拟新增 |
| `paging/PageEvictionPolicy.kt` | LRU/冷热页与内存压力下的安全淘汰策略 | 拟新增 |
| `paging/LongLineSegmentIndex.kt` | 超长逻辑行分段布局和跨页行定位 | 拟新增 |
| `paging/DocumentPageCacheTest.kt` | 缓存预算、pinning、淘汰和并发 lease 测试 | 拟新增测试 |
| `paging/LongLinePagingTest.kt` | 单行跨多个窗口、CRLF 和 Unicode 边界测试 | 拟新增测试 |

### 4.2 流式读取/保存

- 抽象文件来源/目标，支持普通文件、SAF/ContentResolver 等 provider。
- 分块读取与解码；不能把整个文件解码为 String。
- 编码检测、BOM、非法字节策略、LF/CRLF/CR 混合分布、末尾换行状态保真。
- 保存时流式编码、临时文件、fsync/原子替换（provider 不支持时定义降级语义）。
- 取消、短读、provider 断开、磁盘满、权限撤销、编码失败均需安全处理。
- source charset 与 output charset 分离；转换前提供预览和不可逆风险报告。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `io/DocumentSource.kt` | 定义可取消的分块输入源和元数据 | 拟新增 |
| `io/DocumentSink.kt` | 定义分块输出、flush、commit/abort 语义 | 拟新增 |
| `io/DocumentStreamLoader.kt` | 从 DocumentSource 流式创建 Piece Tree 文档 | 拟新增 |
| `io/DocumentStreamSaver.kt` | 从固定 snapshot 流式写入 DocumentSink | 拟新增 |
| `io/AtomicDocumentSave.kt` | 临时文件、提交、失败回滚和 provider 能力协商 | 拟新增 |
| `encoding/DecodeErrorPolicy.kt` | 定义非法字节拒绝、替换、保留原始字节等策略 | 拟新增或并入 encoding contracts |
| `encoding/EncodingConversionPreview.kt` | 报告转换损失、不可表示字符和 BOM/EOL 变化 | 拟新增 |
| `io/DocumentStreamLoaderTest.kt` | 分块、取消、短读、损坏输入、BOM 和混合换行测试 | 拟新增测试 |
| `io/DocumentStreamSaverTest.kt` | byte-for-byte、原子保存、失败恢复和异步保存点测试 | 拟新增测试 |
| `encoding/EncodingRoundTripTest.kt` | UTF-8/UTF-16/其他注册编码、BOM、非法字节和 EOL 保真 | 拟新增测试 |

### 4.3 崩溃恢复与外部变更

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `recovery/DocumentCheckpointStore.kt` | 持久化文档检查点和内容身份 | 拟新增 |
| `recovery/DocumentEditJournal.kt` | 记录可重放的事务日志，不记录 UI 临时状态 | 拟新增 |
| `recovery/DocumentRecoveryCoordinator.kt` | 启动时扫描、验证、恢复或隔离损坏日志 | 拟新增 |
| `recovery/ExternalChangeMonitor.kt` | 监测文件外部修改、删除和替换 | 拟新增 |
| `recovery/ExternalChangeResolver.kt` | 选择 reload/compare/merge/keep-local 的冲突流程 | 拟新增 |
| `recovery/DocumentRecoveryTest.kt` | 崩溃点模拟、日志截断、校验失败和恢复幂等测试 | 拟新增测试 |

## 5. P2 — Engine、Session、命令与输入

### 5.1 Engine / Session 生产运行时

必须有明确 owner：Engine 创建和关闭 Document/Session；Session 统一发布状态；Facade 不得意外拥有底层对象；所有异步任务可取消且在关闭后不再回调。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `engine/DefaultEditorEngine.kt` | 创建文档、Session、语言会话和能力实例 | 若不存在则新增 |
| `session/DefaultEditorSession.kt` | 统一状态、cursor set、viewport、配置、语言会话和 listener 生命周期 | 若不存在则新增 |
| `session/EditorSessionReducer.kt` | 将领域事件归约为不可变 EditorState | 拟新增 |
| `session/EditorSessionLifecycle.kt` | 管理 attach/detach/close、任务取消和 listener 清理 | 拟新增 |
| `session/EditorStateVersionGuard.kt` | 防止旧版本异步状态覆盖当前状态 | 拟新增 |
| `engine/DefaultEditorEngineTest.kt` | engine/session 创建、关闭和能力声明测试 | 拟新增测试 |
| `session/EditorSessionConcurrencyTest.kt` | listener 重入、并发更新、close race 和 stale event 测试 | 拟新增测试 |

### 5.2 命令注册和执行

命令枚举存在不等于命令可用。每个命令必须有 handler、能力声明、拒绝原因、事务来源、测试和 UI 路由。剪贴板/文件选择等平台能力通过端口注入，不能让 API 模块依赖 Activity。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `command/EditorCommandRegistry.kt` | 注册、查询和按优先级选择命令 handler | 拟新增 |
| `command/DefaultEditorCommandDispatcher.kt` | 统一执行、异常转换、取消和结果发布 | 拟新增 |
| `command/EditorCommandContext.kt` | 向 handler 提供 snapshot、session、clipboard port 和能力 | 拟新增 |
| `command/handlers/BasicEditCommandHandler.kt` | Insert/Delete/Replace/Paste 等基础编辑 | 拟新增或拆分现有 handler |
| `command/handlers/NavigationCommandHandler.kt` | 行/词/文档边界移动和选择扩展 | 拟新增 |
| `command/handlers/LineOperationCommandHandler.kt` | Duplicate/Move/Delete/Join/Split line | 拟新增 |
| `command/handlers/CommentIndentCommandHandler.kt` | 注释、缩进和反缩进 | 拟新增 |
| `command/handlers/FoldingCommandHandler.kt` | Fold/Unfold 命令与折叠模型联动 | 拟新增 |
| `command/EditorCommandDispatcherTest.kt` | handler 选择、未处理、拒绝、失败和取消测试 | 拟新增测试 |

### 5.3 光标、选区和位置 rebasing

已有 `EditorCursor` / `EditorCursorSet` 模型不是终点。所有文档修改都必须根据 DocumentChangeSet 将主/次光标、anchor、active、affinity 和 preferred column 映射到新版本；未知或删除区域需有明确策略。垂直移动需要保留目标视觉列；矩形选择需基于视觉行映射而不是简单逻辑行列。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `cursor/EditorCursorRebaser.kt` | 将全部 cursor/selection 从旧文档版本映射到新版本 | 拟新增 |
| `cursor/CursorRebasePolicy.kt` | 定义插入点亲和、删除覆盖、边界和冲突策略 | 拟新增 |
| `cursor/EditorNavigationController.kt` | 字符/词/逻辑行/视觉行/语法节点导航 | 拟新增 |
| `cursor/VerticalCursorNavigator.kt` | 上下移动时保留 preferred visual column | 拟新增 |
| `cursor/RectangularSelectionModel.kt` | 矩形/列选择的锚点和视觉行范围 | 拟新增 |
| `cursor/SelectionExpansionProvider.kt` | 按词、表达式、语句、括号、AST 节点扩展选区 | 拟新增 |
| `cursor/EditorCursorRebaserTest.kt` | 多光标、方向性选择、插入/删除/替换和重叠归并测试 | 拟新增测试 |
| `cursor/EditorNavigationTest.kt` | Unicode、换行、软换行、长行和 preferred column 测试 | 拟新增测试 |

### 5.4 键盘、IME、剪贴板和触控输入

- Android InputConnection 组合文本完整生命周期：setComposingText/Region、commitText、finishComposingText、deleteSurroundingText、setSelection、batch edit。
- 硬件键盘快捷键、重复键、修饰键、系统快捷键冲突处理。
- 粘贴大文本走流式/分块事务；复制大选区不能无上限复制到内存。
- 触摸光标、选择手柄、双击/三击、长按、拖动选择、边缘自动滚动。
- 所有输入最终进入统一命令/事务和历史，不得由 UI 私自改一份文本。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `input/EditorInputRouter.kt` | 把硬件键盘、IME、触摸和命令输入路由到统一 Session/Command | 拟新增 |
| `input/EditorImeController.kt` | 管理 composing state、selection 和 commit/cancel 语义 | 拟新增 |
| `input/EditorInputConnection.kt` | Android InputConnection 适配（放 Android adapter 模块，不放纯 API） | Android 源码 |
| `input/EditorKeymap.kt` | 平台无关按键映射和命令绑定 | 拟新增 |
| `input/AndroidKeyEventAdapter.kt` | Android KeyEvent 到平台无关 KeyStroke 转换 | Android 源码 |
| `input/ClipboardPort.kt` | 平台无关剪贴板端口与大文本策略 | 拟新增 |
| `input/AndroidClipboardAdapter.kt` | Android ClipboardManager 适配 | Android 源码 |
| `input/PointerSelectionController.kt` | 触摸定位、拖动选择、长按和边缘自动滚动 | Compose/Android 实现 |
| `input/EditorInputRouterTest.kt` | 键盘/IME 事件到事务结果的契约测试 | 拟新增测试 |
| `input/EditorImeInstrumentedTest.kt` | 真键盘/软键盘组合输入、焦点和批量编辑 | Android 仪器测试 |

## 6. P3 — Compose 编辑器、布局、视口和呈现

### 6.1 视口和布局内核

- 逻辑行与视觉行分离；软换行后一个逻辑行可以有多个 visual rows。
- 超长行按窗口布局；不得因一行过长分配超大布局对象。
- 行高、字体度量、Tab 展开、双向文本、字体回退和 emoji 宽度有一致模型。
- 行号、相对行号、当前行、缩进线、空白、行尾、软换行指示器、折叠占位。
- 滚动位置锚定到文档 offset；插入/删除前后视口稳定。
- Decoration 分层：语法 token、诊断、搜索、Diff、断点、当前行等互不覆盖丢失。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `layout/VisibleRangeCalculator.kt` | 根据 viewport 和行索引计算可见逻辑/视觉行范围 | 拟新增 |
| `layout/VisualLineIndex.kt` | 逻辑行、软换行视觉行与全局 byte offset 映射 | 拟新增 |
| `layout/LineLayoutEngine.kt` | 分块文本布局、Tab/字体度量、双向文本和命中测试 | 拟新增 |
| `layout/LongLineLayoutController.kt` | 超长行分段布局和横向滚动 | 拟新增 |
| `layout/ViewportAnchor.kt` | 编辑前后视口锚点和滚动稳定性 | 拟新增 |
| `layout/GutterModel.kt` | 行号、相对行号、折叠标记、断点和诊断 gutter 数据 | 拟新增 |
| `decoration/EditorDecoration.kt` | 统一版本化装饰模型和层级 | 拟新增 |
| `decoration/DecorationStore.kt` | 按文档版本增量更新和失效 decoration | 拟新增 |
| `layout/VisualLineIndexTest.kt` | 软换行、双向文本、长行和 offset 映射测试 | 拟新增测试 |
| `layout/LongLineLayoutTest.kt` | 超长行内存、分块和命中测试 | 拟新增测试 |

### 6.2 Compose UI 与 Material 3

Compose 层只负责状态呈现和用户交互，不拥有文本副本。绘制只消费当前可见窗口和版本化 decoration。输入、滚动、选择和命令全部回到 EditorSession。

| 文件名（建议） | 用于什么能力/功能 | 类型 |
|---|---|---|
| `compose/ZeroStudioCodeEditor.kt` | 对外可嵌入的 Compose 编辑器入口，接收 state/configuration/engine port | 若不存在则新增 |
| `compose/EditorTextSurface.kt` | 绘制可见文本行和语法样式，不物化全文 | 拟新增 |
| `compose/EditorGutter.kt` | 行号、当前行、折叠和诊断标记 | 拟新增 |
| `compose/EditorSelectionLayer.kt` | 主/次选区、光标和选择手柄图层 | 拟新增 |
| `compose/EditorDecorationLayer.kt` | 搜索、诊断、Diff、断点等叠加层 | 拟新增 |
| `compose/EditorScrollbar.kt` | 大文档比例滚动条和快速定位 | 拟新增 |
| `compose/EditorContextToolbar.kt` | 复制、剪切、粘贴、全选、重构等上下文工具栏 | 拟新增 |
| `compose/EditorTheme.kt` | Material 3 主题角色与语法/诊断颜色映射 | 拟新增 |
| `compose/EditorAccessibilitySemantics.kt` | 无障碍语义、朗读、焦点和键盘导航 | 拟新增 |
| `compose/ZeroStudioCodeEditorTest.kt` | Compose UI 状态、选择、焦点和配置测试 | 拟新增测试 |
| `compose/EditorAccessibilityTest.kt` | TalkBack/语义树/键盘可达性测试 | 拟新增测试 |

> 上表为 Compose 原生编辑器目标文件清单。若当前分支选择其他经过 ADR 批准的渲染实现，必须先更新架构和本地图谱，不得同时保留两套互相竞争的编辑控件。

## 7. P4 — 搜索、替换、Diff、Merge 与 Decoration

### 7.1 搜索替换

- Literal/regex/case/whole-word/path filter。
- 跨页流式搜索；正则必须定义窗口重叠、超长匹配、回溯预算和取消。
- 搜索结果绑定 document version；文档变化后增量更新或标记 stale。
- Replace all 使用单个 expectedVersion 多编辑事务；重叠命中明确拒绝/合并规则。
- 项目搜索由 Workspace 层实现，单文档 API 不负责扫描文件系统。

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `search/EditorSearchEngine.kt` | 单文档分块搜索调度和匹配结果 |
| `search/SearchPattern.kt` | 查询类型、正则选项、大小写和整词语义 |
| `search/SearchWindowPlanner.kt` | 跨页重叠窗口和边界匹配 |
| `search/SearchResultIndex.kt` | 版本化匹配结果索引和增量失效 |
| `search/ReplaceTransactionBuilder.kt` | 将替换命中转为原子 EditTransaction |
| `search/EditorSearchEngineTest.kt` | 跨页、Unicode、长匹配、取消和 stale result 测试 |
| `search/ReplaceTransactionTest.kt` | 重叠命中、版本冲突和撤销单步测试 |

### 7.2 Diff / 三方合并

- 行级、词级、字符级 Diff；大文件使用分块/流式策略。
- Diff hunk 的左右版本、范围、稳定身份和映射。
- 三方合并基于共同祖先；冲突块支持逐块接受/编辑。
- 应用 Diff/merge 必须检查目标版本，整个操作可撤销。

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `diff/DocumentDiffEngine.kt` | 两个 snapshot 之间生成分层 diff hunks |
| `diff/DiffHunk.kt` | 版本化 hunk 模型和左右范围 |
| `diff/ThreeWayMergeEngine.kt` | base/local/remote 三方合并和冲突识别 |
| `diff/MergeConflict.kt` | 冲突块、候选内容和解决状态 |
| `diff/ApplyDiffTransaction.kt` | 校验目标版本并原子应用选中 hunk |
| `diff/DocumentDiffTest.kt` | 大文件、重复行、Unicode 和边界测试 |
| `diff/ThreeWayMergeTest.kt` | 无冲突合并、冲突、相邻编辑和撤销测试 |

## 8. P5 — 语言服务、ATS / TSH 和增量解析

### 8.1 通用语言运行时

- LanguageRegistry、provider 优先级和能力声明。
- 每个请求绑定 DocumentSnapshot、document version、grammar/parser version。
- 增量 parse：从 DocumentChangeSet 计算受影响区域；无法安全增量时允许受预算限制的局部/全量 fallback。
- 取消、超时、节点/字节预算、错误恢复和 provider 生命周期。
- Syntax token 与 Semantic token 分开；高亮不是语义分析。
- 诊断、符号、补全、悬停、签名帮助、折叠、格式化、代码操作均需真实 provider。

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `language/LanguageRegistry.kt` | 语言 descriptor、provider 注册、优先级和能力查询 |
| `language/LanguageRequestContext.kt` | snapshot/version/grammar version/cancellation/budget 上下文 |
| `language/IncrementalParseCoordinator.kt` | 编辑变更到 parser edit 和增量解析调度 |
| `language/ParseResultStore.kt` | 版本化语法树结果缓存和 stale eviction |
| `language/LanguageTaskScheduler.kt` | 解析/补全/诊断任务限流、优先级和取消 |
| `language/LanguageProviderLifecycle.kt` | provider 创建、并发请求、关闭和重载 |
| `language/IncrementalParseCoordinatorTest.kt` | 增量范围、取消、grammar 变更和 stale result 测试 |

### 8.2 ATS / TSH

TSH 需继续保持双管线边界：ATS 结构选择器/Tree-sitter Query 与可选 Regex 管线独立。不得引入 Monarch 或把 Regex 当作 ATS 语法。

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `ats/AtsLexer.kt` | ATS DSL 词法分析，保留精确源码位置 |
| `ats/AtsParser.kt` | ATS selector/query 语法解析 |
| `ats/AtsAst.kt` | Selector、predicate、capture、关系约束等 AST |
| `ats/AtsSemanticAnalyzer.kt` | 节点/字段/predicate/capture/grammar 语义校验 |
| `ats/AtsCompiler.kt` | 将 ATS AST 编译为 selector execution plan |
| `ats/AtsDiagnostic.kt` | 语法、语义、性能风险和不可达规则诊断 |
| `ats/AtsQueryCache.kt` | Grammar ABI + ATS version + query hash 缓存 |
| `ats/AtsQueryDebugger.kt` | 解释规则命中、未命中和 capture 来源 |
| `ats/AtsIncrementalExecutor.kt` | 根据编辑影响区域增量执行 ATS 规则 |
| `regex/RegexHighlightProvider.kt` | 独立可选的 Regex 高亮管线 |
| `ats/AtsParserTest.kt` | grammar fixture、错误恢复和 AST 测试 |
| `ats/AtsCompilerTest.kt` | selector 语义、优先级、缓存和执行计划测试 |
| `ats/AtsIncrementalExecutorTest.kt` | 局部编辑后增量结果与全量 oracle 对比 |

### 8.3 代码理解和语言能力

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `analysis/DocumentSymbolService.kt` | 文件内符号树/Outline 请求和结果 |
| `analysis/FoldingRangeService.kt` | 语法折叠范围生成、嵌套和失效 |
| `analysis/DiagnosticService.kt` | 语法/语义诊断汇总、版本校验和去重 |
| `analysis/CompletionService.kt` | 补全请求、排序、resolve 和取消 |
| `analysis/HoverService.kt` | Hover 信息和源码/文档来源 |
| `analysis/SignatureHelpService.kt` | 参数签名和活动参数 |
| `analysis/SemanticTokenService.kt` | 语义 token 与词法高亮分层 |
| `analysis/CodeActionService.kt` | Quick Fix / Refactor action 和 resolve |
| `analysis/FormattingService.kt` | 格式化结果转换为版本化事务 |
| `analysis/LanguageServiceVersionGuard.kt` | 丢弃过期语言服务结果 |
| `analysis/DocumentSymbolServiceTest.kt` | 符号范围、嵌套、预算和 stale 结果测试 |
| `analysis/LanguageServiceVersionGuardTest.kt` | 版本/grammar 变化后的结果拒绝测试 |

## 9. P6 — Workspace 索引、项目静态分析、重构和 LSP

这些能力必须位于 Workspace/Analysis/Language Provider 等合适模块，不能全部塞进 editor-api。editor-api 只保留编辑器侧稳定契约。

### 9.1 项目模型和索引

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `workspace/WorkspaceModel.kt` | workspace、project、module、source root 和文件身份 |
| `workspace/WorkspaceFileIndex.kt` | 文件路径、语言、模块归属和忽略规则索引 |
| `index/WorkspaceIndexCoordinator.kt` | 后台索引任务调度、取消、优先级和进度 |
| `index/SymbolIndex.kt` | 类/方法/属性/包/模块声明索引 |
| `index/ReferenceIndex.kt` | 读写引用、调用点、继承/实现关系 |
| `index/FullTextIndex.kt` | 文件内容全文索引，支持增量更新 |
| `index/PersistentIndexStore.kt` | 可恢复磁盘索引、schema migration 和损坏重建 |
| `index/IndexInvalidationCoordinator.kt` | 保存、移动、删除、分支切换后的索引失效 |
| `index/WorkspaceIndexTest.kt` | 增量索引、重启恢复、失效和一致性测试 |

### 9.2 导航、诊断和静态分析

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `navigation/DefinitionResolver.kt` | Go to Definition/Declaration |
| `navigation/ReferenceSearch.kt` | Find All References，区分读/写引用 |
| `navigation/ImplementationSearch.kt` | 查找接口/抽象类实现 |
| `navigation/CallHierarchyService.kt` | Incoming/Outgoing 调用层级 |
| `navigation/TypeHierarchyService.kt` | 父类、子类、接口和实现树 |
| `analysis/ProjectDiagnosticAggregator.kt` | 汇总语法、语义、构建、测试和依赖诊断 |
| `analysis/DependencyGraphBuilder.kt` | Class/Package/Module 依赖图 |
| `analysis/CycleDetection.kt` | 依赖环路检测 |
| `analysis/ChangeImpactAnalyzer.kt` | 根据符号引用和依赖估算变更影响 |
| `analysis/DeadCodeCandidateAnalyzer.kt` | 无引用声明候选（必须标注启发式置信度） |
| `analysis/SecurityRuleEngine.kt` | Secret、危险 API、Android 组件等静态规则 |
| `analysis/ArchitectureRuleEngine.kt` | 模块分层、禁止依赖和包边界规则 |
| `analysis/ProjectAnalysisTest.kt` | 依赖图、循环、动态分派和误报控制测试 |

### 9.3 安全重构和多文件事务

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `refactor/WorkspaceEdit.kt` | 多文档版本化编辑提案 |
| `refactor/WorkspaceEditCoordinator.kt` | 多文件锁定/版本校验/原子应用/回滚 |
| `refactor/RefactoringPreviewModel.kt` | 文件清单、diff、解析置信度和风险提示 |
| `refactor/RenameSymbolRefactoring.kt` | 基于符号和引用索引的安全重命名 |
| `refactor/MoveFileRefactoring.kt` | 移动文件/包并更新引用 |
| `refactor/ExtractMethodRefactoring.kt` | 语法/语义驱动的提取方法 |
| `refactor/OrganizeImportsRefactoring.kt` | 去重、排序、未使用导入清理和别名冲突处理 |
| `refactor/SafeDeleteRefactoring.kt` | 删除前引用、反射和动态注册风险分析 |
| `refactor/WorkspaceEditCoordinatorTest.kt` | 多文档 stale version、失败回滚和原子性测试 |

### 9.4 LSP 和外部语言服务

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `lsp/JsonRpcMessageCodec.kt` | JSON-RPC 消息编解码与 framing |
| `lsp/JsonRpcConnection.kt` | 双向请求/通知、超时、取消和断连 |
| `lsp/LanguageServerProcess.kt` | 语言服务进程/传输生命周期（平台层实现） |
| `lsp/LanguageServerClient.kt` | initialize、capabilities、document sync、shutdown |
| `lsp/LspDocumentSync.kt` | 文档版本与 didOpen/didChange/didSave 同步 |
| `lsp/LspFeatureAdapter.kt` | 将 LSP completion/hover/diagnostic/symbol 等映射为 editor-api 契约 |
| `lsp/LspWorkspaceEditAdapter.kt` | 将 LSP workspace edit 映射为安全多文件事务 |
| `lsp/JsonRpcConnectionTest.kt` | framing、并发请求、取消和重连测试 |

## 10. P7 — 编辑器完整 UI、工程体验与桌面共享能力

### 10.1 编辑器周边 UI

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `ui/EditorToolbar.kt` | 撤销/重做、查找、跳转、格式化和模式操作 |
| `ui/EditorSearchPanel.kt` | 查找/替换输入、选项和结果导航 |
| `ui/EditorOutlinePanel.kt` | 文件内符号树和当前符号导航 |
| `ui/EditorProblemsPanel.kt` | 诊断列表、过滤、分组和源码跳转 |
| `ui/EditorBottomPanel.kt` | Build/Test/Terminal/Problems 等工具面板宿主 |
| `ui/EditorSettingsScreen.kt` | 字体、缩进、换行、行号、主题和大文件模式配置 |
| `ui/EditorKeymapScreen.kt` | 快捷键绑定和冲突提示 |
| `ui/EditorSplitLayout.kt` | 多窗格/分屏编辑布局 |
| `ui/EditorPanelStateStore.kt` | 面板展开、尺寸和布局状态持久化 |
| `ui/EditorUiScreenshotTest.kt` | 关键编辑器界面截图回归 |

### 10.2 工程工作流

- 项目文件树、模块树、最近文件和快速打开。
- Gradle 项目模型、任务发现、Build/Test/Lint 执行和 Problems 归档。
- Terminal、Git、Debugger、Test Explorer 与编辑器行位置/版本化 decoration 联动。
- Snippets、模板、文件生成、依赖源码和文档浏览。
- 这些功能属于工程工作台/独立服务模块；本地图谱只列编辑器集成端文件，不将其实现塞入 editor-api。

建议文件：

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `workspace/ProjectExplorerModel.kt` | 项目树和模块视图模型 |
| `workspace/RecentFilesStore.kt` | 最近文件和位置历史 |
| `build/BuildTaskProvider.kt` | Gradle 任务发现与执行入口 |
| `build/BuildProblemAdapter.kt` | 构建日志/错误映射为 Problems |
| `test/TestExplorerProvider.kt` | 测试发现、执行、重试和结果模型 |
| `git/GitChangeProvider.kt` | Git 状态、diff、blame 和 hunk 数据提供器 |
| `debug/EditorDebugDecorationAdapter.kt` | 断点、当前执行行和变量状态装饰 |
| `snippets/SnippetEngine.kt` | 片段变量、占位符和 Tab 导航 |

### 10.3 桌面端共享层准备

桌面端是后续独立宿主计划，不应阻塞 Android 编辑器交付。先保证以下层不依赖 Android/Compose：document model、Piece Tree、paging、stream IO、commands、language contracts、ATS/TSH、symbol index、analysis、diff/refactor。平台文件系统、PTY、剪贴板、快捷键和窗口管理单独适配。

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `platform/EditorPlatformServices.kt` | 平台文件、剪贴板、时钟、调度器等端口集合 |
| `platform/EditorFileSystem.kt` | 平台无关文件身份和文件操作契约 |
| `platform/EditorScheduler.kt` | 可注入后台任务调度与优先级 |
| `platform/EditorPlatformServicesTest.kt` | fake platform 下的内核契约测试 |

## 11. 测试、性能、观测和 CI 地图

### 11.1 测试数据集与验收

| 文件名（建议） | 用于什么能力/功能 |
|---|---|
| `editor-core/editor-api/src/test/resources/fixtures/unicode/` | Unicode、组合字符、emoji、RTL、代理项边界样本 |
| `editor-core/editor-api/src/test/resources/fixtures/line-endings/` | LF/CRLF/CR、混合换行和末尾换行样本 |
| `editor-core/editor-api/src/test/resources/fixtures/large/` | 可重复生成的多百万行、100 MiB、超长行测试数据说明/生成器 |
| `editor-core/editor-api/src/test/kotlin/.../DocumentPropertyTest.kt` | 随机事务、offset、snapshot 与参考模型性质测试 |
| `editor-core/editor-api/src/androidTest/kotlin/.../LargeDocumentInstrumentedTest.kt` | 真机 100 MiB 打开/编辑/保存/搜索 |
| `editor-core/editor-api/src/androidTest/kotlin/.../ImeIntegrationTest.kt` | Gboard/系统 IME 组合文本和焦点恢复 |
| `editor-core/editor-api/src/androidTest/kotlin/.../EditorInteractionTest.kt` | 光标、选择、滚动、粘贴和命令端到端测试 |
| `editor-core/benchmarks/src/main/.../EditorLargeFileBenchmark.kt` | 打开、滚动、编辑、搜索和保存基准（模块不存在则先评估归属） |
| `editor-core/benchmarks/src/main/.../EditorMemoryBenchmark.kt` | Java Heap、Native Heap、RSS、缓存和历史内存测量 |
| `.github/workflows/editor-core-validation.yml` | editor-core 构建、单测、仪器测试和 benchmark 门禁（先审计现有 workflow） |

### 11.2 必测矩阵

- 文件大小：1 MiB、10 MiB、100 MiB；行数：短行、多百万行、单条超长行。
- 编码：UTF-8、UTF-8 BOM、UTF-16 LE/BE、注册的其他编码；非法字节按策略验证。
- 换行：LF、CRLF、CR、混合 EOL、无末尾换行。
- 字符：ASCII、BMP、非 BMP、组合字符、RTL、emoji、Tab。
- 操作：随机插入/删除、跨页替换、多光标、撤销/重做、搜索/替换、保存和恢复。
- 并发：snapshot/read 与 apply、save 与继续编辑、lease pin 与 eviction、取消与 close。
- 设备：低内存 Android、主流 arm64、不同 Android API level。
- 观测：启动/打开耗时、首屏、滚动帧耗时、编辑延迟、保存吞吐、GC、Java Heap、Native Heap、RSS、页缓存命中率。

### 11.3 CI 门禁

1. API binary/source compatibility（如项目已采用相应工具）。
2. 所有 editor-core 模块 assembleDebug/Release。
3. 单元测试与 property tests。
4. Android instrumented tests（按 runner/设备可用性分层执行）。
5. 100 MiB 数据完整性 smoke test。
6. benchmark 对比基线，超过阈值失败或要求人工确认。
7. 禁止旧 `editor/` 模块被新模块依赖。
8. 检查 editor-api 不依赖 Compose、Activity、View、Sora。

## 12. 文档地图与同步要求

| 文件名 | 用于什么内容 |
|---|---|
| `docs/Development-Plan/editor/EDITOR_DEVELOPMENT_MAP.md` | 本文：全部未完成能力、依赖顺序、拟新增文件及验收地图 |
| `docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md` | 稳定架构边界和模块职责 |
| `docs/Development-Plan/editor/EDITOR_FEATURES_AND_ATS_ROADMAP.md` | 编辑器、代码智能、ATS/TSH 的功能域路线图 |
| `editor-core/IMPLEMENTATION_STATUS.md` | 真实源码盘点和 SPEC/SOURCE/WIRED/BUILD/TEST/DEVICE/PERF 状态 |
| `editor-core/editor-api/README.md` | editor-api 契约、版本、生命周期、坐标与扩展点 |
| `editor-core/sora-editor/README.md` | Sora 适配边界、已复用能力、明确不支持的能力 |
| `editor-core/editor-compose/README.md` | Compose 编辑器宿主、渲染、输入和状态接入 |
| `docs/Development-Plan/editor/EDITOR_ACCEPTANCE_MATRIX.md` | 设备、文件规模、编码、输入、性能和发布验收矩阵（拟新增） |
| `docs/Development-Plan/editor/EDITOR_MODULE_FILE_MAP.md` | Gradle 模块与源码文件归属索引（拟新增） |

每次功能合并时同步：
- 更新本地图谱中对应能力的状态与实际文件路径。
- 在 IMPLEMENTATION_STATUS 记录证据：源文件、测试、CI run、设备/benchmark 结果。
- README 只记录当前真实能力；路线图记录未来目标。
- 未通过设备/性能测试不得标记生产就绪。
- 文件名规划与实际实现不同，应更新地图，不强迫代码迁就地图。

## 13. 当前已知基线与未完成重点

根据当前已审阅的 editor-api、IMPLEMENTATION_STATUS 和 Sora adapter README：

**已有源码/契约基础（仍需按实际分支再次核验）：**
- `EditorDocument` / `DocumentSnapshot` / `EditTransaction` / `EditResult`。
- Piece Tree 文档存储和历史集成说明。
- `EditorSession` / `EditorCommand` / `EditorFacade` / `DefaultEditorFacade`。
- `EditorCursor` / `EditorCursorSet` 和部分坐标边界测试。
- 输入、编码、语言、扩展和片段分页契约。
- Sora 有界 snapshot/window 和主光标适配器。
- Compose 编辑器状态/控件和部分基础输入能力。

**必须继续审计/实现/验证：**
1. Piece Tree 与文档事务的并发、锁、资源和历史一致性。
2. DocumentChangeSet 和编辑后光标/选区/Decoration/解析器 rebasing。
3. Fragment/page cache 的容量、pinning、淘汰、预取、超长行和脏窗口安全。
4. 流式打开/保存、编码转换、非法字节、混合 EOL、原子保存和 provider 失败恢复。
5. Checkpoint、journal、crash recovery 和外部文件变更冲突。
6. Engine/Session 的真实实现、关闭语义和异步任务取消。
7. EditorCommand handler 注册、命令实际执行与事务/撤销统一。
8. Android IME/InputConnection、硬件键盘、剪贴板、大文本粘贴、触控选择闭环。
9. 视觉行布局、软换行、超长行、gutter、folding、decoration、滚动锚点和 Compose 无障碍。
10. 搜索/替换、Diff/三方合并和大文件算法。
11. ATS/TSH 增量解析、查询执行、诊断、Outline、Folding 和语义服务接入。
12. 项目索引、Definition/References/Hierarchy、静态分析、依赖图和安全重构。
13. LSP transport/client 与 workspace edit 接入（按独立计划实施）。
14. 100 MiB 真机打开、编辑、撤销、搜索、保存、恢复、内存与性能验收。
15. CI 构建、单测、仪器测试、基准回归和文档状态同步。

## 14. 推荐实际推进顺序（不可跳级）

1. 先完成源码盘点：将当前每个模块的真实文件映射到本文，不根据文件名猜实现状态。
2. 完成 P0 的 DocumentChangeSet、offset transformer、事务一致性、历史和并发测试。
3. 完成 P1 分页窗口与流式 I/O，再做 100 MiB 数据完整性基准。
4. 完成 P2 Engine/Session、命令执行器、光标 rebasing 和输入法事务闭环。
5. 完成 P3 Compose 布局、可见范围渲染、选择、滚动和无障碍。
6. 完成 P4 搜索、替换、Diff、Merge。
7. 完成 P5 ATS/TSH 增量解析与语言能力 provider。
8. 完成 P6 Workspace 索引、分析、重构和 LSP。
9. 完成 P7 真机矩阵、性能门禁和桌面共享层审计。

**当前优先事项不是继续增加 API 名称，而是让已经定义的契约进入可运行、可测试、可测量的端到端链路。**
