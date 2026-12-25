# gradle-extension 模块职责

## 定位
Gradle 专项能力和第三方技术 contributor 的发现、注册、版本协商与生命周期管理。

## 职责
- 定义 extension descriptor、capabilities、supported Gradle range 和 API version。
- 注册 Gradle 专项模块与 tooling-adapter contributor。
- 根据工程插件证据和运行环境启用能力。
- 处理扩展冲突、依赖缺失、版本不兼容和加载失败。
- 提供禁用、隔离、诊断和审计信息。

## 不负责
不允许扩展直接修改平台核心状态；不把扩展实现类型泄漏到公共契约；不自动执行不可信代码。

## 验收
能力注册确定性；版本协商可测试；单个扩展失败不会破坏通用 IDE 能力。
