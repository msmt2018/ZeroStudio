# ZeroStudio Gradle 通用 IDE 开发规划

## 0. 当前实现基线与执行原则

`gradle-tooling/` 已由根 `settings.gradle.kts` 纳管，Gradle 版本目录已统一到 9.9.4；当前模块仍以构建项目和职责文档为主，绝大多数模块没有业务源码。基线测试也不能据此判定成功：首次模块测试曾因 Gradle daemon 在本环境中异常退出而未完成。

开发按“契约先行、依赖成环、真实构建验收、再扩展产品能力”推进：

- 不机械生成或填充空模块；只有具备可验收行为时才开始实现。
- 平台模块不得暴露 `org.gradle.*`、AGP、KGP、Android 或 Compose 类型。
- Gradle 内部实现和内部制品只允许放在隔离模块或 Gradle Daemon侧使用。
- 每个交付必须包含最小 API、错误语义、契约测试和至少一个真实项目集成场景。
- 未完成 Android ART PoC 前，不得声称 Android Host 可以直接承载完整 Tooling API 运行时。

## 1. 规划约束

Gradle 版本基线统一为 9.9.4。开发规划按可验证能力推进，不以添加依赖数量作为完成标准。所有 SDK 在接入前必须核验官方制品、API 稳定性、运行位置、传递依赖和许可证/发布来源。

## 2. Phase 0：基线与 SDK 审计

交付：
- 核对 Gradle 9.9.4 官方发布仓库中所有候选制品。
- 建立 SDK 坐标、版本、POM 依赖、API 稳定性和运行位置清单。
- 将 Version Catalog 中 Gradle 基线从旧值统一到 9.9.4（作为实施任务，不在本设计文档提交中修改）。
- 完成 Tooling API 在 Android ART 的可行性 PoC。
- 明确 client JVM、Daemon JVM 和任务 Toolchain 的选择模型。
- 对内部 API 制品建立隔离策略。

验收：
- 所有准备接入的坐标均能从权威仓库解析。
- 每个依赖有明确消费者模块和运行位置。
- 不存在未经审计的 Gradle 内部实现依赖进入 Android Host 的情况。

## 3. Phase 1：连接与通用构建

模块：gradle-core、gradle-tooling-api、gradle-build、gradle-model、gradle-task、tooling-runtime。

交付：
- Wrapper-aware 连接与发行版管理。
- 工程层级、included build 和 task 模型。
- BuildLauncher、TestLauncher、BuildAction 执行。
- 输出、进度、取消和生命周期事件。
- 分阶段模型导入与部分失败保留。
- Workspace 快照、增量刷新和失效机制。

验收：
- 能导入真实多工程和复合构建。
- 模型导入失败与任务执行失败分离。
- 取消操作可及时传播且连接资源确定性释放。

## 4. Phase 2：DSL IDE

模块：gradle-dsl、gradle-kotlin、gradle-groovy、gradle-declarative、gradle-script。

交付：
- Groovy/Kotlin/Declarative DSL 文件识别与语法树。
- 脚本 classpath、插件 classpath 和隐式导入。
- Kotlin DSL accessors 与符号解析。
- 代码补全、导航、引用查找、诊断和格式化。
- 与 Version Catalog 和插件模型关联。

验收：
- 对真实项目脚本提供可解释的符号解析结果。
- classpath 不完整时报告缺失，不伪造补全。
- 编辑增量不会触发整个工程无界重建。

## 5. Phase 3：依赖与插件 IDE

模块：gradle-dependency、gradle-plugin、gradle-compatibility。

交付：
- Configuration、Dependency、Constraint、Variant、Artifact 和 Repository 模型。
- Version Catalog、BOM、Platform、Locking、Verification。
- 插件发现、版本来源、插件应用和能力注册。
- Gradle/JDK/插件/AGP/KGP 兼容性提示。

验收：
- 依赖树能解释版本选择和冲突原因。
- 插件失败与普通构建失败可区分。
- 兼容性结果包含规则来源和目标版本。

## 6. Phase 4：诊断、缓存与扩展生态

模块：gradle-diagnostics、gradle-cache、gradle-extension、tooling-adapter。

交付：
- Problems 和构建失败结构化归一。
- Build Cache 观测、缓存键/指纹诊断（仅使用受支持接口）。
- Contributor SPI、能力描述、版本协商和隔离执行。
- Java、Kotlin、KMP、Android、Groovy、Scala、Spring、Native 等适配。

验收：
- 单个 contributor 崩溃不影响通用构建。
- 扩展版本不兼容时可拒绝加载并提供原因。
- 缓存能力不依赖 Gradle 内部私有类。

## 7. Phase 5：IDE 产品化

模块：tooling-ui、gradle-tooling facade、tooling-model。

交付：
- 工程视图、脚本编辑服务、依赖视图、任务运行器、诊断中心。
- Loading/Empty/Error/Success 状态。
- 后台操作生命周期、持久化和恢复。
- 性能基准、设备兼容矩阵和端到端测试。

验收：
- UI 不直接操作 Tooling API。
- 大型工程按需加载模型。
- 后台执行可观察、可取消、可恢复。

## 8. 模块实施批次与优先级

### Batch A：基础契约与运行边界

优先模块：`tooling-api`、`tooling-event`、`tooling-model`、`gradle-core`。

交付：
- 定义不可变连接、构建、任务、模型、取消和诊断请求/结果类型。
- 建立错误分类、部分成功和能力缺失契约。
- 确认 Gradle 公共 API 与内部实现的编译边界。
- 为每个公共接口建立契约测试，禁止依赖 Gradle、Android 或 Compose 类型。

验收：
- 平台模块依赖方向通过静态架构检查。
- 基础模块能在 JVM 测试中独立构建。
- 错误、取消和不存在能力都能被调用方观察。

### Batch B：Tooling API 封装与单工程构建

优先模块：`gradle-tooling-api`、`gradle-build`、`gradle-model`、`gradle-task`、`tooling-runtime`。

交付：
- 实现 Wrapper-aware 连接配置、连接池、生命周期和确定性关闭。
- 封装 `ProjectConnection`、`ModelBuilder`、`BuildLauncher`、`TestLauncher` 和可支持的 `BuildAction`。
- 实现基础工程、工程层级、Settings、Task 和共享 IDE 模型映射。
- 实现输出、进度、取消和操作状态流。
- 在单工程、模块工程和多工程构建中验证模型导入与任务执行。

验收：
- 可以连接真实 Gradle 9.9.4 Wrapper 工程并导入项目及任务。
- 可以执行任务并接收结构化进度和输出。
- 取消后连接资源释放，模型失败与任务失败分别返回。
- ART 可行性结论在 PoC 中明确记录，未验证能力不得预设为可用。

### Batch C：工作区、诊断与缓存观测

优先模块：`tooling-runtime` 工作区/测试包、`gradle-diagnostics`、`gradle-cache`、`gradle-compatibility`。

交付：
- 在 `tooling-runtime` 内实现 Workspace 实体、快照、增量失效和持久化。
- 实现 Problems 与异常归一，不暴露 Gradle 具体对象。
- 接入 Build Cache SPI；内部缓存制品保持隔离和可选。
- 建立 Gradle、JDK、Wrapper、插件和 AGP/KGP兼容性规则。
- 建立真实工程 fixture 和兼容性矩阵。

验收：
- Workspace 不持有 live Tooling API 对象。
- 快照重建和增量刷新有稳定行为。
- 缓存诊断使用受支持接口，不依赖私有 Gradle 类型。
- 每条兼容性结论可以追溯到规则和目标版本。

### Batch D：DSL 与脚本 IDE

优先模块：`gradle-dsl`、`gradle-kotlin`、`gradle-groovy`、`gradle-declarative`、`gradle-script`。

交付：
- 按 DSL 类型实现脚本识别、符号与 classpath 查询抽象。
- 增量解析 Kotlin/Groovy/Declarative DSL；缺失 classpath 时明确报告。
- 提供补全、导航、诊断、格式化和脚本符号索引所需契约。
- 将 Version Catalog、插件和依赖模型关联到脚本位置。

验收：
- 至少使用真实 Kotlin DSL 和 Groovy DSL 工程验证符号解析。
- 解析失败不伪造补全结果。
- 单文件编辑不会触发无界工程重建。
- Declarative DSL 和特定内部类型只在隔离运行边界使用。

### Batch E：依赖、插件与技术适配

优先模块：`gradle-dependency`、`gradle-plugin`、`gradle-extension`、`tooling-adapter`。

交付：
- 实现 Configuration、Variant、Dependency、Constraint、Artifact 和 Repository 的规范化模型。
- 实现插件发现、应用、版本来源和 Contributor 能力协商。
- 在单一 `tooling-adapter` 项目中分包实现 Java、Kotlin、Android、KMP、Groovy、Scala、Spring 和 Native 等贡献器。
- 统一依赖冲突、插件失败和兼容性诊断输出。

验收：
- 可解释版本选择、冲突和锁定来源。
- 单个 Contributor 崩溃不影响通用模型导入。
- 不兼容 Contributor 可拒绝加载并返回原因。
- 适配器使用稳定接口，不泄漏内部实现类型。

### Batch F：UI 与端到端产品化

优先模块：`tooling-ui`、`gradle-tooling`。

交付：
- 建立项目视图、任务运行器、依赖视图、脚本入口和诊断中心。
- 建立 Loading/Empty/Error/Success 状态及操作恢复。
- 为 UI 提供不可变只读模型，只通过平台服务触发执行。
- 完成大型工程、复合构建、取消、恢复和低内存场景测试。

验收：
- UI 不直接持有或创建 `ProjectConnection`。
- 后台操作可观察、可取消、可恢复。
- 大型工程按需加载模型并具有性能基准。
- facade 不依赖 Activity、Service、AGP 实现或旧 Gson/JSON-RPC 传输。

## 9. 每批次交付流程

1. 通过依赖审计确认运行位置、API 稳定性和公开边界。
2. 定义公共契约和最小 fixture。
3. 实现隔离适配器，不暴露 Gradle/Android 内部类型。
4. 运行模块单元测试、architecture test 和真实 Gradle fixture。
5. 更新模块文档、SDK 清单和兼容性矩阵。
6. 只有验收项全部通过后，才进入下一批次。

## 10. 持续质量门禁

每个模块必须提供：
- API 契约测试。
- Gradle 9.9.4 真实构建集成测试。
- 最低支持 Gradle 版本与未来兼容测试（若产品声明支持）。
- 依赖边界和禁止依赖测试。
- 性能测试及大型工程测试样本。
- ART/JVM 运行环境测试（按实际执行位置）。

未运行的测试不得标记为通过。文档阶段不代表构建或 CI 已通过。
