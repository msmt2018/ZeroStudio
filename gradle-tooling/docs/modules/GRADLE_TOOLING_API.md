# gradle-tooling-api 模块职责

## 定位
封装 org.gradle:gradle-tooling-api:9.9.4，为 tooling-runtime 提供受控的 Tooling API 客户端能力。

## 职责
- Connector、ProjectConnection、ModelBuilder、BuildLauncher、TestLauncher 和 BuildAction 的适配。
- Tooling API 事件、输出、进度和取消接口映射。
- Wrapper-aware 发行版连接和 Tooling API 兼容性信息。
- Phased Build Action 与部分模型获取能力的版本检测。
- 隔离 Tooling API 具体类型和版本变化。

## 不负责
不定义平台公共契约；不持久化 Workspace；不解析 DSL；不承载 Gradle Daemon 内部插件实现。

## 依赖策略
gradle-tooling-api 9.9.4 为本模块核心依赖。日志 provider 必须与项目 SLF4J API 主版本兼容。不得把 Tooling API 类型直接暴露给 UI。

## 验收
连接、模型、执行、取消、输出和清理均有真实 Gradle 9.9.4 集成测试；ART 与 JVM client 运行边界经过 PoC。
