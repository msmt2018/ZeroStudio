# gradle-cache 模块职责

## 定位
Gradle Build Cache 的 IDE 可观测性和可选扩展能力。

## 职责
- 展示本地/远程缓存配置和可用状态。
- 关联任务缓存行为、输入输出指纹和缓存命中信息（仅限受支持接口）。
- 提供缓存配置诊断、缓存失效线索和性能统计。
- 在未来需要自定义缓存 provider 时评估 Build Cache SPI。

## 候选 SDK
gradle-build-cache-spi、Gradle hashing/cache 相关组件。内部 persistent cache 和 hashing 实现必须先审计稳定性，不得直接作为客户端 API。

## 不负责
不自行替代 Gradle Build Cache；不擅自删除用户缓存；不暴露内部 cache implementation 类型。

## 验收
缓存数据有来源；不支持的命中细节明确显示不可用；缓存操作安全且可取消。
