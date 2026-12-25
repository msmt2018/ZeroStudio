# gradle-model 模块职责

## 定位
Gradle 原生模型读取和映射模块，将 Tooling Models 与自定义模型转换为 tooling-model 的规范化实体。

## 职责
- 读取 Gradle Build/Project/Task/Configuration 等公开模型。
- 管理自定义 Tooling Model 请求、参数和版本协商。
- 保留模型来源、Gradle 版本、插件来源和可用能力。
- 支持 phased model、增量刷新和部分成功结果。
- 适配 Android/Kotlin 等 contributor 的模型入口，但不实现技术细节。

## 不负责
不定义平台规范模型本身；不执行任务；不直接面向 UI。

## 验收
模型映射有版本矩阵；未识别模型可安全忽略；模型缺失状态明确。
