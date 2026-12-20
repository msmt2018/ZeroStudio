# editor-language 模块边界摘要

## 定位

`:editor-core:editor-language` 是面向编程语言的能力定义、扩展和路由平台。它连接语言身份/配置与各类语言 Provider，为编辑器和 IDE 其他模块提供统一的 Folding、Outline、Navigation、Symbols、Completion、Diagnostics、Formatting、Refactoring 等能力契约。

本模块的核心不在于“实现一种高亮方式”，而在于让同一语言可以组合 ATS、Tree-sitter、Compiler、Regex/Text、项目索引、Schema、规则引擎和自定义 Parser 等不同技术实现。LSP 协议及其 Provider/Adapter 源码统一归 `editor-lsp`，不属于 editor-language 的 Provider 实现范围。

## 责任范围

- 语言身份、别名、文件匹配和语言识别；
- LanguageDescriptor、LanguageProfile、Profile 版本和配置覆盖；
- LanguageCapability 及依赖/可用性描述；
- Provider 注册、发现、能力路由、优先级、组合、取消和生命周期；
- 语言功能的输入输出契约、范围/版本校验、来源和置信度；
- 本地结构能力：Outline、Folding、括号匹配、Text Object、结构导航；
- 与语义能力有关的通用功能模型（Completion、Hover、Definition、References、Diagnostics、Formatting、Refactoring）；不定义 LSP 协议模型、LSP Provider/Adapter 或服务器交互契约；
- 混合/嵌入语言的父子语言范围和 Provider 路由；
- 语言 Profile、规则包和 Provider 扩展机制。

## ATS 的正确定位

ATS 是一种可选的语法结构查询技术，不是整个语言平台。它可以提取函数、类型、块、注解、调用和导入等结构事实，用于 Folding、Outline、符号提取、Text Object、结构导航、内联候选和规则分析。

ATS 结构匹配不能单独证明类型、重载、符号绑定、跨文件引用或重构安全性。上述能力应结合 Compiler、LSP、项目索引或其他语义 Provider。

## 严格排除的源码

**editor-language 不包含 TSH 引擎源码及其语法高亮实现**，包括：
- TSH Parser/Compiler/Executor/Native Runtime；
- ATS/Tree-sitter 高亮规则执行与 Highlight Capture；
- TSH 高亮缓存、颜色/主题映射；
- 高亮结果到 TextStyle/Decoration 的呈现实现。

外部 TSH/Tree-sitter 引擎通过独立适配边界提供结构事实。最终绘制归 editor-presentation；所有 LSP 协议、传输、客户端、Provider/Adapter、Server 生命周期和服务器进程源码统一归 editor-lsp。

## Provider 技术路线

| Provider | 可支持的能力 |
|---|---|
| ATS/Tree-sitter Structural | Folding、Outline、结构导航、Text Object、语法规则事实 |
| Regex/Text | 简单 DSL、标记、轻量结构和文本规则 |
| Compiler | 类型、编译诊断、精确符号、格式化和重构分析 |
| editor-lsp 外部能力（由宿主组合） | Completion、Hover、Definition、References、Diagnostics、Code Actions 等；实现源码不在本模块 |
| Project Index | 跨文件符号、引用、调用/继承关系和工程上下文 |
| Schema/Metadata | JSON/YAML/XML/SQL/API Schema 的验证、导航和补全 |
| Custom/AI Provider | DSL 或扩展功能；AI 结果需标记建议性和置信度 |

## 模块协作

- editor-api：唯一文档身份、版本、范围、快照和公共契约。
- document-engine/document-paging：文档存储和有界文本窗口。
- editor-runtime：命令、输入和用户动作执行。
- editor-presentation：折叠显示、Decoration、Inline UI 和绘制。
- editor-lsp：独占全部 LSP 协议模型、JSON-RPC、传输、客户端、Provider/Adapter、服务器进程及会话生命周期；editor-language 不依赖 editor-lsp。
- editor-core：宿主装配语言注册表、Profile 和 Provider。

## 依赖边界

`editor-language` 不依赖 `editor-lsp`，不定义 LSP 协议或专用 Provider SPI，也不包含 LSP Client、Server、Transport、JSON-RPC、LSP4J、进程管理和适配实现。需要将 LSP 能力用于编辑器时，由上层宿主（如 editor-core/App）同时装配 editor-language 与 editor-lsp，并在宿主集成边界完成能力映射；不得反向把 LSP 实现放回 editor-language。

## 当前状态

当前已有 `DocumentSymbolResolverImpl` 符号 Provider 路由实现；完整 Language Registry/Profile/Capability Router/Provider SPI 和各类真实 Provider 仍需分阶段实现。Grammar-Kit 插件配置不代表语言 Grammar 已经提供。请以完整设计文档中的阶段计划和验收定义为准。
