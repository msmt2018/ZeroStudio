# gradle-dependency 模块职责

## 定位
依赖声明、配置、解析结果、组件、变体和 artifact 的 IDE 专项模块。

## 候选 SDK
优先使用 Gradle Tooling Models 和公开 API。gradle-dependency-management 等内部实现制品仅可在隔离 PoC 中研究，不默认作为 Android 客户端依赖。

## 职责
- Configuration、Dependency、Constraint、Platform、BOM 和 Variant 模型。
- Version Catalog、Dependency Substitution、Resolution Strategy。
- Repository、Artifact、Artifact Transform 和传递依赖路径。
- Dependency Locking、Dependency Verification 和版本选择原因。
- 依赖冲突、缺失、仓库错误和解析性能诊断。

## 不负责
不重新实现 Gradle dependency resolver；不自行解析仓库元数据替代 Gradle；不持有 Gradle 内部解析对象。

## 验收
依赖结果来源于真实 Gradle 模型；支持延迟加载；能解释版本选择和冲突原因。
