# gradle-tooling Facade 模块职责

## 定位
平台组合根和对外 facade，负责把基础模块与 Gradle 专项模块装配为统一 Gradle IDE 服务。

## 职责
- 注册并组合 runtime、model、adapter、DSL、dependency、diagnostics 等服务。
- 发现 Gradle 版本和目标环境能力，选择可用实现。
- 暴露统一 IDE 服务入口和 feature capability registry。
- 管理默认实现、可选扩展和兼容性策略。
- 作为模块依赖组合根，不承载具体解析器或构建执行实现。

## 不负责
不实现 Tooling API connector；不包含 DSL parser；不直接承担 Compose UI。

## 验收
依赖图无环；服务可替换；能力注册可审计；基础执行不依赖可选专项模块。
