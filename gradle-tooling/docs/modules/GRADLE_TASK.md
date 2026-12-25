# gradle-task 模块职责

## 定位
Gradle Task 元数据、任务关系、任务图和执行结果的专项模型与服务。

## 职责
- 发现 task path、group、description、type 和 enabled 状态。
- 获取任务依赖关系、finalizedBy、mustRunAfter、shouldRunAfter 等关系（以可用模型为准）。
- 构建任务树、过滤、搜索和执行计划视图。
- 映射任务执行结果、跳过原因、失败和输出。
- 支持任务输入输出元数据的受控展示。

## 不负责
不重新实现 Gradle task scheduler；不自行执行任务；不通过反射依赖未公开 Task 内部字段。

## 验收
任务查询不触发无必要的完整构建；任务状态与执行事件一致；大任务图支持分页。
