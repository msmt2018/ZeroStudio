# ZeroStudio Gradle 通用 IDE 总体架构

## 1. 架构目标

本架构把 Gradle 集成划分为平台基础层和 Gradle 专项能力层。平台基础层提供稳定契约、事件、运行时、规范化模型、适配器和 UI；Gradle 专项层封装 Gradle 9.9.4 的具体 SDK、DSL、模型和扩展能力。

专项模块是职责边界，不代表每个模块都必须直接依赖一个同名 Maven 制品。每个模块必须明确其 SDK、API 稳定性、运行位置和输出契约。

## 2. 运行时角色

- IDE Host：Android 应用进程，负责 UI、生命周期和本地存储。
- Tooling API Client：创建 Connector、ProjectConnection、ModelBuilder 和 Launcher 的客户端运行环境。
- Gradle Client Runtime：Tooling API 所需的 JVM/类加载环境。
- Gradle Daemon：执行设置脚本、构建脚本、插件和任务的 JVM 进程。
- Worker/Toolchain Runtime：具体任务使用的 Java、Kotlin、Native 等工具链。
- Terminal Backend：按项目既有 proot/chroot/rootfs 方案提供外部命令环境；不是 Termux 的替代名称。

Tooling API client JVM、Gradle Daemon JVM、项目任务 Toolchain 必须分别建模。不能把它们合并为一个 Java 版本设置。

## 3. 架构分层

### 平台基础层

- tooling-api：ZeroStudio 自有稳定契约。
- tooling-event：类型化事件、进度和流协议。
- tooling-runtime：连接、执行、取消、生命周期、Workspace 和 TestKit 业务。
- tooling-model：平台规范化模型。
- tooling-adapter：SPI、通用 contributor 和技术 contributor。
- tooling-ui：Compose IDE 展示和交互。
- gradle-tooling：平台 facade、能力装配和组合根。

### Gradle 专项层

- gradle-core：Gradle 公共 API 的类型边界与公共能力封装。
- gradle-tooling-api：Tooling API 客户端 SDK 封装。
- gradle-build：Build、Settings、复合构建和生命周期能力。
- gradle-model：Gradle 模型读取、映射和来源信息。
- gradle-task：任务元数据、任务图和执行视图。
- gradle-dsl：DSL 通用抽象和脚本服务契约。
- gradle-kotlin：Kotlin DSL 前端和 Tooling Model 集成。
- gradle-groovy：Groovy DSL 前端和动态语义分析。
- gradle-declarative：Declarative DSL API、模型和 evaluator 适配。
- gradle-script：脚本 classpath、symbols、accessors 和索引。
- gradle-dependency：依赖管理模型与诊断。
- gradle-plugin：插件元数据、应用模型和开发工作流。
- gradle-diagnostics：Problems、失败原因和诊断聚合。
- gradle-cache：Build Cache 观察和可选扩展。
- gradle-extension：contributor 注册、发现和版本协商。
- gradle-compatibility：Gradle、插件、JDK、AGP 和 Kotlin 兼容矩阵。

## 4. 依赖方向

1. 平台公共契约不得依赖 Gradle SDK。
2. Gradle 专项模块通过适配器向平台模型和服务提供能力。
3. DSL 专项模块依赖 DSL 公共抽象，不依赖 UI。
4. UI 只依赖 facade、公共模型和事件，不创建 ProjectConnection。
5. Runtime 拥有连接与操作生命周期；Workspace 业务位于 tooling-runtime 的 workspace 包。
6. TestKit 业务位于 tooling-runtime 的 testkit 包；Gradle TestKit 测试依赖仅用于测试配置。
7. Technology contributor 只能增强模型，不得替换通用执行核心。
8. Gradle 内部实现组件不得穿透到 tooling-api、tooling-event 或 UI。

## 5. 数据流

工程导入：UI 发起导入请求 → facade → runtime 连接与模型查询 → Gradle 专项模型读取器 → adapter 贡献 → tooling-model 规范化 → Workspace 持久化 → 事件通知 UI。

脚本编辑：编辑器变更 → DSL 前端增量解析 → gradle-script 索引与 classpath → 符号解析和诊断 → 统一脚本服务结果 → 编辑器 UI。

任务执行：UI 发起执行请求 → facade → runtime launcher → Gradle Daemon → 输出/进度/任务事件 → tooling-event → UI；结果与失败统一归档。

## 6. 进程与类加载隔离

首先验证 Tooling API 在 Android ART 中的可行性。验证不能只看 DEX 或编译成功，必须验证依赖冲突、类加载、Connector 创建、Wrapper 发行版下载、Daemon 启动/复用、进程通信、模型查询、任务执行、取消和清理。

如果 ART 不可行，允许建立极薄 JVM client backend，仅承载 Tooling API client 和必要运行时边界。不得恢复旧式完整 JSON-RPC/Gson DTO 业务架构，也不得在客户端复制 Gradle 工程对象图。

Gradle 内部 SDK 如果需要运行在 Gradle Daemon 或专用 JVM，则通过对应进程侧适配，不应直接加载到 Android Host。

## 7. 模块拆分规则

只有在至少满足以下一项时才拆分独立 Gradle 子项目：依赖隔离、运行时隔离、API 稳定边界、独立测试矩阵、独立发布/演进节奏。仅仅因为 Maven 有一个 JAR，不足以创建一个子项目。

Workspace 和 TestKit 仍属于单一 tooling-runtime Gradle project 的包级业务区，不创建 runtime 子项目。技术适配器仍由单一 tooling-adapter Gradle project 承载；若未来需要独立模块，必须经过架构变更评审。

## 8. 失败隔离

- 模型读取失败不能阻断任务执行。
- 某个子项目配置失败不能抹掉其他成功项目的模型。
- 可选 DSL 模型不可用时退回通用脚本能力，并明确标记缺失能力。
- Android contributor 失败不能阻断 Java/Groovy/Kotlin 通用能力。
- 依赖模型加载失败不能伪装成空依赖树。
- 内部 SDK 不兼容时禁用对应能力，不影响 Tooling API 基础连接。
