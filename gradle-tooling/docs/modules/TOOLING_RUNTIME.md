# tooling-runtime 模块职责

## 定位
执行和连接运行时，是唯一拥有 Tooling API 连接生命周期的基础模块。Workspace 与 TestKit 业务仍作为该模块内的包级子系统。

## 职责
- 管理 Connector、ProjectConnection、BuildLauncher、TestLauncher 和 BuildAction 生命周期。
- 解析 Wrapper、Gradle User Home、client JVM、Daemon JVM、环境变量和 init scripts。
- 执行构建、测试、任务和模型查询；处理输出、进度、取消和清理。
- 提供连接池/并发策略、操作状态和故障分类。
- 在 workspace 包实现实体、关系、同步、持久化和失效。
- 在 testkit 包实现 fixtures、兼容性与架构测试支持。

## 不负责
不承载 Compose；不暴露 live Gradle 对象；不让 UI 创建 ProjectConnection；不实现技术特定模型解析器。

## 依赖
依赖 tooling-api、tooling-event、规范化模型接口和 gradle-tooling-api 专项封装。TestKit 测试依赖只进入测试配置。

## 验收
连接确定性关闭；取消传播有效；Workspace 不持有 live Tooling API 对象；模型失败与任务失败分离。
