# gradle-script 模块职责

## 定位
构建脚本的 classpath、符号、accessors、索引和跨脚本引用服务。

## 职责
- 解析脚本依赖、插件依赖、buildSrc 和 convention plugin classpath。
- 建立 Gradle API、插件 API、Kotlin DSL accessors 和用户符号索引。
- 维护脚本与 Version Catalog、插件声明、依赖声明之间的关联。
- 支持增量索引、缓存和失效。
- 向 DSL 前端提供统一符号服务。

## 不负责
不拥有语言 parser；不执行构建；不将整个 Gradle Daemon classpath 无差别复制到 Android Host。

## 验收
索引带 build identity 和 classpath fingerprint；变更后局部失效；符号结果可追溯来源。
