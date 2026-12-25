# tooling-api 模块职责

## 定位
ZeroStudio Gradle IDE 的稳定公共契约层。该模块表达 IDE 的业务概念，不绑定 Gradle Tooling API、Gradle 内部类、Android 或 Compose。

## 职责
- 定义连接请求、构建请求、模型查询请求和取消请求。
- 定义不可变结果、错误分类、能力描述和 opaque operation/connection handle。
- 定义统一的 Build、Project、Task、Dependency、Diagnostic 等接口引用。
- 定义 contributor 和 runtime 之间稳定的交互契约。
- 定义兼容性、能力缺失和部分结果的表达方式。

## 不负责
- 不创建 Connector 或 ProjectConnection。
- 不解析 Gradle DSL。
- 不持久化 Workspace。
- 不引用 org.gradle.*、AGP 或 KGP 类型。
- 不包含 Compose UI。

## 依赖策略
仅依赖 Kotlin/JVM 基础设施和必要的通用不可变类型。任何 Gradle SDK 都由专项模块消费。

## 验收
API 无 Gradle/Android/Compose 依赖；契约可序列化或可安全跨模块传递；错误与部分成功语义有测试。
