# gradle-diagnostics 模块职责

## 定位
构建、脚本、依赖、插件、工具链和环境问题的结构化诊断中心。

## 职责
- 归一化 Gradle failure、Problem、exception cause 和日志证据。
- 保存严重级别、位置、来源、关联 operation、修复建议和可重试属性。
- 聚合脚本诊断、依赖解析错误、插件兼容性和任务失败。
- 支持局部失败和部分模型成功。
- 提供诊断去重、排序和生命周期。

## SDK
优先采用 Tooling API 暴露的失败与模型信息；Problems API 或 Build Operations 能力须按版本和运行位置审计。

## 不负责
不吞掉原始 cause；不将 warning 伪装成 task failure；不依赖 Gradle 私有异常类作为公共类型。

## 验收
诊断保留来源和位置；错误分类稳定；部分成功结果仍可用。
