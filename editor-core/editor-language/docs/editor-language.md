# editor-language 模块边界摘要

## 定位

`:editor-core:editor-language` 是 ZeroStudio 的通用 **Language Intelligence Platform**。参考 IntelliJ IDEA 的 PSI/Resolve/Stub Index/Inspection/Refactoring，VS Code 的 Language Features/Extension API，以及 Android Studio 的 Android 工程语言场景，建设语言身份、结构/语义模型、能力目录、Provider 平台、代码智能、重构、索引契约、嵌入语言和扩展生态。

它不是单一 Parser 或 ATS 包装层。ATS 是可选结构事实来源；Compiler、Regex/Text、Schema、Index、Metadata、规则和自定义 Provider 均可提供能力。完整功能目录、应用场景、架构和阶段计划见 [完整架构设计](editor-language-comprehensive-design.md)。

## 责任范围

- Language Identity、Descriptor、Dialect、Profile、Language Configuration；
- Syntax/Structure Model、Grammar 元数据、增量解析契约；
- Symbol、Scope、Reference、Resolve、Type Facts、Import/Module；
- Capability Catalog、Provider SPI、Registry、Router、Scheduler、Lifecycle；
- Folding、Outline、Text Object、结构导航；
- Completion、Hover、Signature、Navigation；
- Diagnostics、Inspection、Quick Fix、Intention；
- Refactoring Analysis、Edit Plan、Formatting；
- Index/Workspace 语言侧契约；
- Embedded/Injected Language、Template、Schema、DSL；
- Snippet、Live/Postfix Template、Code Generation；
- Language Pack、Rule Pack、Provider Manifest 和扩展兼容性；
- 版本校验、缓存、取消、预算、指标和测试夹具。

## 严格排除

**TSH 高亮实现不属于 editor-language**，包括 Parser/Compiler/Executor/Native Runtime、Highlight Capture、高亮 Query 执行、颜色/主题映射和绘制实现。ATS 结构适配只能消费外部引擎的结构事实。

**所有 LSP 源码唯一归属 editor-lsp**：协议模型、LSP4J、JSON-RPC、Client、Server、Transport、会话、进程管理和 LSP Provider/Adapter。editor-language 不依赖 editor-lsp、不定义 LSP 专用 SPI/Provider/Adapter。宿主负责跨模块组合。

## 模块协作

- editor-api：文档身份、版本、范围、快照和坐标。
- document-engine / document-paging / document-io：文档存储、分页、文件 I/O 和事务。
- editor-runtime：命令执行、Edit Plan 应用、撤销和事务协调。
- editor-presentation：Folding、Inlay、Diagnostics、Completion 等 UI 展示。
- editor-lsp：独占全部 LSP 源码，由宿主组合。
- Android/Project modules：Gradle、Manifest、资源、Compose 和 Android 工程模型。
- TSH/Tree-sitter：外部结构引擎，独立适配，不迁入高亮实现。

## 开发与验收

先审计现有 `DocumentSymbolResolverImpl`、editor-api、Gradle 依赖和测试，再按完整设计 P0-P16 实施。SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INTEGRATION_TEST、DEVICE、PERF 分开记录；不以接口存在代替功能完成。
