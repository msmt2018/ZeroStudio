# ZeroStudio Editor Intelligence & ATS Capability Roadmap

> **文档状态：未来开发规划 / 尚未代表功能已经实现**
>
> 本文用于汇总新编辑器未来可建设的编辑器能力、代码智能、静态分析、工程工具，以及 Windbell ATS / TSH 的扩展方向。它是功能路线图，不是当前完成度声明。每项能力在进入实施前都必须审计现有源码、公共 API、测试和设备验证状态。

## 1. 目标与范围

ZeroStudio 新编辑器的目标不应止步于文本输入和语法高亮，而应逐步形成面向 Android 的完整代码编辑与代码理解环境：

- 高性能、数据无损的文本编辑内核；
- 可扩展的多语言语法解析和语言能力系统；
- 基于语法事实、符号索引和语义解析的代码智能；
- 面向单文件、项目和模块的静态分析；
- 安全、可预览、可撤销的代码重构；
- 项目导航、搜索、差异比较和工程工作流；
- 可复用、可测试、与 UI 解耦的 ATS / TSH 语言基础设施。

本文中的功能按“能力域”规划。不是要求一次性实现所有功能，也不要求每项能力都拆成独立 Gradle 模块。模块归属必须遵循 [新编辑器架构与开发要求](NEW_EDITOR_ARCHITECTURE.md)，结合仓库当前 Gradle 结构确定。

## 2. 必须遵守的架构边界

1. 新编辑器从零设计和实现。根目录旧 `editor/` 源码、旧 API 和旧 View 实现均为 DEPRECATED，不得复制、迁移或包装后作为新实现。
2. 新公共契约由全新 `editor-api` 定义；`editor-core` 是新编辑器的集成与 Compose 控件入口，不应变成所有功能的单体模块。
3. 所有新编辑器 UI、工具栏、面板、弹层、手势和交互均使用 Jetpack Compose + Material 3；不以 Android View/XML 编辑器作为替代实现。
4. 文档存储、语言解析、索引、分析和协议层不得依赖 Compose UI 或 Activity。
5. 编辑器相关依赖与构建逻辑继续遵循 `composite-builds/build-deps/editor` 的既定入口约束。
6. 新 LSP 能力如未来实施，必须重新建立协议模型、JSON-RPC、客户端生命周期和编辑器适配层；不得恢复已经移除的旧 LSP 框架、旧设置入口或旧应用集成代码。
7. ATS、Tree-sitter Query、Oniguruma Regex 是不同概念。TSH 现有双管线边界必须保留：ATS 结构选择器 / 内嵌 Tree-sitter Query，以及独立可选的 Regex 管线。不得把它们混为一种语法，也不得引入 Monarch 或外部 `.scm` 高亮管线。
8. TSH 是高亮配置与运行时，不是完整语言服务器。Outline、Folding、符号索引、代码补全和跨文件语义分析应由独立的编辑器语言分析层实现，不能把这些能力描述为 TSH 已提供的功能。
9. 所有异步结果必须绑定文档版本、解析器/Grammar 版本和索引版本；过期结果不得覆盖新文档状态。
10. 每项能力必须区分 SPEC、SOURCE、WIRED、BUILD、TEST、DEVICE、PERF 状态。仅有设计或源码不等于端到端完成。

## 3. 编辑器基础能力（Editing Core）

### 3.1 文本编辑与输入

- 多光标与多选区：添加/移除光标、逐行多选、选中下一个相同词、所有匹配项选择。
- 矩形/列选择：适配代码缩进和表格文本；正确处理软换行与视觉行。
- 智能光标移动：按字符、词、语法 Token、逻辑行、视觉行、括号块和文档边界移动。
- 智能选区扩展：词、表达式、语句、括号块、函数体、类型声明和整行选择。
- 括号/引号匹配：配对高亮、跳转、选择内容、删除配对；支持语言配置和语法上下文排除。
- 自动闭合与 Surround：括号、引号、成对符号；支持选区包裹、跳过闭合符号和输入法组合态。
- 智能缩进：Enter、粘贴、自动缩进、缩进/反缩进、electric characters、on-enter rules。
- 空白字符与行尾控制：显示空格/Tab/换行、行尾空白检测、可控清理，不擅自改写文件。
- 行操作：复制行、移动行、删除行、合并行、拆分行、排序选中行、去重选中行。
- 注释操作：行注释、块注释、切换注释、连续选区注释。
- 输入历史：撤销/重做分组、合并连续输入、跨页事务和可恢复编辑日志。
- IME 健壮性：组合输入、候选词、硬件键盘、软键盘切换、焦点恢复和批量粘贴。

### 3.2 视口、布局与呈现

- 行号、相对行号、当前行高亮、缩进参考线和可配置 gutter。
- 软换行/不换行、长行横向滚动、视觉行与逻辑行坐标映射。
- 代码折叠占位、折叠范围嵌套、折叠状态恢复和折叠范围失效更新。
- 迷你地图（可选，必须有大型文档采样/降级策略）。
- 当前符号/当前作用域路径（Breadcrumb）。
- 诊断、搜索结果、Diff、断点和代码覆盖率等多层 Decoration。
- 字体、字距、行高、Tab 宽度、字体回退和等宽字体选择。
- 高对比度、动态颜色、明暗主题、屏幕阅读器和键盘可访问性。
- 可拖动分栏、面板尺寸记忆、底部工具面板和多窗格布局。
- 触摸设备的精确光标手柄、选择菜单、长按、双击/三击和边缘自动滚动。
- 大屏/折叠屏/分屏/横屏的自适应布局。

### 3.3 文档可靠性与大文件

- 100 MiB 完整文件打开、编辑、搜索、撤销/重做和保存。
- 64 位全局偏移、统一坐标转换和无损分页窗口缓存。
- Piece Tree / Piece Table / Rope / 高扇出持久化 B-Tree 的基准对比与结构演进。
- 多维聚合索引：字节、UTF-16 单元、行数、换行数和片段数。
- 超长行分段布局、跨页语法上下文和跨页编辑事务。
- 编码/BOM/非法字节处理、LF/CRLF/CR 保真和文件末尾换行保真。
- 流式读取、流式保存、文件描述符/映射文件/SAF 提供器适配。
- 崩溃恢复、自动保存、检查点、编辑日志和未保存文档恢复。
- 文件外部变更检测、冲突比较、重新加载与安全合并。
- 大文件模式：可配置关闭昂贵装饰、限制预览范围，但不得改变源文件内容或伪装成完整分析。

## 4. 代码导航与理解（Code Intelligence）

### 4.1 文件内结构理解

- Document Symbols / Outline：类、接口、对象、方法、属性、字段、构造函数、区域和嵌套声明。
- Symbol Breadcrumb：当前类、方法、Lambda、作用域路径。
- 语法感知选择与范围：表达式、语句、参数、声明和代码块。
- Folding Range：根据语法结构生成折叠区间；由语言分析层提供，不由 TSH 高亮模块承担。
- 结构视图与成员列表：按访问级别、类型和名称排序/过滤。
- 文件内符号快速跳转和按名称过滤。

### 4.2 项目级符号导航

- Go to Definition / Declaration：跳转到定义或声明。
- Find All References：查找所有引用，支持读/写引用分类。
- Find Implementations：查找接口/抽象类实现。
- Type Hierarchy：父类、子类、接口和实现树。
- Call Hierarchy：Incoming / Outgoing 方法调用层级。
- Workspace Symbol Search：跨模块、跨目录符号搜索。
- Go to Super / Override：跳转父类方法及重写实现。
- Related Symbols：字段、属性、构造函数、扩展函数和伴生对象关联。
- Symbol Usage Preview：跳转前展示上下文和引用位置。
- Class Import Dependency：以单个 Class 为中心的导入、引用、调用、继承和依赖分析，详见 [Class Import Dependency 计划](CLASS_IMPORT_DEPENDENCY_PLAN.md)。

### 4.3 代码上下文辅助

- Hover：类型、文档注释、签名、可见性和来源信息。
- Signature Help：参数列表、当前参数、高亮重载候选。
- Inlay Hints：参数名、推断类型、返回值/链式调用提示、隐式转换提示（以语言能力为准）。
- Code Lens：引用数量、实现数量、测试入口、运行/调试入口。
- Semantic Tokens：在语法高亮之上提供解析器/语言服务确认的语义分类；不得把语义 Token 与 TSH 词法/语法 Capture 混为一谈。
- Context Actions：根据当前语法节点和符号提供操作。
- Quick Documentation：本地文档、源码注释和依赖库文档入口。

## 5. 代码分析能力（Code Analysis）

### 5.1 诊断与静态检查

- 语法错误与缺失节点诊断，包含精确范围和错误恢复状态。
- 未使用 Import、未使用变量、未使用成员和不可达代码检测。
- 未解析符号、歧义符号和缺失依赖诊断。
- 类型不匹配、参数数量不匹配、不可见成员访问等可由语言语义层确认的问题。
- 空安全/Nullability 风险和平台类型边界提示。
- 潜在资源泄漏、异常路径、危险 API 使用和线程/协程误用规则（需有明确规则来源和误报控制）。
- 复杂度指标：圈复杂度、嵌套深度、方法长度、依赖数量和耦合度。
- 重复代码/相似代码检测（可选，必须控制大项目成本）。
- TODO / FIXME / HACK / XXX 索引与任务列表。
- 诊断分级、抑制规则、忽略配置、基线文件和按目录/模块过滤。
- 每条诊断保存来源、规则 ID、版本、证据范围和修复可用性。

### 5.2 项目与架构分析

- Class Import Dependency：类级上游/下游依赖。
- Package Dependency：包级依赖图与包间循环依赖。
- Module Dependency：Gradle 模块依赖、API/Implementation 边界和依赖方向。
- Import Graph：显式导入关系与实际符号引用关系分开统计。
- Call Graph：方法调用图，明确动态分派、重载和未解析调用。
- Inheritance Graph：继承/实现关系及循环/异常层级检查。
- Dependency Cycle Detection：类、包、模块多个粒度的环路检测。
- Change Impact Analysis：根据变更符号、引用、调用和依赖边估算影响范围。
- Dead Code / Dead Reference：无引用声明、无效依赖和不可达代码候选。
- API Surface Analysis：公共 API 变化、可见性变化和兼容性风险。
- Architecture Rules：分层依赖约束、禁止依赖规则和模块边界校验。
- Snapshot / Diff：保存分析快照并比较依赖边、诊断和符号变化。

### 5.3 安全与质量分析

- Secret / Credential Pattern Scan：疑似密钥、令牌和凭据的本地检测。
- Dangerous API Usage：按语言/平台规则检测高风险 API 调用。
- Permission / Manifest Consistency：Android Manifest、权限与源码使用关系分析。
- WebView / Intent / IPC / Exported Component 静态规则。
- Dependency Risk Overview：已声明依赖、版本和许可证信息的本地可见性；漏洞数据源需单独接入并注明更新时间。
- Suppression Audit：忽略规则、抑制注解和基线变化审计。
- 分析结果必须提供规则依据、置信度和误报处理方式；不能把启发式扫描冒充完整安全审计。

## 6. 重构与代码操作（Refactoring & Code Actions）

- Rename Symbol：跨文件、跨模块符号重命名，先解析引用再生成编辑事务。
- Extract Method / Function：提取方法/函数并推导参数、返回值和作用域。
- Extract Variable / Constant：提取变量、常量和表达式。
- Inline Variable / Method：内联变量或方法，检查副作用和引用。
- Move Class / File / Package：移动类型、文件或包并更新引用。
- Change Signature：修改参数、返回值或可见性并更新调用点。
- Pull Up / Push Down：在继承体系中移动成员。
- Implement / Override Members：生成接口实现或重写方法。
- Generate Constructor / Getter / Setter / equals / hashCode / toString：按语言惯例生成成员。
- Organize Imports：去重、排序、删除未使用导入、修正别名冲突。
- Convert Anonymous Class / Lambda：仅在语言语义与版本支持时提供。
- Safe Delete：删除前列出引用、继承、反射/动态注册等无法完全静态确认的风险。
- Convert Java / Kotlin Constructs：受控的语法转换，不以简单文本替换实现。
- Quick Fix：为诊断提供局部修复和批量修复。
- Preview Changes：所有多文件重构先展示 diff、受影响文件和解析不确定项。
- Atomic Workspace Edit：多文件编辑具有版本校验、事务、失败回滚和撤销能力。

## 7. 搜索、比较与版本控制

- 全项目全文搜索：增量索引、正则、大小写、整词、路径过滤和结果分组。
- 结构化搜索：按语法节点/符号模式查找，而不是只匹配文本。
- Replace in Files：多文件替换预览、冲突检查和原子应用。
- Search History：历史查询、收藏查询和工作区范围记忆。
- Diff：行级、词级、字符级和语法结构 Diff。
- Three-way Merge：共同祖先、当前版本和外部版本三方合并。
- Merge Conflict Editor：冲突块导航、逐块接受/编辑和结果预览。
- Git Integration：状态、分支、提交历史、暂存/取消暂存、提交差异、Blame 和变更文件导航。
- Hunk 操作：按行块暂存/撤销，编辑器内显示变更标记。
- 文件比较、目录比较和跨版本符号/依赖差异。
- 大文件搜索/Diff 使用流式和分块算法，避免全文复制。

## 8. 工程工作流与开发辅助

- 项目文件树、模块树、包视图和最近文件。
- Gradle 项目模型读取：模块、source set、依赖、变体和任务信息。
- Build / Test / Lint Task Explorer：任务发现、执行、取消、日志和结果归档。
- 运行配置：应用、单元测试、仪器测试和自定义命令入口。
- Problems 面板：诊断、构建错误、测试失败统一归档并可跳转源码。
- Terminal / Task Integration：与终端任务状态、输出和源码位置建立关联。
- Snippets：语言作用域、占位符、变量、Tab 导航和用户片段。
- Templates / File Generators：按项目模板生成文件、类、接口、测试和配置。
- API / Library Browser：依赖库类、成员、文档和源码导航。
- Test Explorer：测试发现、运行、失败重试和覆盖率可视化。
- Debugger Integration：断点、变量、调用栈和编辑器行位置联动；与调试器模块解耦。
- Code Coverage Overlay：测试覆盖率映射到版本化 Decoration。
- Documentation Preview：Markdown、HTML、KDoc/Javadoc 预览；预览不得阻塞编辑会话。

## 9. 桌面端代码编辑器、文本编辑器与 IDE 路线

桌面端不是简单放大 Android 页面，也不是把 Android UI 原样搬到桌面窗口。规划目标是在共享文档内核、语言基础设施、符号索引和分析引擎的前提下，建设面向 Windows、Linux、macOS 的桌面代码编辑器与 IDE 工作台。桌面端可以采用独立宿主和桌面交互层；具体 UI 技术、打包方式和平台支持矩阵须在实施前结合仓库技术栈评估，不在本计划中预先锁定未经验证的框架。

### 9.1 桌面文本编辑器体验

- 原生桌面键盘操作：快捷键体系、可配置 Keymap、快捷键冲突检测、命令搜索和快捷键提示。
- 鼠标与触控板：精确光标定位、双击/三击选择、矩形选择、拖放文本、多选区、滚轮与触控板平滑滚动。
- 多窗口与多编辑组：标签页、分屏、垂直/水平编辑组、跨窗口文档移动、窗口状态恢复。
- 工作区布局：可停靠/浮动/隐藏面板、分栏尺寸记忆、布局预设、面板快速切换。
- 高级编辑：多光标、列编辑、智能选择、代码块移动、批量编辑、宏/命令录制（评估）。
- 导航：最近文件、最近位置、跳转历史、符号导航、面包屑、文件/符号/命令统一快速打开。
- 大型文本文件：复用 100 MiB 无损分页文档内核，支持超长行、十六进制/文本模式切换（独立能力评估）、流式搜索和低内存 Diff。
- 文件可靠性：文件监视、外部修改提示、编码检测、BOM/EOL 保真、文件锁/并发写入处理、原子保存和崩溃恢复。
- 编辑体验配置：字体与连字、缩进、软换行、空白显示、 minimap、行号、主题、项目级/全局配置和可导入导出的配置档案。

### 9.2 桌面 IDE 工作台与项目管理

- Project / Workspace：多项目工作区、项目切换、项目级设置、工作区信任状态和最近项目。
- 文件与资源视图：文件树、包视图、模块视图、资源视图、隐藏文件过滤、文件操作和批量重命名。
- 多面板工作台：Project、Structure、Search、Problems、Terminal、Build、Run、Debug、Tests、Git、Services 等面板。
- 面板系统：可停靠、浮动、分组、拆分、自动隐藏、恢复默认布局和跨显示器窗口管理。
- 项目模型：Gradle 多模块、source set、变体、依赖图、任务图、构建配置和同步状态。
- 运行配置：应用、命令行程序、测试、任务和自定义启动配置；支持环境变量、参数、工作目录和配置模板。
- 构建系统：Gradle Wrapper 优先、任务发现、增量构建、并行任务、取消、构建日志、问题定位和构建结果归档。
- 测试工作台：测试发现、运行/调试、过滤、失败重跑、测试树、历史结果和覆盖率。
- 终端：集成终端会话、多个 Shell、工作目录联动、任务输出跳转、终端配置和进程生命周期管理。
- Git：分支/提交/暂存区/变更列表、Diff、Blame、交互式暂存、冲突解决、提交编辑器和历史浏览。
- 资源与依赖浏览：类/成员、源码/Javadoc、依赖版本、许可证和依赖冲突视图。

### 9.3 桌面代码智能、索引与分析

- Workspace Index：文件清单、文件类型、模块归属、语言识别、排除规则和文件变更监听。
- Symbol Index：Class、Interface、Object、Function、Method、Field、Property、Constructor、Package、Module 等声明索引。
- Reference Index：读/写引用、调用点、继承/实现关系、导入关系和来源范围。
- Search Index：文件名、路径、全文、符号、TODO、字符串资源和可配置索引范围。
- Incremental Indexing：文件保存/外部变更/分支切换后按依赖失效范围增量更新；支持取消、限流、后台优先级和索引状态展示。
- Persistent Index：可恢复的磁盘索引、Schema 版本迁移、内容哈希、项目身份、缓存清理和损坏重建。
- Language Intelligence：Definition、References、Implementations、Call Hierarchy、Type Hierarchy、Hover、Signature Help、Completion、Inlay Hints、Code Lens、Semantic Tokens。
- Project Analysis：Class/Package/Module/Call/Inheritance 图、循环依赖、耦合度、变更影响、死代码候选、API Surface 和架构规则。
- Diagnostics：语法、语义、构建、测试、依赖、安全和质量诊断统一 Problems 模型，支持分组、过滤、抑制、基线和源码跳转。
- 大型工作区：按需索引、分层索引、冷热数据、部分项目加载、索引预算、低优先级后台任务和可观测进度。
- 索引正确性：所有索引项关联文件版本/内容哈希/语言版本；过期索引不能作为确定性导航或重构依据；重命名、移动、删除和分支切换必须正确失效。

### 9.4 桌面重构、代码质量与工程分析

- 跨文件/跨模块 Rename、Move、Extract、Inline、Change Signature、Organize Imports 和 Safe Delete。
- 重构预览：文件变更清单、Diff、符号解析置信度、动态引用风险和用户确认。
- 代码质量：复杂度、重复代码、依赖耦合、可维护性指标、TODO/FIXME 统计和规则趋势。
- 安全检查：密钥扫描、危险 API、配置/权限一致性、依赖风险和规则抑制审计；明确规则来源、置信度和误报路径。
- 架构治理：模块依赖白名单/黑名单、分层约束、包边界、循环依赖门禁和 CI 报告导出。
- 批量操作：批量修复、批量格式化、批量导入整理、批量文件操作和可回滚事务。
- 报告：分析快照、基线对比、依赖变化、质量趋势、构建/测试结果和可导出的 HTML/JSON 报告。

### 9.5 桌面平台架构与跨端复用

- 共享层候选：文档模型/存储/分页/IO、编辑命令、语言适配、ATS/TSH、符号模型、索引引擎、分析规则、Diff 和重构事务。
- 平台层隔离：文件系统与文件监视、进程/PTY、终端、剪贴板、快捷键、窗口/多屏、系统菜单、文件对话框和打包更新。
- UI 层隔离：桌面工作台布局、鼠标/键盘交互与 Android 触控交互分别实现；共享状态和领域 API，不强行共享不合适的交互控件。
- 索引服务：后台工作队列、并发限制、取消、优先级、公平调度、资源预算和可恢复任务状态。
- 插件/扩展边界：命令、语言支持、分析规则、工具窗口、项目视图和任务提供器的版本化扩展契约；权限与隔离机制需单独设计。
- 多进程/语言服务：语言服务或索引进程崩溃时可重启，不应破坏文档缓冲区；协议层必须定义超时、取消、版本校验和错误恢复。
- 平台适配矩阵：Windows、Linux、macOS 的文件路径、大小写敏感、符号链接、权限、换行、PTY、终端、快捷键和打包差异。
- 桌面发布：安装包、便携包、自动更新、签名/校验、崩溃日志、诊断包和版本回滚；具体发行渠道后续确定。

### 9.6 桌面端实施与验收

1. 先完成共享内核边界审计，确认 Android 与桌面可共用的纯 Kotlin/Native/平台无关部分。
2. 建立桌面技术验证：窗口、菜单、文件对话框、快捷键、PTY、文件监视、多窗口和打包。
3. 实现单窗口文本编辑器，验证键盘/鼠标交互与 100 MiB 大文件目标。
4. 实现 Workspace、文件树、多编辑组和可停靠工具窗口。
5. 接入项目模型、持久化索引、增量符号/引用索引和全文搜索。
6. 接入诊断、依赖分析、重构、Git、Build、Test、Terminal 和 Debug。
7. 建立 Windows/Linux/macOS CI 与设备/系统测试矩阵，验证文件系统差异、快捷键、终端和索引一致性。

验收必须包括：大文件数据完整性；大型多模块项目索引正确性与重启恢复；保存/移动/删除/分支切换后的索引失效正确性；重构事务安全；长时间索引的内存/CPU 预算；多窗口和多显示器行为；三大桌面平台的构建、安装、升级和回滚。

## 15. Windbell ATS / TSH 扩展路线

### 9.1 ATS 公共语言前端

当前仓库资料明确区分 ATS 结构选择器、Tree-sitter 原生 Query 和 Oniguruma Regex；也明确指出当前引擎尚不能被描述为已经提供独立公开的 ATS Lexer、Parser、AST、Compiler 和 Lowering API。未来如需将 ATS 扩展为可复用语言，应按独立前端建设：

- ATS Grammar：定义 ATS 查询语言本身的语法，并使用 Tree-sitter grammar 解析 ATS 源文件。
- Lexer / Parser Contract：提供稳定、可测试的词法与语法 API，保留精确源码位置。
- ATS AST：表达 Selector、Node Pattern、Field Selector、Ancestor/Descendant、Sibling Constraint、Predicate、Capture、组合与否定条件。
- Semantic Analyzer：校验节点名、field、supertype、predicate 参数、capture 引用和语言 Grammar 兼容性。
- Compiler / Lowering：把 ATS AST 编译为可执行的 selector plan，不让执行热路径反复解释 DSL。
- Diagnostics：语法错误、未知节点/字段、无效 predicate、不可达规则、重复/冲突规则和性能风险提示。
- Formatter：ATS 源码格式化、稳定排序和规范化输出。
- Query Debugger：显示 selector 匹配路径、命中节点、失败条件和 Capture 来源。
- Query Playground：选择语言、输入源码、编辑 ATS、实时展示 AST/Capture/范围。
- Versioned Query API：版本化 AST、编译产物和 JNI/Kotlin 结果契约，支持向后兼容。
- Query Registry：规则包、命名空间、依赖、启用/禁用和覆盖层。
- Query Cache：以 Grammar ABI、ATS 版本、规则内容哈希和编译选项为键。

ATS 的公共前端属于独立能力建设，不代表当前 TSH 内部实现已经具备上述所有 API。第一阶段必须审计现有 ATS Selector / Compiler / Executor，复用有效实现并补齐边界。

### 9.2 ATS 选择器与执行引擎

- Selector Dispatch Index：按节点类型、supertype、field 和约束建立候选规则索引，避免无差别扫描所有规则。
- Predicate System：标准化文本、节点、祖先、字段、捕获关系等谓词；谓词必须有类型和参数校验。
- Structural Operators：逐步评估并实现祖先/后代、兄弟、邻接、范围和上下文约束。
- Capture Model：稳定的 Capture ID、名称、节点范围、来源规则和优先级。
- Rule Priority / Arbitration：明确同范围重叠、覆盖、组合、排除和声明顺序语义。
- Incremental Query：编辑后只重新计算受影响语法区域及依赖区域。
- Query Cancellation：支持取消、时间预算、节点访问预算和最大 Capture 数量。
- Query Explain：解释规则命中/未命中的原因。
- Query Optimization：预编译 predicate、字符串驻留、紧凑规则表、批量 Capture、arena/slab 分配。
- Grammar Compatibility Check：检查 Query 使用的节点、字段和 ABI 与目标 Grammar 的兼容性。
- Query Regression Suite：针对 Grammar 升级、ATS 编译器升级和规则修改运行 Capture 快照差异测试。

### 9.3 Tree-sitter 与语言 Grammar 基础设施

- Grammar Catalog：统一语言 ID、扩展名、别名、MIME、首行匹配和 Grammar 版本元数据。
- Grammar Capability Metadata：标注是否支持外部扫描器、超类型、注入、字段完整性和特定解析特性。
- Grammar Loader：按需加载、引用计数、Native 生命周期和卸载安全。
- Composite Grammar：支持多 Parser 语言及嵌套子 Grammar 的明确路由。
- Grammar ABI Audit：构建时检查 ABI、导出符号、节点/字段元数据和运行时兼容。
- Grammar Corpus Tests：使用官方 corpus、项目样本和错误恢复样本做解析回归。
- Grammar Upgrade Diff：升级 Grammar 后比较 AST、节点名、field、Query Capture 和解析性能。
- Language Injection / Embedded Language：单独建立宿主语法到嵌入语法的范围映射、嵌套 Parser 生命周期和增量失效模型；不能假定 TSH 当前已支持 injection。
- Error Recovery Diagnostics：将 ERROR/MISSING 节点转换为结构化解析状态，区分暂时输入不完整与真实语法错误。

### 9.4 TSH 配置与运行时

- TSH Language Profile Registry：语言 Profile 的加载、版本、依赖、覆盖和热更新。
- DSL Editor Support：TSH 自身的高亮、补全、悬浮说明、诊断、格式化和 Query Playground。
- Schema / Semantic Validation：检查未知字段、类型、重复声明、引用、Grammar 节点和 style 绑定。
- Transactional Reload：新 Profile 编译失败时保留最后一个有效版本，避免编辑器高亮突然失效。
- Incremental Reconfiguration：仅重建受影响规则，不无条件重解析文档。
- Capture Provenance：每条 Capture 保留来源规则、管线、优先级和 Grammar/文档版本。
- Renderer Contract：显式声明支持的颜色、字体、修饰、背景和装饰能力；未支持属性必须可诊断。
- Theme / Style Preview：切换 scheme 时只更新呈现，不触发无关的语法重解析。
- Rule Profiler：统计规则命中数、执行时间、扫描节点数、Regex 窗口和 Capture 数。
- Profile Compatibility Tests：Profile 对应 Grammar ABI、TSH DSL 版本和宿主 Renderer 能力。
- TSH Profile Package：可安装、校验、升级、回滚的语言配置包。

### 9.5 ATS / TSH 与更高层代码分析的分工

ATS/Tree-sitter 可以提供语法节点、字段、源码范围和结构匹配证据；它们不能单独证明跨文件符号身份、重载目标、类型推断或运行时调用目标。

建议统一采用分层数据流：

```text
Text Document / Piece Tree
          |
          v
Tree-sitter Parser / Incremental Tree
          |
          v
ATS + Tree-sitter Query + Optional Regex
          |
          v
Syntax Facts / Captures / Source Ranges
          |
          v
Language Adapter / Symbol Index
          |
          v
Symbol Resolution / Type & Call Analysis
          |
          v
Diagnostics / Navigation / Refactoring / Dependency Graph
          |
          v
Compose Editor UI
```

- ATS/Query 负责结构匹配，不承担完整编译器语义。
- Language Adapter 将 Java/Kotlin 等语言语法事实规范化。
- Symbol Index 管理声明、作用域、模块和符号身份。
- Symbol Resolver 结合导入规则、类型信息和构建模型解析跨文件引用。
- 更深的类型推断、重载决议和编译器诊断应接入相应语言分析器/构建模型；不能用类名字符串匹配替代。
- Regex 只用于适合文本模式的任务，不应取代结构解析或符号解析。

## 15. 语言能力与 LSP 未来接入

### 10.1 本地语法分析能力

优先由 Tree-sitter / ATS 和语言适配器实现低延迟、无需服务器的能力：

- 语法高亮和错误节点；
- Outline、Folding、括号匹配和语法感知选择；
- 基础符号索引、文件内导航；
- Import / Type Reference / Declaration 提取；
- 轻量级静态规则和本地结构搜索。

### 10.2 更深层语言语义

对 Java/Kotlin 等复杂语言，以下能力需要语言服务、编译器分析或完整构建模型支持：

- 准确类型推断和重载解析；
- 跨模块定义/引用；
- 完整 Rename 和多文件 Refactoring；
- 类型诊断、编译错误和 Quick Fix；
- 精确 Call Hierarchy、Implementations 和 Signature Help；
- Gradle source set、classpath、生成源码和依赖解析。

未来 LSP 架构可按以下边界重新建设：

- `editor-lsp-model`：协议数据模型和版本化类型；
- `editor-lsp-transport`：JSON-RPC、消息 framing、stdio/socket 传输；
- `editor-lsp-client`：Server 生命周期、初始化、能力协商、取消和重启；
- `editor-lsp-workspace`：Workspace/Document 同步、URI、版本和增量变更；
- `editor-lsp-adapter`：将 LSP 结果转换为新编辑器 API、诊断、导航和 Decoration；
- `editor-language-server`：按语言/工具管理 Server 安装、启动参数、环境和版本。

LSP 是可选语义增强，不应成为编辑器打开文件、基础编辑、语法高亮和本地导航的硬依赖。服务不可用时应明确降级能力，而不是让编辑器失去基本可用性。

## 15. 测试、性能与质量门槛

### 11.1 正确性

- UTF-8/UTF-16、代理对、组合字符、CRLF、超长行和非法输入。
- 多光标、IME、跨页编辑、撤销/重做、自动闭合和选择边界。
- ATS/Query/Regex 规则的正负样本、Capture 范围和优先级。
- 同名类、别名导入、静态导入、重载、嵌套类和混合 Java/Kotlin。
- 文件移动/重命名/删除后的索引更新和关系失效。
- 多文件重构的原子性、版本冲突、撤销和失败回滚。
- 解析错误、取消、Grammar 升级和后台任务竞态。

### 11.2 性能

- 首次解析、增量解析、ATS 执行、Query 执行、Regex、Capture 传输和 Renderer 分项计时。
- 100 MiB 低语法密度、语法密集文件、数百万行、超长行和大量小文件项目。
- 内存同时统计 JVM Heap、Native Heap、PSS、mmap 和可回收缓存。
- UI 主线程帧预算、滚动延迟、输入延迟和后台任务排队时间。
- 符号索引首次构建、单文件增量更新、引用查询和依赖图展开耗时。
- 大型关系图采用按需展开、分页和可视区域渲染。
- 所有性能对比必须使用相同输入、设备、结果完整性和测试步骤。

### 11.3 交付门槛

任何功能进入稳定状态前必须提供：
- 明确 API 契约和数据模型；
- 单元测试与语法/项目 fixture；
- Native/JNI 生命周期和错误路径测试（如适用）；
- Android 设备端端到端验证；
- 性能基线和回归阈值（如适用）；
- 解析不确定性、降级路径和用户可见状态；
- 文档、示例及版本兼容策略。

## 15. 推荐实施阶段

| 阶段 | 重点 | 主要交付 |
|---|---|---|
| Phase 0 — Audit | 审计当前新编辑器模块、ATS/TSH、Grammar 和测试 | 能力现状矩阵、缺口列表、重复实现风险 |
| Phase 1 — Editing Foundation | 文档模型、输入、视口、布局、渲染、撤销/重做 | 可稳定编辑的 Compose 编辑器 |
| Phase 2 — Large Document | Piece Tree、无损分页、流式 I/O、恢复 | 100 MiB 完整编辑与保存验证 |
| Phase 3 — Language Foundation | Grammar Registry、Parser 生命周期、增量树、ATS/Query 接口 | 稳定的多语言语法基础设施 |
| Phase 4 — Local Intelligence | Outline、Folding、括号、文件内符号、语法搜索 | 无 LSP 依赖的本地代码理解 |
| Phase 5 — Project Index | 声明索引、引用索引、跨文件解析 | 定义/引用/实现导航基础 |
| Phase 6 — Dependency Analysis | Class、Package、Module、Call、Inheritance 关系 | Class Import Dependency 与项目依赖分析 |
| Phase 7 — Diagnostics & Refactoring | 诊断、Quick Fix、Rename、Extract/Move 等 | 可预览、可撤销的代码操作 |
| Phase 8 — LSP & Build Integration | 新 LSP 客户端、构建模型、测试/任务集成 | 深层语义与工程工作流 |
| Phase 9 — ATS/TSH Advanced | ATS 前端、优化器、调试器、Profiler、Profile 管理 | 可扩展的语言查询与配置平台 |
| Phase 10 — Quality & Ecosystem | Android 设备矩阵、性能、语言包、插件/扩展契约 | 稳定可扩展的 Android IDE 能力 |\n| Phase 11 — Desktop Foundation | 桌面宿主、平台适配、窗口/文件/终端能力验证 | Windows/Linux/macOS 桌面编辑器基础版 |\n| Phase 12 — Desktop IDE | Workspace、持久化索引、分析、重构、Git/Build/Test/Debug | 完整桌面 IDE 工作台 |

阶段可并行开展研究，但实现依赖必须遵循从文档/语法事实到符号/语义再到 UI 的顺序。不能先制作依赖图 UI，再用不可靠的文本匹配填充结果。

## 15. 明确不纳入当前基础路线的做法

- 不复用根目录旧 `editor/` 的源码或旧 API。
- 不恢复已移除的旧 LSP 框架、旧 LSP 设置和旧应用集成。
- 不使用 Monarch 作为 TSH 的高亮执行管线。
- 不依赖外部 `.scm` 文件作为 TSH 高亮规则来源；Tree-sitter Query 直接内嵌于 TSH 配置。
- 不将 ATS、Tree-sitter Query 和 Regex 混成一个未定义的“通用规则引擎”。
- 不让 TSH 负责完整 Outline、Folding、符号解析、补全或 LSP。
- 不仅凭简单类名、文本命中或 Import 行推断真实符号依赖。
- 不把启发式静态分析结果标记为编译器级确定结论。
- 不为追求功能数量而提前拆分大量空模块或引入循环依赖。
- 不以牺牲数据无损、跨页语义、编辑响应或结果完整性换取性能数字。

## 15. 与其他专项计划的关系

- [新编辑器架构与开发要求](NEW_EDITOR_ARCHITECTURE.md)：模块边界、Compose 规范、100 MiB 文档架构和实施基线。
- [Class Import Dependency 计划](CLASS_IMPORT_DEPENDENCY_PLAN.md)：单个 Class 的上游/下游依赖分析、符号解析和快照。\n- 本文第 9 节：桌面端文本编辑器、代码编辑器、IDE 工作台、索引与分析路线。
- `editor/core/lsp/`：新 LSP 体系的专项规划资料；实施时必须与本路线图中的新协议/传输/客户端边界保持一致。
- `editor/core/piecetable/`：Piece Tree / 大文档存储专项规划资料。
- `editor/core/editor/`：编辑器核心交互、输入、布局与渲染专项资料。
- Android Windbell Tree-sitter 仓库的 TSH DSL、重构和性能路线图：TSH/ATS 的具体 Native 与 Kotlin 实现依据。跨仓库复用前必须审计版本和实际源码状态。

---

**维护规则：** 本文是路线图，不是实现承诺或完成情况报告。每次开始一个能力域前，先核查现有代码和专项文档，标记已实现/部分实现/缺失/不适用，避免重复开发；任何能力只有在对应测试与设备验证完成后才能更新状态。
