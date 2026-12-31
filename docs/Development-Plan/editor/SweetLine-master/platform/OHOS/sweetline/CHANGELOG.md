# Changelog

## 2.0.1

- 将 HAR 与原生类型包的版本统一到 `2.0.1`，同步更新 arm64-v8a 和 x86_64 预构建库。
- 从源码编译 Oniguruma，并在 C 接口边界捕获 C++ 异常。

## 2.0.0

- **破坏性变更**：使用 `Engine` 和 `Analyzer` 替代 `HighlightEngine` 和 `TextAnalyzer`，支持通过 `LineSource` 接入编辑器文本，也可使用内置的 `Document` 和 `DocumentAnalyzer`。
- 新增按可见范围查询高亮、按预算推进分析和跨范围括号匹配，默认使用 UTF-16 列坐标。

## 1.3.2

- 修复作用域缩进参考线在制表符缩进及可见结束行场景下的列位置计算。
- 将可见范围缩进参考线分析限制在请求行区间，避免屏幕外的作用域结束位置改变当前参考线。

## 1.3.1

- 新增 `HighlightEngine.removeDocument(...)`，用于从引擎中移除托管文档。
- 为持有原生资源的对象补充显式 `close()` 资源管理。

## 1.3.0

- 新增括号匹配分析元数据，支持彩虹括号渲染和匹配对象查找。

## 1.2.6

- 修复内存泄漏问题。

## 1.2.5

- 更新 indentGuides 分析，支持只分析可见区域。

## 1.2.4

- 同步平台包版本到 `1.2.4`，与当前跨平台发布版本保持一致
- 补充 README 中 `HighlightEngine` 的 API 概览与基于文件名路由的说明
- 补充 `DocumentAnalyzer.analyzeLineRange(...)` 的绑定与文档说明

## 1.2.2

- HighlightEngine.createAnalyzerByExtension 更新为 createAnalyzerByFileName，统一使用基于文件名的自动路由
- HighlightEngine.loadDocument 也使用基于文件名的自动路由
- 同步平台包版本到 `1.2.2` （与C++高亮引擎内核版本对齐）

## 1.1.0

- 补充 `DocumentAnalyzer.analyzeIncrementalInLineRange(...)` 的 README 示例
- 补充 `DocumentAnalyzer.getHighlightSlice(...)` 的 README 示例与 API 说明
- 补充 `DocumentHighlightSlice` / `LineRange` 等可见区切片相关文档

## 1.0.0

- 初始开源发布
- 支持全量高亮分析与增量更新
- 支持单行分析与行状态传递
- 支持缩进引导线分析
- 支持内联样式模式
- 支持 JSON 语法规则编译
- 支持样式名称注册与宏定义
