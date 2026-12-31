# @qiplat/sweetline

SweetLine 语法高亮引擎的 HarmonyOS ArkTS 绑定。

## 简介

SweetLine 是一个跨平台、高性能、可扩展的语法高亮与代码结构分析引擎，核心基于 Oniguruma 正则引擎、惰性 DFA / 栈式状态机与 Dyck Monoid B-Tree，支持百万行级大文件按需高亮、有界预算推进、作用域缩进引导线分析、彩虹括号渲染及 O(log N) 任意距离括号匹配查找。

本包提供 HarmonyOS 平台的 N-API 原生绑定（默认采用 `ColumnUnit.UTF16_CODE_UNITS`，直接对齐 ArkTS 字符串索引），支持：

- 一次性文本高亮、单行高亮、缩进引导线与括号对分析
- 基于托管 `Document` 的 `DocumentAnalyzer` 增量补丁与可见区切片高亮
- 基于外部零拷贝 `LineSource` 的 `Analyzer` 增量状态推进与有界预算（`Budget`）查询
- `findMatchingBracket` 任意距离括号匹配定位
- 内联样式与 `StylePalette` 静态样式表查询
- JSON 语法规则编译、`#ifdef` 预处理宏与样式注册

## 安装

```bash
ohpm install @qiplat/sweetline
```

OpenHarmony ohpm 环境配置请参考 [如何安装 OpenHarmony ohpm 包](https://ohpm.openharmony.cn/#/cn/help/downloadandinstall)。

## 快速开始

### 一次性文本高亮

```typescript
import { sweetline } from '@qiplat/sweetline';

const engine = new sweetline.Engine();
engine.registerStyle('keyword', 1);
engine.registerStyle('string', 2);
engine.compileJson(syntaxJson);

const result = engine.highlightText('example.java', sourceCode);
for (let i = 0; i < result.lines.length; i++) {
  const entry = result.lines[i];
  for (let t = 0; t < entry.tokenCount; t++) {
    const token = result.tokens[entry.tokenOffset + t];
    // token.start, token.length, token.styleId (默认 UTF-16 列单位)
  }
}
engine.close();
```

### 托管文档增量高亮（`Document` + `DocumentAnalyzer`）

```typescript
import { sweetline } from '@qiplat/sweetline';

const engine = new sweetline.Engine();
engine.registerStyle('keyword', 1);
engine.compileJson(syntaxJson);

const document = new sweetline.Document('example.java', sourceCode);
const analyzer = engine.createDocumentAnalyzer(document);

if (analyzer !== null) {
  const full = analyzer.analyze();

  const changeRange = new sweetline.TextRange(
    new sweetline.Position(2, 4),
    new sweetline.Position(2, 8)
  );
  const updated = analyzer.patchAndAnalyze(changeRange, 'modified');

  // 仅返回可见区切片
  const visible = analyzer.patchAndAnalyzeRange(
    changeRange,
    'updated',
    new sweetline.LineRange(0, 60)
  );

  // 查询可见区缩进引导线与彩虹括号
  const guides = analyzer.analyzeIndentGuidesRange(new sweetline.LineRange(0, 60));
  const brackets = analyzer.analyzeBracketPairsRange(new sweetline.LineRange(0, 60));
  const match = analyzer.findMatchingBracket(0, 12);

  analyzer.close();
}

document.close();
engine.close();
```

### 自定义 `LineSource` 与核心增量 `Analyzer`

适合编辑器自带文本存储（如 PieceTree / 行数组）的场景，支持局部收敛、后台分片推进和近似可视区高亮：

```typescript
import { sweetline } from '@qiplat/sweetline';

class ArrayLineSource implements sweetline.LineSource {
  private lines: Array<string>;

  constructor(lines: Array<string>) {
    this.lines = lines;
  }

  lineCount(): number {
    return this.lines.length;
  }

  readLine(line: number): string | null {
    return line >= 0 && line < this.lines.length ? this.lines[line] : null;
  }
}

const source = new ArrayLineSource(lines);
const config = new sweetline.AnalyzerConfig();
const analyzer = engine.createAnalyzer('main.ts', source, config);

if (analyzer !== null) {
  // 有界预算推进词法与结构前沿
  const budget = new sweetline.Budget(500, 0, 2000, false);
  const adv = analyzer.advanceHighlight(1000, budget);

  // 查询当前可见区（未到达精确前沿时可先近似渲染）
  const viewport = analyzer.queryHighlight(
    0,
    60,
    sweetline.ColumnUnit.UTF16_CODE_UNITS,
    sweetline.HighlightMode.APPROXIMATE
  );

  // 修改行数组后通知增量编辑
  const editResult = analyzer.applyEdit(new sweetline.LineEdit(10, 10, 10));
  analyzer.close();
}
```

### 单行分析

```typescript
const lineResult = engine.analyzeLine('example.py', 'def hello():', 0);
// lineResult.tokens
// lineResult.endState
// lineResult.isTruncated()
```

### 内联样式与 `StylePalette`

```typescript
const engine = new sweetline.Engine();
const syntaxName = engine.compileJson(inlineStyleSyntaxJson, true);
const palette = engine.getPalette(syntaxName);
const result = engine.highlightText(syntaxName, sourceCode);

if (palette !== null && palette.hasInlineStyles) {
  for (const token of result.tokensOfLine(0)) {
    const style = palette.style(token.styleId);
    // style.foreground, style.background, style.isBold(), style.isItalic()
  }
}
engine.close();
```

## API 概览

### 核心类

| 类 / 接口 | 说明 |
|-----------|------|
| `Engine` | 语法编译器、样式注册表、分析器工厂与一次性分析入口 |
| `Document` | 内置分块 UTF-8 托管文档，支持 O(1) 局部补丁与行尾保留 |
| `Analyzer` | 核心增量分析器，绑定编译语法与外部 `LineSource` |
| `DocumentAnalyzer` | 高层同步门面，组合 `Document` 与增量 `Analyzer` |
| `LineSource` | 外部按行文本提供者接口（`lineCount()` / `readLine(line)`） |
| `AnalyzerConfig` | 分析器运行时配置（Tab 宽度、单行截断阈值、结构开关等） |
| `Budget` | 协作式行数、字节数、微秒时间预算与取消控制 |

### `Engine`

| 方法 | 说明 |
|------|------|
| `defineMacro(name)` / `undefineMacro(name)` / `isMacroDefined(name)` | 预处理宏管理 |
| `registerStyle(name, styleId)` / `styleName(styleId)` | 样式名称与 ID 映射管理 |
| `compileJson(json, inlineStyle?)` | 从 JSON 字符串编译语法规则并返回语法名称 |
| `compileFile(path, inlineStyle?)` | 从 JSON 文件编译语法规则并返回语法名称 |
| `getPalette(syntaxName)` | 获取已编译语法的静态 `StylePalette` |
| `highlightText(syntaxOrFile, text, columnUnit?)` | 一次性高亮整段文本 |
| `analyzeLine(syntaxOrFile, lineText, startState?, columnUnit?)` | 单行高亮分析并返回行尾状态 |
| `analyzeIndentGuides(syntaxOrFile, text, tabSize?)` | 一次性缩进引导线分析 |
| `analyzeBracketPairs(syntaxOrFile, text, columnUnit?)` | 一次性括号对分析 |
| `createAnalyzer(fileName, lineSource, config?)` | 按文件名路由创建核心增量 `Analyzer` |
| `createAnalyzerBySyntax(syntaxName, lineSource, config?)` | 按语法名称创建核心增量 `Analyzer` |
| `createDocumentAnalyzer(document, syntaxOrFile?, config?)` | 为 `Document` 创建 `DocumentAnalyzer` |
| `close()` | 释放原生引擎资源 |

### `Analyzer`

| 方法 | 说明 |
|------|------|
| `applyEdits(edits, localBudget?)` / `applyEdit(edit, localBudget?)` | 通知行级编辑并尝试局部状态收敛 |
| `advanceHighlight(targetLine, budget?)` | 按预算推进精确词法前沿 |
| `advanceStructure(targetLine, budget?)` | 按预算推进结构 Dyck B-Tree 前沿 |
| `queryHighlight(startLine, lineCount, columnUnit?, mode?, budget?)` | 查询指定行范围高亮结果 |
| `queryIndentGuides(startLine, lineCount, budget?)` | 查询指定行范围缩进引导线 |
| `queryBracketPairs(startLine, lineCount, columnUnit?, budget?)` | 查询指定行范围括号对 |
| `findMatchingBracket(line, column, columnUnit?, budget?)` | O(log N) 查找指定位置的匹配括号 |
| `highlightFrontier()` / `structureFrontier()` | 查询当前精确词法 / 结构前沿行号 |
| `close()` | 释放原生分析器资源 |

### `DocumentAnalyzer`

| 方法 | 说明 |
|------|------|
| `analyze(columnUnit?)` / `analyzeRange(range, columnUnit?, mode?)` | 全量或按可见区范围高亮 |
| `patchAndAnalyze(range, newText, columnUnit?)` | 应用补丁并返回全文档高亮 |
| `patchAndAnalyzeRange(range, newText, visibleRange, columnUnit?)` | 应用补丁并仅返回可见区高亮 |
| `analyzeIndentGuides()` / `analyzeIndentGuidesRange(range)` | 全量或按范围计算缩进引导线 |
| `analyzeBracketPairs(columnUnit?)` / `analyzeBracketPairsRange(range, columnUnit?, budget?)` | 全量或按范围计算括号对 |
| `findMatchingBracket(line, column, columnUnit?)` | 查找匹配括号对 |
| `document()` / `core()` | 获取底层共享 `Document` 或核心 `Analyzer` |
| `close()` | 释放原生文档分析器资源 |

### 数据模型与枚举

- **枚举**：`ColumnUnit`、`AdvanceStatus`、`HighlightMode`、`ScopeState`、`BracketKind`、`BracketMatchState`
- **基础与编辑**：`Position`、`TextRange`、`LineRange`、`LineEdit`、`EditResult`、`AdvanceResult`
- **高亮与样式**：`Token`、`LineEntry`、`HighlightResult`、`LineAnalyzeResult`、`Style`、`StylePalette`
- **结构分析**：`IndentGuideResult`、`IndentGuideLine`、`LineScopeState`、`BranchPoint`、`BracketResult`、`LineBrackets`、`BracketToken`、`BracketMatch`
- **异常**：`SyntaxCompileError`

## 资源管理

`Engine`、`Document`、`Analyzer` 和 `DocumentAnalyzer` 底层均由 N-API 对象托管并支持 GC 自动回收；为及时释放大文件缓存和 `LineSource` 引用，建议在不再使用时显式调用 `close()`。

## 约束与限制

- 支持架构：`arm64-v8a`、`x86_64`
- 依赖 C++ 共享运行时（`c++_shared`）
- 默认列单位为 `ColumnUnit.UTF16_CODE_UNITS`，可直接用于 ArkTS `string.substring(...)`

## 开源协议

本项目基于 [MIT License](./LICENSE) 协议发布。
