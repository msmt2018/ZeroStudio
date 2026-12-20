# ATS 结构能力适配边界（不包含 TSH 高亮实现）

本文说明 ATS/Tree-sitter 作为语言结构 Provider 时，与 `:editor-core:editor-language` 的协作边界。它不是 TSH 引擎源码迁移计划，也不授权把 TSH 高亮实现放入 editor-language。本文不定义 LSP 协议或 LSP Provider；全部 LSP 相关源码统一归 `:editor-core:editor-lsp`。

## 1. 定位

ATS 是一种基于语法树的结构查询技术。语言 Provider 可以利用 ATS 从语法树中提取结构事实，再将这些事实转换为编辑器或 IDE 功能，例如：

- Folding：函数、类、块、注释、区域的起止范围；
- Outline：声明名称、声明类型、父子结构和源码范围；
- Text Object：参数、表达式、语句、块和声明边界；
- Structure Navigation：当前/上一个/下一个语法结构；
- Import Analysis：导入声明、模块路径和别名；
- Rule Analysis：语法结构级规则命中；
- Inline Candidate：调用参数、声明、注解等候选锚点；
- Embedded Language：模板或宿主语言中的子语言区域。

ATS 只提供结构匹配证据。类型推断、重载决议、跨文件引用、符号绑定和重构安全性仍需要 Compiler、LSP、Workspace Index 或其他语义 Provider。

## 2. 严格禁止迁入 editor-language 的内容

以下内容不属于 editor-language 的职责，不得以“ATS 适配”名义合并进来：

- TSH Parser、Compiler、Executor、Native Runtime；
- Tree-sitter JNI/NDK 绑定、Parser/Tree 原生生命周期和内存管理；
- ATS/Tree-sitter Query 的语法高亮规则执行链；
- Highlight Capture 模型、捕获优先级和高亮结果缓存；
- TSH Semantic Style、颜色方案、主题映射；
- Highlight Capture 到 TextStyle/Decoration/Canvas 的绘制适配。

TSH/Tree-sitter 引擎继续由 Android-Windbell-TreeSitter 项目及其独立集成边界维护。editor-language 只定义中立的结构能力契约和结果模型，必要时由独立 Adapter 将外部引擎结果转换成这些契约。

## 3. 结构 Provider 的输入输出

输入至少包含：
- LanguageId、LanguageProfile revision；
- DocumentId、document revision；
- 有界、版本稳定的文档快照/范围读取器；
- Grammar ID/ABI 和 Provider 版本；
- 请求能力、范围、取消信号和资源预算。

输出至少包含：
- 全局文档坐标范围；
- 结构事实类型与可选名称/属性；
- Provider ID、Grammar/Profile/Document 版本；
- 结果完整性（完整/部分/预算截断）；
- 置信度与证据来源；
- 诊断、耗时和取消状态。

底层引擎坐标必须在 Adapter 边界统一转换到 editor-api 坐标。不得把 UTF-16、UTF-8 byte、Code Point 和行列坐标直接混用。

## 4. 增量与大文档要求

- 页面不是独立语法文档；结构范围必须保留全局坐标。
- Provider 通过版本化快照和有界窗口工作，不允许隐藏整文件 String/ByteArray。
- 编辑后按语法影响范围失效；无法可靠增量时执行受控重建。
- 过期结果必须丢弃，不能覆盖新文档版本。
- 对嵌套深度、节点访问量、规则执行时间和结果数量设置预算。
- 取消旧请求并限制并发；Native 资源释放必须等待 in-flight 请求结束。
- 语法树结构缓存与高亮 Capture 缓存必须分开所有权；本模块不创建高亮缓存。

## 5. 模块协作

| 参与方 | 职责 |
|---|---|
| `:editor-core:editor-language` | Language/Profile/Capability/Provider 契约、路由、结构结果校验 |
| Windbell TSH / Tree-sitter 外部引擎 | 语法解析、ATS/Query 执行和 Native 资源管理 |
| 独立 ATS Adapter | 将引擎结构事实映射到 editor-language 的 Folding/Symbol/TextObject 等 Provider 契约 |
| `:editor-core:editor-presentation` | 折叠区域呈现、Decoration、Inline UI 和绘制 |
| `:editor-core:editor-runtime` | 用户动作、编辑命令和文档事务协调 |
| `:editor-core:editor-lsp` | 独立实现全部 LSP 协议、客户端、Provider/Adapter、传输和服务器生命周期；与 ATS 结构适配无源码耦合 |

ATS Adapter 可以复用外部 TSH 的语法树与查询能力，但不能把 TSH 高亮管线作为 editor-language 的依赖前提；ATS Adapter 不承担 LSP 协议或服务器适配职责。若未来决定保留独立 Gradle Adapter 模块，应以实际依赖和维护成本为依据，不为历史名称创建空模块。

## 6. 依赖与版本

- 不添加第二套 Tree-sitter JNI 绑定。
- 不让 Regex native backend 成为 ATS-only Provider 的强制依赖。
- Grammar ABI、TSH/ATS DSL 版本和 Provider 版本必须参与兼容性检查及缓存键。
- Profile 加载失败时保留最后一个有效配置；不能让一个无效规则包使其他语言 Provider 全部不可用。
- 外部依赖的 API、许可证、ABI 和构建配置必须在实际迁移前审计。

## 7. 验收

- ATS 结构 Provider 能提供至少一种真实结构能力（如 Folding 或 Outline），而不是只证明高亮可运行。
- 结构结果经过版本、范围、坐标和预算校验。
- 跨页、超长行、深层嵌套、取消、Grammar 不兼容和 Native 失败路径有测试。
- 高亮相关实现仍位于独立边界，没有被复制进 editor-language。
- 设备和性能结论必须由对应测试提供，不以源码存在替代。
