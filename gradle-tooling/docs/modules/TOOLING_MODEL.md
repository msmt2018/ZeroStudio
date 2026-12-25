# tooling-model 模块职责

## 定位
ZeroStudio IDE 的规范化模型层。将 Gradle 和技术 contributor 的结果映射为稳定、不可变、可持久化的 IDE 模型。

## 职责
- 定义 Build、IncludedBuild、Project、Task、Configuration、Dependency、Component、Variant、Artifact、Repository、SourceSet 和 Toolchain 模型。
- 统一 identity、ownership、source provenance、model version 和 invalidation metadata。
- 支持分页、延迟加载和部分模型状态。
- 为编辑器、依赖视图、任务视图和 Workspace 提供一致模型。

## 不负责
不持有 ProjectConnection；不执行构建；不直接依赖 Gradle 内部实现；不负责 UI 状态。

## 与 gradle-model 的区别
tooling-model 定义平台中立的 IDE 规范模型；gradle-model 负责从 Gradle 模型读取、映射并补充 Gradle 特有来源信息。

## 验收
模型稳定 identity；未知插件不导致模型整体失败；大图支持 lazy/page；数据来源和缺失能力明确。
