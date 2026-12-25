# ZeroStudio Gradle 通用 IDE 开发规划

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

## 8. 持续质量门禁

每个模块必须提供：
- API 契约测试。
- Gradle 9.9.4 真实构建集成测试。
- 最低支持 Gradle 版本与未来兼容测试（若产品声明支持）。
- 依赖边界和禁止依赖测试。
- 性能测试及大型工程测试样本。
- ART/JVM 运行环境测试（按实际执行位置）。

未运行的测试不得标记为通过。文档阶段不代表构建或 CI 已通过。
