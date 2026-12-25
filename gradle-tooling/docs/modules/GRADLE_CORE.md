# gradle-core 模块职责

## 定位
Gradle 公共类型和基础能力的边界模块，提供 Gradle 类型到 ZeroStudio 类型的安全适配。

## 候选 SDK
Gradle 公共 API、必要的 Gradle annotations 和受支持基础模型。具体制品必须从 Gradle 9.9.4 官方仓库审计，不得把 distribution 内部实现 JAR 当作公共 API。

## 职责
- 隔离 Gradle 类型引用和版本差异。
- 提供 Gradle 公共类型适配器、版本能力描述和基础映射。
- 管理 Gradle 类型转换边界和兼容性测试。

## 不负责
不管理 ProjectConnection；不实现 DSL 前端；不向 tooling-api 暴露 Gradle 类型。

## 验收
所有外部可见接口使用 ZeroStudio 类型；内部 API 使用有明确隔离和版本测试。
