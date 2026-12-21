# editor-language

`:editor-core:editor-language` 是 ZeroStudio 的 **PSI 级程序结构与语言智能平台（Program Structure & Language Intelligence Platform）**。长期目标是提供类似 IntelliJ PSI 的结构访问、语义分析、索引、引用、代码检查和安全重构能力。参考 IntelliJ IDEA / IntelliJ Platform、Visual Studio Code 和 Android Studio 的公开能力体系，面向代码编辑器、IDE、DSL、脚本、配置文件和工程语言场景提供长期语言基础设施。

它不是轻量 LanguageId/Profile 注册表，也不是单一 ATS 包装层，更不以“ATS → 自研 Parser → 自研 Analyzer”为默认路线。平台优先复用成熟 PSI、编译器和语义前端；Kotlin 优先评估 JetBrains 官方 Kt PSI + K2 Analysis API。目标覆盖语言身份与配置、语法/结构模型、符号/作用域/引用/类型事实、Capability Catalog、Provider 平台、代码智能、检查与快速修复、重构分析、格式化、索引契约、嵌入语言、模板和扩展生态。

## 设计文档

- [PSI 级语言平台长期战略、架构与重写路线](docs/editor-language-comprehensive-design.md)
- [模块边界摘要](docs/editor-language.md)
- [ATS 结构能力适配边界](docs/editor-language-ats.md)
- [进阶研究、架构深化与实施规划](docs/editor-language-advanced-research-and-planning.md)

## 参考产品能力

- **IntelliJ IDEA**：PSI/AST 思想、Resolve、Reference、Stub Index、Code Insight、Inspection、Intention、Quick Fix、Refactoring、Structure View、Language Injection、Live Templates。
- **VS Code**：Declarative/Programmatic Language Features、Completion、Hover、Signature Help、Navigation、Code Actions、CodeLens、Inlay Hints、Folding、Formatting、Snippets、Workspace Symbols 和扩展贡献模型。
- **Android Studio**：Android Project Model、Gradle、Manifest、资源、布局、Compose、Lint 和构建上下文；Android 专用实现由对应 Android/Project 模块提供。

## 核心能力域

- Language Foundation：Identity、Descriptor、Dialect、Profile、Language Configuration。
- PSI-like Program Structure：ProgramFile、ProgramElement、Visitor、Element Query、Declaration、Reference、Scope、Source Mapping。
- Semantic Model：Symbol、Scope、Reference、Resolve、Type Facts、Import/Module、Call/Type Hierarchy。
- Code Intelligence：Completion、Hover、Signature、Navigation、Inspection、Quick Fix、Refactoring、Formatting。
- IDE Features：CodeLens/Inlay 数据、Documentation、Templates、Code Generation、Structural Search。
- Workspace Intelligence：符号/引用/依赖索引契约、项目上下文和增量失效。
- Polyglot：Embedded/Injected Languages、Template、Schema、DSL。
- Extension Platform：Language Pack、Rule Pack、Provider Manifest、兼容性和安全卸载。
- Runtime Quality：版本一致性、缓存、取消、预算、可观测性和大文档性能。

## 严格模块边界

**不包含 TSH/Tree-sitter 高亮执行引擎、Highlight Capture、高亮缓存、语法颜色映射和绘制实现。** ATS 仅作为可选结构事实来源，通过独立适配边界提供结构能力。

**不包含任何 LSP 源码。** LSP 协议、LSP4J、JSON-RPC、Client、Server、Transport、会话、进程管理、LSP Provider/Adapter 全部唯一归属 `:editor-core:editor-lsp`。editor-language 不依赖 editor-lsp、不定义 LSP 专用 SPI；由上层宿主组合两个模块。

文档、Piece Tree、分页、文件读写、事务、UI 绘制、Android 工程模型和构建执行均由对应模块负责。

## 文件与文档边界

editor-language 不依赖 IntelliJ VFS，也不创建第二套文件系统。文件字节资源由 `:editor-core:document-io` 的 `DocumentProvider` 管理；编辑文本由 `:editor-core:document-engine` 管理；语言层只消费 `DocumentSnapshot`。

当前新增的 `ProgramFile` / `ProgramFileViewProvider` 是 PSI-facing 的单文档、单语言视图：
- 以 `DocumentSource` 保存原始 URI 身份，不要求本地 `File` 路径；
- 以 `DocumentId` + `DocumentVersion` 绑定文档快照；
- 通过有界 snapshot read 获取文本，不物化第二份完整文本；
- 由 view provider 持有并释放 snapshot lease；
- 不负责目录遍历、文件监听、文件读写、缓存或索引。

目录/工程范围查询由 Workspace/Project 层提供；跨文件索引由语言索引层提供。后续若某个 PSI 适配器需要 IntelliJ `VirtualFile`，只允许在隔离适配边界提供最小兼容对象，不得把 VFS 引入语言平台核心。

## 当前实现状态

当前已有符号 Provider 路由实现 `DocumentSymbolResolverImpl`，并新增了基于 `DocumentSnapshot` 的 `ProgramFile` / 单根 `ProgramFileViewProvider` 文件边界。该文件边界不等于 PSI-like Core 已实现；AST/ProgramElement、Visitor、Reference/Resolve、Scope、语义索引、Kotlin PSI/K2 Adapter 和重构能力仍待开发。Language Foundation、Capability Platform、Syntax/Semantic Model、各类真实 Provider、索引、重构、嵌入语言和宿主接线均需按完整设计分阶段开发。

Grammar-Kit convention plugin 已配置，不等于 Grammar 输入或生成语法已经存在。功能状态必须分别记录 SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INTEGRATION_TEST、DEVICE、PERF。

## 开发约束

- 复用 editor-api 的文档身份、版本、范围和快照契约。
- 不把 ATS 结构事实当作类型系统或跨文件语义结论。
- Provider 不直接修改文档或执行 UI 操作；修改通过 Edit Plan 交给 runtime/document transaction。
- 不在主线程执行解析、编译器或大型索引任务。
- 大文档使用版本稳定的有界快照/窗口，禁止默认整文件展开。
- 异步结果必须携带版本并拒绝过期结果。
- 不允许 editor-language 依赖 editor-lsp、editor-presentation、Android App 或具体 TSH Native 实现。
- 保留迁移源码的许可证与来源声明。
