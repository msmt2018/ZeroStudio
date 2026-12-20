# editor-language

`:editor-core:editor-language` 是 ZeroStudio 的**编程语言能力平台**：负责语言身份识别、Language Profile、能力描述、Provider 注册/路由、语言功能契约和结果校验。它为代码编辑器与 IDE 工程能力提供统一的语言扩展入口。

本模块不等同于语法高亮引擎，也不依赖 ATS 作为唯一技术路线。ATS 可作为一种结构查询 Provider，为代码折叠、Outline、结构导航、Text Object、内联候选和规则分析提供语法事实；编译器、Regex/Text、项目索引、元数据和自定义 Parser 也可以独立或组合提供语言能力。LSP 协议、客户端、服务器和对应 Provider/Adapter 源码全部归 `:editor-core:editor-lsp`，不得进入本模块。

**明确排除：TSH 引擎源码、TSH/ATS 高亮执行链、Highlight Capture、语法颜色/主题映射、LSP 协议/客户端/服务器/适配源码和最终绘制。** 这些实现不得迁入本模块。Tree-sitter/TSH Native 生命周期由独立引擎/适配边界管理；全部 LSP 相关源码统一归 `:editor-core:editor-lsp`；文档和 Piece Tree 归 document-engine；最终呈现归 editor-presentation。

## 设计文档

- [editor-language 完整架构、功能场景与开发计划](docs/editor-language-comprehensive-design.md)
- [editor-language 模块边界摘要](docs/editor-language.md)
- [ATS/TSH 适配边界说明](docs/editor-language-ats.md)

## 核心能力域

- Language Identity：LanguageId、扩展名/MIME/shebang 识别、别名和混合语言识别。
- Language Profile：语言版本、Grammar/工具链配置、项目覆盖和 Profile revision。
- Capability Model：Folding、Symbols、Navigation、Completion、Hover、Diagnostics、Formatting、Refactoring 等能力声明。
- Provider Platform：ATS、Tree-sitter、Compiler、Regex/Text、Index、Rule、Custom Provider 的注册、路由、组合和生命周期；LSP Provider 的实现不属于本模块。
- Structural Features：Outline、Folding、Delimiter、Text Object、结构导航、嵌入语言边界。
- Semantic Features：通过本模块允许的通用语义 Provider 契约接入补全、定义/引用、诊断、类型和重构候选；LSP 实现由 editor-lsp 独立提供并由宿主组合。
- Result Integrity：文档版本、语言配置版本、Provider provenance、范围、完整性、置信度、预算和取消状态。

## 当前实现状态

当前已有符号 Provider 路由实现 `DocumentSymbolResolverImpl`；它不代表完整语言平台已实现。Language Registry、Profile、Capability Router、通用 Provider SPI、ATS 结构 Provider、非 ATS Provider、嵌入语言路由和端到端宿主接线仍需按设计文档分阶段建设。

Grammar-Kit convention plugin 已配置，不等于已有 Grammar 输入或生成的语言语法。任何能力均需分别记录 SPEC、CONTRACT、SOURCE、WIRED、BUILD、UNIT_TEST、INSTRUMENTED、DEVICE、PERF 状态。

## 约束

- 复用 editor-api 的文档身份、版本、范围和快照契约；不重复定义文档真相。
- 不把 ATS 结构事实当作类型系统或跨文件语义结论。
- 不允许 TSH 高亮源码进入本模块。
- 不在 Provider 中直接修改文档或执行 UI 操作。
- 不在主线程执行解析、编译器或大型索引任务；LSP 任务及其调度由 editor-lsp 管理。
- 大文档使用版本稳定的有界快照/窗口，禁止默认整文件展开。
- 所有异步结果必须携带版本并拒绝过期结果。
- 保留迁移源码的许可证与来源声明。
