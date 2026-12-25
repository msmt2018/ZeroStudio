# gradle-build 模块职责

## 定位
Gradle Build、Settings、Included Build、Composite Build 和生命周期模型专项模块。

## 职责
- 解析 build root、settings、subprojects 和 included builds。
- 建模复合构建关系、build identity 和 build lifecycle。
- 处理 Wrapper、buildSrc、convention plugins 和 included build 发现。
- 维护构建结构快照及局部刷新策略。

## SDK
优先使用 Tooling API 标准模型和 BuildAction；需要自定义模型时采用受支持的 ToolingModelBuilder 机制。

## 不负责
不执行任务；不实现 DSL 语义分析；不持久化 live Gradle 对象。

## 验收
多工程和复合构建 identity 稳定；局部失败不丢失已成功 build/project 数据。
