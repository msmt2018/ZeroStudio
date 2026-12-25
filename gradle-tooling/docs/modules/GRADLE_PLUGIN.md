# gradle-plugin 模块职责

## 定位
Gradle 插件发现、元数据、应用状态、扩展贡献和插件开发支持模块。

## 职责
- 识别 plugins DSL、pluginManagement、legacy buildscript classpath 和插件 marker。
- 建立插件 ID、版本、来源、应用项目和能力描述。
- 关联插件扩展、任务类型、配置块和 DSL 符号。
- 支持插件兼容性检查和开发调试入口。
- 与 tooling-runtime 内 TestKit 工作流配合验证插件行为。

## 不负责
不下载任意插件后无沙箱执行；不取代 Gradle 插件解析；不将第三方插件实现类加载到 Android Host。

## 验收
插件来源和版本可追踪；未知插件仍保留通用模型；插件失败独立诊断。
