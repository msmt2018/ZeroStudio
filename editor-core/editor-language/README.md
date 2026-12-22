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

## 当前实现状态

当前已有符号 Provider 路由实现 `DocumentSymbolResolverImpl`；它不代表 PSI-like 平台已实现。PSI-like Core、Kotlin PSI/K2 Adapter、语义索引和重构能力仍处于规划阶段。Language Foundation、Capability Platform、Syntax/Semantic Model、各类真实 Provider、索引、重构、嵌入语言和宿主接线均需按完整设计分阶段开发。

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

## Reference 源码研究与 Android 原生平替开发规范

本节是本模块所有 Reference 源码研究、重构和平替开发的强制要求。它适用于 `reference/` 下指定的 IntelliJ PSI 相关源码，也适用于后续新增的参考实现。**Reference 是研究依据，不是生产源码来源；生产实现必须重新设计、重新编写，并属于 ZeroStudio 自己的包名、架构和运行时。**

### 1. Reference 的用途与禁止事项

对每一个指定的 Reference 源码文件，必须先阅读和理解其真实实现。研究范围不能局限于类名、注释或公开方法，还必须根据需要追踪其依赖类型、调用方、被调用方及相关协作组件。

必须研究并记录：

- 设计目的、职责边界、适用场景及其在整体 PSI/语言平台中的位置。
- 完整公开 API 契约：类型关系、方法、构造参数、泛型、返回值、可空性、异常和默认行为。
- 关键执行路径、算法、数据结构、状态转换、生命周期及资源释放规则。
- 与文件、文档、元素、引用、语言、解析器、项目、目录、索引和扩展系统之间的协作关系。
- 线程与并发语义、缓存策略、失效规则、取消行为、失败恢复及边界条件。
- 可观察的输入输出、错误行为和用户可见效果；必要时通过测试或调用链验证，而不是仅凭名称推断。

**严禁：**

- 将 `reference/` 中的文件移动到生产源码目录。
- 直接复制、改名、改包名或机械翻译 Reference 源码作为实现。
- 修改 Reference 文件来代替生产开发。
- 在生产实现中继续使用 `com.intellij.*` 作为 ZeroStudio 的实现包名。
- 仅创建同名空接口、占位类、简单转发层或不具备原始行为的“编译通过型”实现。
- 未检查 ZeroStudio 实际依赖 API 就臆造方法、类型、生命周期或线程语义。

Reference 只用于理解功能、行为、原理、架构和兼容契约。实现可以采用不同算法和内部结构，但必须实现对应的功能与外部可观察行为。

### 2. ZeroStudio 自有包名与实现归属

所有新开发的生产源码必须使用 `com.zerostudio...` 包名，并归属 ZeroStudio 自己的模块、API 和运行时。不得为了兼容 Reference 而把新实现放入 `com.intellij.*` 包。

包结构应按实际职责设计，例如：

```text
com.zerostudio.idea.editor.language
├── psi
│   ├── element
│   ├── reference
│   ├── manipulation
│   ├── navigation
│   ├── file
│   ├── directory
│   ├── documentation
│   └── runtime
├── parser
│   ├── api
│   ├── engine
│   ├── incremental
│   └── diagnostics
├── language
│   ├── registry
│   ├── substitution
│   └── provider
└── storage
    ├── properties
    └── cache
```

以上是职责划分示例，不是要求机械建立所有目录。最终包结构、模块边界和公共 API 必须依据 Reference 的实际职责、ZeroStudio 现有模块和依赖方向确定。禁止为了逐文件对应而制造不合理的类或包。

如果需要保留与原 PSI 概念相似的名称，应在 `com.zerostudio...` 命名空间中表达其职责；文档必须明确这是 ZeroStudio 自有实现，而不是 IntelliJ Platform API 或其二进制兼容实现。

### 3. 功能、行为与效果平替标准

每个平替实现必须达到功能级，而不是名称级或签名级对应。开发前应建立 Reference 行为清单，至少说明：

1. 输入条件和前置约束。
2. 正常执行流程及核心算法。
3. 输出结果和可观察副作用。
4. 状态变化、缓存与生命周期。
5. 异常、取消、并发竞争和资源释放行为。
6. 与关联组件的协作协议。
7. 原实现中需要保留的兼容行为，以及 Android/ZeroStudio 场景下必须调整的实现细节。

对外行为应尽可能与 Reference 一致；若由于 Android 平台、ZeroStudio 文档模型或安全边界必须改变行为，应在设计文档中明确记录原因、差异和迁移策略，不得静默改变契约。

不能只实现方法签名或返回固定值。注册、查找、优先级、范围映射、解析、导航、持久化、事件分发、缓存失效等功能，必须具备真实运行逻辑，并接入实际调用链。

### 4. Android / ART / Java 环境适配

生产代码的目标运行环境是 Android 系统及其内置 ART/Dex Java 运行环境，不是桌面 IntelliJ IDEA/JBR。设计和依赖选择必须核对项目实际的 Android Gradle Plugin、compileSdk、minSdk、Java/Kotlin toolchain、desugaring 和依赖版本，不能假设桌面 JDK API 在 Android 上可用。

优先合理使用 Android 平台能力：

- **Java 与运行时：** 使用目标 Android API level 实际支持的 Java/Kotlin API；对较新 Java API 核对 Android API level 和 desugaring 支持，不以本地 JDK 能编译作为 Android 可运行的证明。
- **文件与 URI：** 结合 Android NIO、`ContentResolver`、SAF URI、`DocumentFile` 和项目 VFS 抽象处理文件。不得假设每个文件都有普通路径，也不得将 SAF URI 强制转换成 `java.io.File`。
- **并发与任务：** 根据任务性质使用受管理的 Executor、线程池、Kotlin Coroutines/Flow 或项目已有调度设施；明确线程归属、取消传播、关闭和背压策略。不得在 UI 主线程执行解析、索引、磁盘 I/O 或大型计算。
- **缓存与内存：** 考虑移动设备内存压力，使用有界缓存、按需物化、合适的弱/软引用策略和明确的失效机制；不得无上限保留 PSI、AST、文本副本或快照。
- **持久化：** 按数据性质评估 SQLite/Room、文件存储和项目存储抽象；持久化键必须稳定，格式应考虑 schema/version 演进、损坏恢复和并发访问。
- **事件：** 可使用 Kotlin Flow、StateFlow、SharedFlow、Executor 或 ZeroStudio 自有事件协议；必须明确顺序、是否允许丢失、订阅生命周期、异常隔离和关闭语义。
- **UI 集成：** 与 ZeroStudio Compose/编辑器 UI 通过清晰的状态或数据协议协作；底层 PSI、Parser 和语言模型不得依赖 Compose 或 Android View。
- **平台能力：** 只有在确实需要平台能力时才引入 Android API；纯文本算法、语言模型和可复用协议应尽量保持平台无关，以便 JVM 单元测试和复用。

### 5. Maven / AndroidX / SDK 依赖选择

允许按实际需要引入 Android SDK、AndroidX、Maven Central 或其他可信仓库中的成熟依赖，但每项新增依赖都必须经过评估：

- 是否支持目标 Android API level、ART/Dex 和当前 AGP/Gradle。
- 是否与项目现有 Kotlin、Java、Compose、协程及其他依赖版本兼容。
- 是否存在重复实现、传递依赖冲突、体积或启动性能负担。
- 许可证是否允许 ZeroStudio 当前分发和使用方式。
- 是否持续维护、是否有安全公告、是否适合离线和移动端场景。
- 是否可以通过现有项目模块或 Android 平台 API 完成，避免无必要引入依赖。

依赖版本应集中管理在项目 Version Catalog 或既有依赖管理体系中。新增依赖时，必须同步更新相应的完整依赖声明和构建配置；不得只在源码中引用却遗漏 Gradle 配置。禁止引入 IntelliJ Platform、IDEA/JBR、桌面 UI、桌面服务容器或不适合 Android 的运行时依赖。

### 6. 与 ZeroStudio 现有架构的集成约束

实现前必须检查真实仓库源码、模块依赖和现有契约，不得臆造底层接口。至少遵守：

- Document/Snapshot/Transaction/Version 等 ZeroStudio 文档模型是文本数据的权威来源；PSI/AST 不得另行维护一份长期完整文本副本。
- 文档身份、版本、字节范围、字符偏移和编码必须遵守 editor-api 的实际契约；不得混用 UTF-8 字节偏移与 UTF-16 字符偏移。
- PSI/结构模型应支持延迟构建、按需访问和增量更新；大文件不得默认一次性展开为完整 AST/PSI 对象树。
- 解析、语义分析、索引和异步 Provider 结果必须携带文档/项目版本或等价的有效性标记；旧版本任务必须能取消或被拒绝，禁止过期结果覆盖新版本。
- 文件访问必须通过 ZeroStudio VFS/存储抽象兼容普通路径、SAF 和其他文件来源；不得把路径存在性当成文件身份。
- 注册表、Provider、监听器和服务必须定义注册冲突、优先级、线程安全、生命周期、卸载和资源释放行为。
- 修改文档必须通过 ZeroStudio 文档事务/Edit Plan 等正式入口；分析 Provider 不得私自写入文档或直接操作 UI。
- 保持模块依赖单向、边界清晰；`editor-language` 不得反向依赖 `editor-lsp`、`editor-presentation`、Android App 或具体 TSH Native 实现。LSP 能力归属 `:editor-core:editor-lsp`，由上层宿主组合。
- 不得为模仿 IntelliJ 服务体系而引入桌面 Application/Project 容器；应使用 ZeroStudio 已有运行时和依赖注入边界。

### 7. 单文件开发与验证流程

每个目标文件及其必要协作组件，按以下流程执行：

```text
Reference 源码及关联调用链研究
        ↓
功能 / API / 行为 / 生命周期契约提取
        ↓
ZeroStudio 现有源码、模块和依赖核对
        ↓
Android ART / 文件 / 并发 / 内存适配设计
        ↓
确定自有包名、组件边界和实现方案
        ↓
独立编写完整生产源码
        ↓
接入真实调用链及相关模块
        ↓
单元测试与 Reference 行为对照测试
        ↓
Android Gradle 编译、集成测试
        ↓
必要的真机验证、性能和内存测试
```

每批开发都必须记录文件清单、导出契约、依赖变化、已接线状态、测试结果和剩余工作。不得将“文件已创建”“接口已定义”或“源码可编译”描述为功能已完成。

### 8. 验收标准

每个平替组件必须分别检查以下维度：

| 维度 | 验收要求 |
|---|---|
| Reference 理解 | 已研究实现及关联调用链，行为和边界有依据 |
| 功能完整性 | 核心功能真实实现，不是空壳、固定返回或仅转发 |
| 行为一致性 | 正常、异常、边界、生命周期和可观察效果符合约定 |
| 实现独立性 | 生产代码由 ZeroStudio 独立编写，不复制/移动 Reference |
| 包名与依赖 | 使用 `com.zerostudio...`，不依赖 IntelliJ Platform 运行时 |
| Android 兼容 | 目标 ART/API level、Dex、存储和线程模型可用 |
| 架构集成 | 使用真实 ZeroStudio API，依赖方向和数据权威关系正确 |
| 测试 | 单元、行为对照、集成及适用的设备测试有实际结果 |
| 性能 | 检查大文件、内存、缓存、取消、并发和主线程阻塞 |

状态必须区分记录：`SPEC`（规格研究）、`CONTRACT`（契约确定）、`SOURCE`（源码完成）、`WIRED`（真实调用链接入）、`BUILD`（构建通过）、`UNIT_TEST`、`INTEGRATION_TEST`、`DEVICE`、`PERF`。没有对应证据时不得标记完成。

**最终目标：** 对指定 Reference 源码所提供的功能、行为和效果进行充分研究，在不移动、不修改、不复制 Reference 源码的前提下，使用 `com.zerostudio...` 自有包名和 ZeroStudio 自有架构重新开发；在保持功能与可观察行为一致的同时，针对 Android 系统、ART/Dex、Android 文件访问模型、移动设备资源约束及 ZeroStudio 实际模块体系进行合理重构，使实现能够在真实 Android 环境中运行、集成、测试和长期维护。

