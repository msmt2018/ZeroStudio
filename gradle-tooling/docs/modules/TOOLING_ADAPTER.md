# tooling-adapter 模块职责

## 定位
单一技术适配器 Gradle project，内部以包划分 SPI、通用 Gradle 和技术 contributor。该模块把技术特定模型贡献到平台规范模型。

## 包级职责
- spi：Contributor SPI、capability descriptor、版本协商和生命周期。
- generic：通用 Gradle project、task、configuration、repository 和 dependency 贡献。
- java：Java SourceSet、toolchain、编译和测试模型。
- kotlin：KGP、KAPT、KSP 相关模型。
- kmp：Kotlin Multiplatform targets、source sets 和 hierarchy。
- android：AGP variants、build types、flavors、artifacts 和 Android tests。
- groovy、scala、spring、native、thirdparty：各自技术贡献。

## 不负责
不创建 ProjectConnection；不取代通用执行核心；不让单个 contributor 失败影响其他技术。

## 依赖策略
第三方插件 SDK 仅在需要时隔离引入。AGP/KGP API 不得泄漏到公共 API、事件协议或 UI。

## 验收
SPI 有版本协商；contributor 可独立启停；未知/失败 contributor 不阻断通用 Gradle 能力。
