# Gradle SDK 依赖与隔离策略

## 1. 版本统一

Gradle 官方 SDK 的目标版本统一为 9.9.4。所有 Gradle SDK version catalog alias 应引用同一个 gradle-tooling 版本键。第三方插件 SDK（例如 AGP、KGP）拥有自己的版本线，不得错误地强制设为 Gradle 版本。

## 2. API 稳定性分级

- Stable Public API：官方明确公开并承诺兼容的 API，可作为模块正式依赖。
- Incubating API：必须封装在内部接口后面，增加版本能力检测和降级路径。
- Internal Implementation：不属于稳定扩展契约，只允许隔离模块或 Gradle Daemon 侧 PoC 使用，不得进入公共契约。
- Third-party Public API：遵循供应方版本矩阵，独立管理。

## 3. 运行位置分级

- Android Host：只允许已验证可在 ART 运行、依赖闭包可控的组件。
- Tooling API Client JVM：承载连接客户端和客户端侧模型查询。
- Gradle Daemon：承载构建脚本、Gradle 插件、ToolingModelBuilder 及必要的 Gradle 内部扩展。
- Test Runtime：承载 TestKit、测试 fixtures 和兼容性验证。

每个依赖必须声明唯一主要运行位置。不得将 Daemon 侧实现误放到 Android Host。

## 4. 依赖方向

- tooling-api 不依赖 Gradle SDK。
- tooling-event 不依赖 Gradle 内部实现。
- tooling-ui 不依赖 Tooling API。
- gradle-tooling-api 是 Tooling API 类型的边界封装。
- gradle-kotlin、gradle-groovy、gradle-declarative 通过 gradle-dsl 暴露统一 DSL 服务。
- gradle-dependency 对外输出规范化依赖模型。
- Gradle 内部类型不得越过专项模块边界。

## 5. 版本目录

建议在根 gradle/libs.versions.toml 维护单一版本键：

[versions]
gradle-tooling = "9.9.4"

Gradle 官方组件的 libraries 条目使用 version.ref = "gradle-tooling"。不得为同一 Gradle 发行版重复创建不同版本键。

## 6. 依赖验证

每个依赖在合并前必须：
1. 从 Gradle 官方发布仓库解析指定版本。
2. 检查 POM、传递依赖、变体和字节码版本。
3. 检查是否依赖 Gradle 内部包或特定 Daemon classloader。
4. 检查 Android ART 或目标 JVM 的可运行性。
5. 运行模块单元测试和 Gradle 9.9.4 集成测试。
6. 检查与现有 SLF4J、Kotlin、AGP、KGP 依赖是否冲突。
7. 记录官方 API 文档和版本兼容范围。

## 7. 禁止事项

- 不得把 Gradle distribution 的内部 JAR 当作通用 Android SDK。
- 不得把 gradle-core、gradle-dependency-management 等内部实现制品无审计地引入 Host。
- 不得把 gradleTestKit() 放入生产依赖。
- 不得把完整 AGP/KGP 实现作为通用 Tooling API 客户端依赖。
- 不得把 Gradle SDK 类型泄漏到稳定平台接口。
