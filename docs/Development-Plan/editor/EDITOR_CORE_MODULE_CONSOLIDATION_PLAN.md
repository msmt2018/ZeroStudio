> **主线状态修订 — 2026-12-12**  
> 本计划最初记录的“迁移分支已提交、尚未合入 main”已过时。当前 main 的 `settings.gradle.kts` 与 Git Tree 已实际呈现 11 个目标 Gradle project，原 27 个项目的源码已按下方映射收敛。当前 main 的精确源码盘点、文件数量和验证状态见 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md)。迁移合入不等于构建、测试或 100 MiB 设备验收通过。

# ZeroStudio Editor Core 模块收敛与合并计划

> 状态：源码与 Gradle 目录聚合已提交到 `refactor/editor-core-module-consolidation`；完整构建、消费者兼容性与设备验收仍待验证。
> 审计分支：`main`
> 审计基准：`cf35246e85d074b8977a4313b78b1e3ef36cb41f`（2026-12-12，迁移分支起点）
> 目标：将 Editor Core 的 Gradle Library 收敛到 **11 个长期维护模块**，保留必要的架构边界与独立验证能力。


## 迁移执行记录 — 2026-12-12

**分支：** `refactor/editor-core-module-consolidation`  
**最近迁移提交：** `3140133e134b26d3dd5f79e743c98abd113286fa`  
**状态：** 代码与目录迁移已完成初步落盘，验证尚未通过/尚未执行。

已执行的物理源码聚合：

| 目标模块 | 已迁入来源 |
| --- | --- |
| `document-engine` | `document-model`、`document-storage`、`piecetable` |
| `document-paging` | `paged-document-engine` |
| `document-io` | `document-recovery` |
| `editor-runtime` | `editor-model`、`editor-event`、`editor-command`、`editor-input` |
| `editor-presentation` | `editor-layout`、`editor-viewport`、`editor-rendering`、`editor-decoration` |
| `editor-tools` | `editor-search`、`editor-diff` |
| `editor-language` | `editor-language-ats`、`editor-treesitter`、`editor-analysis` |
| `editor-lsp` | `editor-lsp-model`、`editor-lsp-client` |
| `editor-core` | 原 `editor-compose` |

同时已更新活动模块 include 为 11 个目标 project，更新 Editor Core 验证工作流任务路径，并删除已被迁移取代的旧模块目录。保留 `editor-api` 与 `sora-editor`。

### 尚未完成的验收项

- 迁移后的 Gradle Debug/Release 编译与所有 JVM/Android 单元测试尚未取得成功结果。
- 旧 project path / type-safe accessor 的全仓消费者检查仍需结合 CI 编译结果完成。
- Document owner、fragment cache/lease 的职责仍保留在原 package 内；模块聚合没有代替后续 owner 迁移与唯一 lease/cache 所有权验证。
- Grammar-Kit clean-build 自动生成、Tree-sitter Native ABI、Sora 模块既有编译问题仍需单独验证。
- 原 Compose Host 仍是 Sora AndroidView 过渡实现，不得标记为最终原生 Compose 编辑器。
- 100 MiB 文件 byte-for-byte、Heap/RSS、跨页编辑和真机性能验收尚未执行。

因此当前只能标记为**模块源码迁移已提交，构建与运行时验收待完成**，不得将本次迁移描述为生产就绪。

## 1. 结论与模块数量口径

本次审计发现一个需要先明确的计数差异：

- 当前 `settings.gradle.kts` 实际注册了 **27 个** `:editor-core:*` Gradle project。
- `editor-core/README.md` 和综合开发计划中的“26 个模块”是较早的统计口径；若把独立的 `sora-editor` 上游源码适配模块单独视为外部引擎依赖、不计入 ZeroStudio 自研模块，则为 26 个。
- 当前 Git Tree 另有 `editor-ui`、`editor-view` 两个物理目录，但它们不在当前新编辑器的 settings include 中，不计入活动模块；`editor-view` 按既有架构决策退役。

因此本计划不通过隐藏或漏算模块来满足数字：**将当前 27 个已注册模块收敛为 11 个**。其中 `sora-editor` 继续作为独立模块保留，避免把大量上游 Sora 源码混入新编辑器运行时。若按 26 个自研模块统计，则是 26 个自研模块收敛为 10 个自研模块，另保留 1 个 Sora 兼容/依赖模块。

## 2. 当前审计事实

### 2.1 当前活动模块

当前 settings 中注册的模块如下（27 个）：

1. `document-io`
2. `document-model`
3. `document-paging`
4. `document-recovery`
5. `document-storage`
6. `editor-analysis`
7. `editor-api`
8. `editor-command`
9. `editor-compose`
10. `editor-decoration`
11. `editor-diff`
12. `editor-event`
13. `editor-input`
14. `editor-language`
15. `editor-language-ats`
16. `editor-layout`
17. `editor-lsp`
18. `editor-lsp-client`
19. `editor-lsp-model`
20. `editor-model`
21. `editor-rendering`
22. `editor-search`
23. `editor-treesitter`
24. `editor-viewport`
25. `paged-document-engine`
26. `piecetable`
27. `sora-editor`

### 2.2 源码规模与成熟度

Git Tree 审计得到的 Kotlin/Java 文件数量（生产源码 / 测试源码）：

| 当前模块 | 生产文件 | 测试文件 | 审计判断 |
| --- | ---: | ---: | --- |
| document-io | 0 | 0 | Scaffold |
| document-model | 5 | 5 | 已有文档版本、坐标桥、dirty tracker、snapshot lease 与事务协调实现 |
| document-paging | 1 | 1 | 已有 PageCache 实现 |
| document-recovery | 0 | 0 | Scaffold |
| document-storage | 5 | 6 | 已有 Piece Tree buffer、snapshot、document owner 等实现 |
| editor-analysis | 1 | 1 | 目前主要是 DocumentSymbol resolver router |
| editor-api | 42 | 30 | 已有稳定公共契约与较完整契约测试 |
| editor-command | 0 | 0 | Scaffold |
| editor-compose | 3 | 1 | 当前仍有 Sora AndroidView 过渡 Host |
| editor-decoration | 0 | 0 | Scaffold |
| editor-diff | 0 | 0 | Scaffold |
| editor-event | 3 | 1 | 已有 typed domain event adapter |
| editor-input | 0 | 0 | Scaffold |
| editor-language | 0 | 0 | Scaffold；已接入 Grammar-Kit 插件 |
| editor-language-ats | 0 | 0 | Scaffold |
| editor-layout | 0 | 0 | Scaffold |
| editor-lsp | 7 | 0 | 已有 LSP4J session / lifecycle / document sync 实现 |
| editor-lsp-client | 4 | 1 | 已有 LSP4J launcher、process/socket transport |
| editor-lsp-model | 4 | 3 | 已有 LSP4J model、document sync 与 server registry |
| editor-model | 0 | 0 | Scaffold |
| editor-rendering | 0 | 0 | Scaffold |
| editor-search | 0 | 0 | Scaffold |
| editor-treesitter | 0 | 0 | Scaffold |
| editor-viewport | 0 | 0 | Scaffold |
| paged-document-engine | 2 | 1 | 已有分页状态机；完整请求编排仍待实现 |
| piecetable | 12 | 1 | 独立 Piece Table/Piece Tree 基础实现 |
| sora-editor | 298 | 13 | 大型上游 Sora 源码模块，保持独立边界 |

注意：源码文件存在不代表已接线、编译、测试或设备验证通过。当前 main 的 CI 与 100 MiB 真机验证状态应以最新工作流为准；本计划不把 scaffold 合并描述为功能完成。

## 3. 推荐目标：11 个模块

目标结构如下：

```text
editor-core/
├── editor-api/                 # 稳定公共契约
├── document-engine/             # 文档 owner + Piece Tree 权威存储
├── document-paging/              # 全局页索引、窗口缓存、分页会话
├── document-io/                  # 流式读写、编码、无损保存、恢复
├── editor-runtime/               # Session、事件、命令、输入
├── editor-presentation/          # Layout、Viewport、Rendering、Decoration
├── editor-tools/                 # Search、Diff
├── editor-language/              # Language、Tree-sitter、ATS、Analysis
├── editor-lsp/                   # LSP4J model、transport、session
├── editor-core/                  # 原生 Compose 编辑器集成与最终 UI
└── sora-editor/                  # 独立 Sora 源码/兼容适配边界
```

说明：目录名 `editor-core/editor-core` 是根目录 `editor-core/` 下的 Gradle 子模块，对应 project path `:editor-core:editor-core`。它是最终可嵌入的 Compose 编辑器集成模块，不是把全部业务实现塞入一个模块。

## 4. 原模块 → 目标模块映射

| 现有模块 | 目标模块 | 处理方式 |
| --- | --- | --- |
| editor-api | editor-api | 保持独立；唯一公共 API |
| document-model | document-engine | 合并源码与测试 |
| document-storage | document-engine | 合并源码；移除对旧 piecetable project 的 project 依赖 |
| piecetable | document-engine | 合并底层实现源码，保留 `x.github.module.piecetable` 包名与原有许可证/版权声明 |
| document-paging | document-paging | 保留为唯一页面缓存与 lease owner |
| paged-document-engine | document-paging | 合并分页 session/state machine 与请求编排 |
| document-io | document-io | 保留为独立 I/O 边界 |
| document-recovery | document-io | 合并恢复 journal/checkpoint；代码包仍按 recovery 子包隔离 |
| editor-model | editor-runtime | 合并 |
| editor-event | editor-runtime | 合并；保留 StateFlow/SharedFlow/Channel 语义与背压策略 |
| editor-command | editor-runtime | 合并 |
| editor-input | editor-runtime | 合并；平台输入适配与 command 执行仍分包 |
| editor-layout | editor-presentation | 合并 |
| editor-viewport | editor-presentation | 合并 |
| editor-rendering | editor-presentation | 合并 |
| editor-decoration | editor-presentation | 合并 |
| editor-search | editor-tools | 合并 |
| editor-diff | editor-tools | 合并 |
| editor-language | editor-language | 保留语言契约与 Grammar-Kit 生成配置 |
| editor-language-ats | editor-language | 合并 ATS/TSH adapter，保留独立包与 provider 生命周期 |
| editor-treesitter | editor-language | 合并 Tree-sitter runtime adapter；Native ABI/NDK 配置仍独立管理 |
| editor-analysis | editor-language | 合并轻量 resolver/router；未来分析索引实现按子包隔离 |
| editor-lsp-model | editor-lsp | 合并 |
| editor-lsp-client | editor-lsp | 合并 |
| editor-lsp | editor-lsp | 保留为同一模块内的 session/orchestration 层 |
| editor-compose | editor-core | 迁移并重命名为最终 Compose 集成模块 |
| sora-editor | sora-editor | 保留独立，不与 Compose Host 或语言分析实现合并 |

### 为什么这样合并

- **文档引擎合并**：`document-storage` 已通过 `api(project(":editor-core:piecetable"))` 直接暴露 Piece Table 类型；`document-model` 与 storage 紧密协作。将三者合并可消除人为拆分导致的内部类型跨模块暴露，同时仍用 package 层级区分 model/storage/piecetable。
- **分页独立**：分页 cache、lease、prefetch、eviction 与 paged session 生命周期高度相关，但不能与权威 Piece Tree 存储混为一谈。分页只缓存版本化窗口，不拥有文本真相。
- **I/O 与 Recovery 合并**：二者都围绕持久化生命周期、原子保存、checkpoint 与文件恢复；通过 `io`、`recovery` 子包隔离，不允许恢复日志替代 Undo/Redo。
- **Runtime 合并**：model/event/command/input 都属于编辑会话运行时，生命周期与版本协调一致；保留 API 契约与实现分离。
- **Presentation 合并**：layout/viewport/rendering/decoration 在同一帧与版本失效链路中协作，合并可减少大量仅用于传递内部布局模型的 Gradle 边界。
- **Tools 合并**：Search 与 Diff 都是文档快照消费者，依赖同一版本/坐标模型；不拥有文档存储。
- **Language 合并**：语言定义、Tree-sitter、ATS/TSH 和当前符号 resolver 都是语言能力提供链路；以子包和 provider interface 保持解析器与分析器边界。
- **LSP 合并**：三个模块均强依赖官方 LSP4J，client/model/session 生命周期高度耦合；合并为一个 module 不代表自行实现协议。
- **Sora 独立**：它包含大量上游源码，包名与兼容策略特殊，单独模块便于跟踪上游差异、许可证和升级；禁止把它的 CodeEditor/AndroidView 作为新 Compose 编辑器最终实现。

## 5. 合并后模块职责与依赖方向

### 5.1 依赖图

```text
editor-core (Compose Host / final embeddable editor)
  ├── editor-api
  ├── editor-runtime
  ├── editor-presentation
  ├── editor-tools
  ├── editor-language
  ├── editor-lsp
  ├── document-engine
  ├── document-paging
  ├── document-io
  └── sora-editor (仅限过渡/兼容能力，不作为最终渲染内核)

editor-runtime
  ├── editor-api
  ├── document-engine
  └── editor-presentation contracts (仅允许必要的 API 类型；避免反向依赖 Compose)

document-paging
  ├── editor-api
  └── document-engine

document-io
  ├── editor-api
  └── document-engine

editor-presentation
  ├── editor-api
  └── document-paging (仅消费有界、版本化窗口)

editor-tools
  ├── editor-api
  ├── document-engine (只读快照/事务接口)
  └── document-paging

editor-language
  ├── editor-api
  ├── document-engine (只读快照/坐标映射)
  └── 必要的 Tree-sitter/ATS Native runtime

editor-lsp
  ├── editor-api
  ├── document-engine (版本化文档映射/事务入口)
  └── Eclipse LSP4J

sora-editor
  └── 只暴露兼容适配能力；不得成为新 editor-api 的类型依赖
```

该图是目标方向，不表示当前所有依赖已经满足。合并实施时必须先读取现有每个 build.gradle.kts 的依赖，形成实际依赖图；不能仅凭目录名删除 project dependency。

### 5.2 不可破坏的边界

1. `editor-api` 不依赖 Compose、Android View、Sora、Tree-sitter Native runtime 或 LSP transport 实现。
2. Piece Tree 是唯一权威文本存储；不得新增第二个 Rope/Buffer。
3. Document Model 是逻辑文档 owner；Storage 只提供 Piece Tree 原语、快照与编辑能力。
4. Paging 不持有文本真相；页面不是独立文档。
5. I/O 不在大文件路径构造完整 `String`、`CharArray` 或 `ByteArray`。
6. Search、Diff、Language、LSP、Layout 均使用版本绑定快照/lease；异步结果必须检查 document revision。
7. 标准 LSP/JSON-RPC 唯一实现为 Eclipse LSP4J；禁止自制 framing、DTO、serializer 或 method registry。
8. 最终编辑器必须是原生 Jetpack Compose；`editor-core` 不得通过 `AndroidView` 包装 Sora CodeEditor。
9. Tree-sitter/ATS 语法事实不能冒充类型系统、完整项目索引或语义分析。
10. 所有 Android Library 继续使用根构建逻辑统一的 compileSdk/minSdk/targetSdk/NDK 版本，不在模块中重新硬编码版本。

## 6. 包结构与源码迁移约定

合并 Gradle 模块不要求把所有 Kotlin 源码改成同一个 package。建议在新模块中保留职责子包：

- `document-engine`: `document.model`、`document.storage`、`document.piecetable`
- `document-paging`: `document.paging`、`document.paged.engine`
- `document-io`: `document.io`、`document.recovery`
- `editor-runtime`: `editor.model`、`editor.event`、`editor.command`、`editor.input`
- `editor-presentation`: `editor.layout`、`editor.viewport`、`editor.rendering`、`editor.decoration`
- `editor-tools`: `editor.search`、`editor.diff`
- `editor-language`: `editor.language`、`editor.language.ats`、`editor.treesitter`、`editor.analysis`
- `editor-lsp`: `editor.lsp.model`、`editor.lsp.client`、`editor.lsp.session`

迁移规则：

- 保留公共包名、公开类型 FQCN 与二进制/API 兼容性，除非单独批准 API 变更。
- `piecetable` 原有 `x.github.module.piecetable` 包名不因 Gradle module 合并而批量重命名。
- 不复制旧实现，不从根目录历史 `editor/` 搬运源码。
- 生成源码（Grammar-Kit 等）继续放在各自 build/generated 目录并接入 SourceSet，不提交生成产物，除非项目现有规则明确要求。
- 合并时同步移动 `src/test`、`src/androidTest`、资源、manifest、consumer rules、ProGuard 文件、许可证和 NOTICE。
- 统一使用标准 Android Library 源码布局：`src/main/java` 或 `src/main/kotlin`，测试放入对应标准目录。

## 7. Gradle 与构建配置迁移

1. 先建立旧模块到新模块的依赖替换表，列出所有 `project(":editor-core:旧模块")` 引用。
2. 新建目标模块 build.gradle.kts，采用现有 convention plugin 与 version catalog。
3. 合并模块后，删除不再需要的跨模块 `api(project(...))` / `implementation(project(...))`，改为同模块包内引用；公共依赖暴露级别重新审查。
4. 将 `settings.gradle.kts` 中旧 include 替换为 11 个目标 include；不要同时保留旧路径别名长期双注册。
5. 更新 Version Catalog、Convention Plugin、测试任务、依赖替换、Composite Build 配置中对旧 project path 的引用。
6. 保留 `editor-language` 的 Grammar-Kit convention plugin 与生成任务；合并后验证 lexer/parser 生成任务仍自动挂接 Java/Kotlin 编译。
7. 保留 `piecetable` 当前 JUnit 5 JVM 测试配置与 Android instrumentation 配置；不能因并入 Android Library 而让测试引擎失效。
8. 保留 Tree-sitter/ATS 的 CMake、NDK、ABI、prefab/native packaging 约束；Native 版本统一由根 BuildConfig 提供。
9. `editor-lsp` 合并后保留 `org.eclipse.lsp4j` 和 `org.eclipse.lsp4j.jsonrpc` 正确的 API/implementation 可见性。
10. 检查 app、preview、tests、其他 composite build 是否直接引用旧模块；更新所有消费者后才删除旧目录。

## 8. 分阶段实施顺序

### Phase 0 — 冻结与基线记录

- 记录 main HEAD、settings include、每个模块的 Gradle 依赖、源码/资源/manifest/test 文件清单。
- 运行并记录现有可通过的模块级任务；当前失败任务单独记录，避免把历史失败误判成合并回归。
- 为 100 MiB 文档路径建立数据完整性与性能基线。

### Phase 1 — 低风险纯实现聚合

<badge color="success">源码迁移已提交，构建验证待执行</badge>

已在 `feat/editor-core-consolidation-phase1` 完成以下 Gradle project path 聚合，保留原 package/FQCN，并迁移生产源码、测试源码和模块级说明文件：

- `editor-lsp-model + editor-lsp-client + editor-lsp` → `editor-lsp`
- `editor-model + editor-event + editor-command + editor-input` → `editor-runtime`
- `editor-layout + editor-viewport + editor-rendering + editor-decoration` → `editor-presentation`
- `editor-search + editor-diff` → `editor-tools`

同时更新了 `settings.gradle.kts` 和 `editor-core-validation.yml` 中对应任务路径。当前阶段尚未运行 Gradle 编译/测试，不能标记为验证通过。

建议后续合并顺序：
- `editor-lsp-model + editor-lsp-client + editor-lsp` → `editor-lsp`
- `editor-model + editor-event + editor-command + editor-input` → `editor-runtime`
- `editor-layout + editor-viewport + editor-rendering + editor-decoration` → `editor-presentation`
- `editor-search + editor-diff` → `editor-tools`

每组完成后立即更新依赖引用并单独构建，不同时做 package rename。

### Phase 2 — 文档引擎收敛

- `document-model + document-storage + piecetable` → `document-engine`
- 将 `PieceTreeEditorDocument` 的 owner/transaction/history 责任最终落到 document-model 子包。
- 从 storage 移除 page fragment cache owner；将其并入 document-paging。
- 只保留一个权威 Piece Tree、一个版本链和一个 snapshot/lease 所有权体系。

### Phase 3 — Paging 与 I/O

- `document-paging + paged-document-engine` → `document-paging`
- `document-io + document-recovery` → `document-io`
- 验证页面 cache、lease、prefetch、eviction 与 recovery journal 不发生重复持有或资源泄漏。

### Phase 4 — Language 与最终 Compose 集成

- `editor-language + editor-language-ats + editor-treesitter + editor-analysis` → `editor-language`
- `editor-compose` → `editor-core`
- 保持 `sora-editor` 独立，逐步移除最终 Compose Host 对 Sora CodeEditor/AndroidView 的运行时依赖。
- 清理未注册的 `editor-ui`、`editor-view` 物理壳；`editor-view` 只保留退役记录，不重新注册。

### Phase 5 — 全局引用清理与验收

- 全仓搜索旧 Gradle project path、旧 module accessor、旧 namespace/resource 引用。
- 更新 README、架构图、开发计划、source map、CI matrix 和测试文档。
- 运行全部新模块 compile/test、app assemble、instrumentation 和 Native 构建。
- 通过下述验收门槛后才将模块收敛标记为完成。

## 9. 风险与控制

| 风险 | 影响 | 控制措施 |
| --- | --- | --- |
| API 类型从 `api` 变为 `implementation` | app/外部模块编译失败 | 对公开 ABI 做依赖可见性检查；消费者 compile fixture |
| 同名资源、Manifest、consumer rules 冲突 | 合并后打包或运行异常 | 合并前做资源/manifest/规则冲突清单；逐项合并而非覆盖 |
| Piece Tree / Paging 双重缓存 owner | 数据不一致、内存不可控 | 唯一 owner 规则；cache key 包含 documentId/version/range |
| 大文件意外全量解码 | OOM、GC 抖动 | 100 MiB heap/RSS 与 allocation profiling；禁止全量 String/ByteArray |
| Sora 依赖渗入公共 API | 架构锁定、Compose 无法替换 | Sora 独立模块；editor-api 禁止 Sora 类型 |
| LSP 自制协议实现残留 | 互操作性与协议兼容问题 | 合并后仍只使用官方 LSP4J |
| Grammar-Kit 任务断链 | 语言 lexer/parser 缺失 | 检查生成任务依赖、SourceSet、clean build |
| Native 配置丢失 | Tree-sitter 构建失败 | 保留 CMake/ABI/NDK 参数并验证各 ABI |
| 一次迁移范围过大 | CI 定位困难、回滚困难 | 按 Phase 分批提交，每批只改有限模块组 |

## 10. 验收标准

### 模块与依赖
- [ ] `settings.gradle.kts` 中活动 `:editor-core:*` project 数量为 11。
- [ ] 不存在旧模块 path 的残余引用或重复注册。
- [ ] 所有模块均使用统一 Android SDK/NDK convention。
- [ ] 依赖图无循环；API/implementation 暴露级别经审查。
- [ ] `editor-ui`、`editor-view` 不重新进入新架构。

### 编译与测试
- [ ] 11 个模块均完成 Debug/Release Kotlin/Java 编译。
- [ ] 所有 JVM unit tests、Android unit tests、instrumentation tests 按模块迁移后执行。
- [ ] Grammar-Kit lexer/parser 生成任务在 clean build 自动执行。
- [ ] Tree-sitter Native 各目标 ABI 构建通过。
- [ ] app assemble 与 APK 工作流完成；不能只以 Gradle sync 成功作为验收。

### 文档数据正确性
- [ ] 100 MiB 文件完整打开、编辑、撤销/重做、搜索、保存。
- [ ] 全局 64-bit UTF-8 byte offset 映射正确，跨页编辑与长行覆盖。
- [ ] UTF-8 多字节、UTF-16 surrogate、CRLF、LF/CR、BOM、final newline 与非法字节策略通过测试。
- [ ] 保存结果 byte-for-byte 符合无损策略；失败/取消不会破坏原文件。
- [ ] page/syntax/layout/snapshot/search cache 有明确预算与稳定淘汰行为。

### 性能与运行时
- [ ] 记录 100 MiB 文件的 Java Heap、Native Heap、RSS、打开/编辑/搜索/保存耗时。
- [ ] 无全文件 `String`、`CharArray`、`ByteArray` 物化。
- [ ] 并发 snapshot、stale result fencing、lease close、prefetch cancellation 与 recovery crash test 通过。
- [ ] Compose 输入/布局/绘制不依赖 Sora AndroidView 最终 Host。

## 11. 明确不在本次范围内

- 不重写 Piece Tree 算法或引入 Rope 替代实现。
- 不把 100 MiB 文档降级为只读或简单分页浏览。
- 不把页面切成多个独立 Document。
- 不改变 LSP4J 为自研 JSON-RPC。
- 不把 Tree-sitter/ATS 的能力夸大为完整语义分析。
- 不从根目录历史 `editor/` 复制或迁移旧编辑器实现。
- 不在模块收敛任务中同时进行大规模 package rename、UI 重构或功能扩张。
- 不把 `sora-editor` 上游源码无差别并入最终 Compose UI 模块。

## 12. 相关文档

- [Editor Core README](../../../editor-core/README.md)
- [Editor Core implementation inventory](../../../editor-core/IMPLEMENTATION_STATUS.md)
- [New Editor Architecture](NEW_EDITOR_ARCHITECTURE.md)
- [Editor Core comprehensive development plan](EDITOR_CORE_COMPREHENSIVE_DEVELOPMENT_PLAN.md)
- [Editor Core comprehensive source file map](EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md)
- [Editor API comprehensive plan](EDITOR_API_COMPREHENSIVE_PLAN.md)

---

**执行约束：** 本文件只定义模块合并方案。实际迁移必须从当前 main HEAD 重新审计依赖和文件清单，分阶段提交并逐阶段构建；不得因为本计划存在就宣称模块已完成合并。
