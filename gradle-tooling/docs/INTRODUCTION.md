# ZeroStudio Gradle 通用 IDE 产品介绍

## 1. 产品定位

ZeroStudio Gradle 通用 IDE 是面向 Android 设备的 Gradle 工程开发、理解、诊断和管理平台。目标不是只封装 org.gradle:gradle-tooling-api，也不是重新实现 Gradle，而是把 Gradle 的构建执行能力、工程模型、DSL 工具链、依赖管理和扩展机制组织成完整 IDE 能力。

Gradle 仍然负责构建脚本求值、插件应用、依赖解析、任务图构建、任务执行和构建缓存。ZeroStudio 负责连接、理解、呈现、编辑、诊断、索引、扩展和管理 Gradle 工程。

## 2. 产品能力范围

### 2.1 工程导入与模型

- 导入单工程、多工程、复合构建和 included build。
- 获取 Build、Settings、Project、Task、Configuration、Dependency、Variant、Artifact、Repository、SourceSet 和 Toolchain 模型。
- 支持模型分阶段获取、增量刷新、局部失败恢复和模型来源追踪。
- 在未知插件或可选模型失败时保留通用工程信息。

### 2.2 构建执行与环境

- 使用 Gradle Wrapper 选择目标 Gradle 发行版。
- 管理 Gradle User Home、init scripts、属性、代理和环境变量。
- 管理 Tooling API client JVM、Gradle Daemon JVM 与项目任务 Toolchain，三者不可混淆。
- 执行任务、测试和自定义 BuildAction，提供输出、进度、取消和结果。
- 支持构建日志、任务事件、失败原因和恢复提示。

### 2.3 构建脚本 IDE

- 支持 Groovy DSL、Kotlin DSL 和 Declarative DSL。
- 支持语法分析、符号索引、引用解析、代码补全、导航、诊断、格式化和重构。
- 解析插件 classpath、脚本 classpath、隐式导入、Kotlin DSL accessors 和 Version Catalog。
- 对不同 DSL 使用独立前端，共享统一脚本语义与编辑器服务契约。

### 2.4 依赖与插件管理

- 展示依赖树、依赖来源、版本选择原因、冲突、约束、平台、变体和 artifact。
- 理解仓库、Version Catalog、BOM、Dependency Locking 和 Dependency Verification。
- 识别插件、插件版本、插件来源、插件能力和插件兼容性。
- 支持插件开发工作流及 Gradle TestKit 验证。

### 2.5 诊断、缓存和扩展

- 汇总构建、脚本、依赖、插件、工具链和环境诊断。
- 提供 Build Cache 状态、缓存指纹和可观测性能力。
- 提供可版本协商的 contributor SPI 和能力注册。
- 为 AGP、Kotlin、KMP、Java、Groovy、Scala、Spring、Native 和第三方插件提供可选适配。

## 3. 产品设计原则

1. Gradle 是构建事实来源；IDE 模型是带来源和版本的规范化快照。
2. Tooling API 是重要连接接口，但不是唯一的 IDE 能力来源。
3. 稳定公共 API 优先；内部实现仅通过隔离适配层使用。
4. 通用构建能力不得依赖某个技术适配器。
5. 任何可选 contributor 失败都不能破坏基础连接、通用模型和任务执行。
6. 大型依赖图和 artifact 数据必须按需加载、分页和缓存。
7. UI 不直接持有 ProjectConnection、Gradle 内部对象或可变构建模型。
8. 所有 Gradle 官方组件以 9.9.4 为统一目标版本，逐项验证实际制品和兼容性。

## 4. 非目标

- 不复制 Gradle 的构建引擎、依赖解析器或任务执行器。
- 不把 Gradle 内部实现类作为 ZeroStudio 公共 API。
- 不将 IntelliJ Platform SDK、PSI、DataNode 或其专有运行时直接引入 Android APK。
- 不通过一个长期远程 DTO/RPC 层复制整个 Gradle 对象图。
- 不承诺所有 Gradle 插件都能在 Android 设备上无条件运行；插件兼容性取决于其 JVM、操作系统、原生工具和外部环境要求。

## 5. 成功标准

用户能够在 ZeroStudio 中导入真实 Gradle 工程，查看结构和依赖，编辑并理解构建脚本，执行和调试任务，定位构建问题，检查插件与工具链兼容性，并通过扩展机制逐步增加技术支持。核心功能必须在没有 Android/Java/Kotlin 特定 contributor 的情况下仍可工作。
