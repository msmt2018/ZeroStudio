# gradle-dsl 模块职责

## 定位
所有 Gradle 构建脚本语言的公共抽象层，为 DSL 前端提供统一脚本服务契约。

## 职责
- 识别 build/settings/init/convention/plugin script 类型。
- 定义脚本文件、作用域、符号、引用、诊断、补全和导航等中立模型。
- 统一 classpath、plugin classpath、隐式导入和 Version Catalog 上下文。
- 定义增量分析、缓存失效和语言前端 SPI。
- 把不同 DSL 前端结果映射为统一 IDE 服务。

## 不负责
不实现 Kotlin/Groovy/Declarative parser；不直接调用 Tooling API；不绑定某一种语言服务器。

## 验收
前端可插拔；公共模型不依赖具体语法树类型；分析结果有源位置和版本。
