# gradle-groovy 模块职责

## 定位
Gradle Groovy DSL 专项模块，支持 .gradle 脚本的语法、动态语义和 IDE 服务。

## 职责
- Groovy DSL 语法树和错误恢复。
- Gradle 闭包委托、动态方法、扩展属性和插件贡献解析。
- 脚本 classpath、插件 classpath、默认导入和动态符号索引。
- 代码补全、导航、引用查找、诊断和格式化。
- 与 gradle-dsl 统一服务模型对接。

## 不负责
不把 Groovy DSL 伪装成 Kotlin DSL；不执行构建；不依赖 IntelliJ PSI/UAST。

## 验收
动态委托结果包含置信度和来源；无法静态确定时保守处理，不伪造类型。
