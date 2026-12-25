# tooling-event 模块职责

## 定位
统一事件、进度和流协议层，为构建执行、模型同步、脚本分析和诊断提供有序、可关联的事件。

## 职责
- 定义 operation id、build id、sequence、timestamp 和 event type。
- 定义 stdout/stderr、任务状态、测试事件、进度、诊断和生命周期事件。
- 定义不可丢失事件与可合并状态快照的不同投递语义。
- 支持背压、取消、订阅释放、重放边界和终止状态。
- 为 UI 和日志提供统一事件契约。

## 不负责
不创建 Gradle 连接，不直接调用 Tooling API，不依赖 Compose 或 Gradle 内部类。

## 验收
序列缺口可检测；关键构建事件不被静默丢弃；订阅关闭释放资源；并发事件关联正确。
