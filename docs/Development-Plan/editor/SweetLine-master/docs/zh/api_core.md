# SweetLine Core API 文档（C++17）

本文档介绍 SweetLine 的双层架构、线程安全模型、数据结构以及 C++17 API。

---

## 架构概览

SweetLine 采用**双层架构**设计，既能零拷贝对接自带文本缓冲（如 PieceTree + `mmap`）的高性能宿主编辑器，也提供开箱即用的内置文档门面与无状态一次性高亮接口。

```
Engine（语法编译器、样式注册表、分析器工厂、一次性高亮辅助接口）
  │
  ├── 第一层：核心增量层  ──  LineSource + Analyzer
  │     ├── 零拷贝外部行数据源接口（LineSource）
  │     ├── 紧凑 4 字节/行 ChunkedStateTable（2048 行分块，按需延迟分配）
  │     ├── Dyck 幺半群摘要 B-Tree：O(log N) 增量编辑、缩进划线与括号匹配
  │     ├── applyEdits / applyEdit（带有限预算的局部收敛检查）
  │     ├── advanceHighlight / advanceStructure（Budget 预算 + atomic 协作取消）
  │     ├── queryHighlight（APPROXIMATE 与 EXACT 模式，调用方复用的扁平 HighlightResult）
  │     └── queryIndentGuides / queryBracketPairs / findMatchingBracket(line, col)
  │
  ├── 第二层：高层门面层  ──  Document + DocumentAnalyzer
  │     ├── 内置 1024 行分块 Document（实现 LineSource，完整保留每行 LineEnding）
  │     ├── analyze / analyzeRange / patchAndAnalyze / patchAndAnalyzeRange
  │     └── analyzeIndentGuides / analyzeBracketPairs / findMatchingBracket
  │
  └── 无状态一次性辅助接口（直接位于 Engine 上）
        ├── highlightText（直接返回或写入复用的 HighlightResult）
        ├── analyzeLine（显式状态传递的单行词法分析）
        └── analyzeIndentGuides / analyzeBracketPairs
```

### 如何选择合适的层级

| 层级 / 入口 | 文本所有权 | 增量与预算控制 | 典型适用场景 |
|------------|-----------|---------------|-------------|
| **核心增量层（`LineSource` + `Analyzer`）** | 宿主编辑器持有文本缓冲（通过 `LineSource` 零拷贝读取） | 完整增量编辑、按时间/行数/字节预算推进与取消、`APPROXIMATE` / `EXACT` 视口查询、跨帧复用 `HighlightResult` | 专业代码编辑器、IDE 缓冲、数十 MB 超大文件 |
| **高层门面层（`Document` + `DocumentAnalyzer`）** | SweetLine 内置 1024 行分块 `Document` | 基于 `Analyzer` 的同步增量更新（`patchAndAnalyze*`，也可通过 `core()` 访问底层 `Analyzer`） | 轻量编辑器、代码预览、无自研 PieceTree 的桌面/移动应用 |
| **一次性接口（`Engine::highlightText` 等）** | 调用方 `std::string_view`（无 `Document` 拷贝） | 无状态（或通过 `analyzeLine` 手动传递行尾状态） | 静态代码块展示、Diff 高亮、CLI 工具、服务端渲染 |

### 核心性能保证

- **4 字节/行词法状态缓存（`ChunkedStateTable`）**：`Analyzer` 仅按 2048 行分块延迟缓存每行结束时的内部化 `uint32_t` 词法状态（或 PDA 栈 ID），绝不缓存全文件 Token；Token 仅在查询视口时按需生成并写入调用方可跨帧复用的扁平 `HighlightResult`。
- **O(log N) 结构索引（Dyck 幺半群摘要 B-Tree）**：缩进划线与括号匹配共享同一棵构建在 `LineSource` 之上的 Dyck 幺半群摘要 B-Tree。编辑行时仅更新受影响的叶子节点并复用后续未改动子树，支持 O(log N) 跨任意距离的 `findMatchingBracket(line, col)` 以及可见区缩进划线与括号对查询。
- **首帧即时视口渲染（`HighlightMode::APPROXIMATE` vs `EXACT`）**：
  - `HighlightMode::APPROXIMATE`（`HighlightQueryOptions` 默认模式）：当视口远超 `highlightFrontier()` 且距离大于 `AnalyzerConfig::approximate_lookback` 行时，`queryHighlight` 会从视口前 `approximate_lookback` 行起以 `default` 状态快速热身并立刻产出高亮（`HighlightResult::is_approximate == true`），避免卡顿等待全前缀扫描；同时可在空闲/后台循环中调用 `advanceHighlight` 持续推进精确前沿。
  - `HighlightMode::EXACT`：在 `Budget` 预算范围内严格将 `highlightFrontier()` 推进至视口末尾后输出精确 Token（`HighlightResult::is_approximate == false`）。
- **可选列坐标单位（`ColumnUnit`）**：
  - `ColumnUnit::UTF8_BYTES` — UTF-8 字节偏移（零成本 O(1) 转换；`Analyzer::queryHighlight`、`queryBracketPairs`、`findMatchingBracket` 默认值）。
  - `ColumnUnit::UTF8_CODEPOINTS` — Unicode 码点偏移（`Document`、`DocumentAnalyzer` 与 `Engine` 一次性接口默认值）。
  - `ColumnUnit::UTF16_CODE_UNITS` — UTF-16 码元偏移（BMP 字符计 1，增补平面/Emoji 字符计 2）。

### 两种样式模式

| 模式 | 编译参数 | 样式解析方式 |
|------|---------|-------------|
| **样式 ID 模式**（默认） | `inline_style = false` | 通过 `Engine::registerStyle(name, id)` 注册外部样式映射；`Token::style_id` 输出数值 ID（`0` 固定为 `"default"`，未显式注册的样式名会自动分配未占用的正数 ID），可通过 `Engine::styleName(id)` 或 `Syntax::palette().styleName(id)` 反查名称。 |
| **内联样式模式** | `inline_style = true` | 将语法 JSON 中内嵌的 `styles[]` 编译进 `Syntax::palette()`（`hasInlineStyles() == true`），通过 `syntax->palette().style(token.style_id)` 以 O(1) 获取 ARGB 颜色与字体标记。 |

---

## 线程安全保证

- **`Engine` 与已编译 `Syntax`**：请在初始化阶段单线程（或在外部互斥保护下）完成 `defineMacro`、`undefineMacro`、`registerStyle`、`compileJson`、`compileFile`。语法编译完成后，`Engine` 与返回的每个 `SharedPtr<const Syntax>` 均为**不可变对象，可安全跨多线程并发共享**——多个线程可同时调用 `findSyntax*`、`createAnalyzer*`、`highlightText`、`analyzeLine`，并运行各自独立的 `Analyzer` 共享同一份 `Syntax`（含多线程并发 PDA 栈内部化）。
- **生命周期解耦**：每个 `Analyzer` 与 `DocumentAnalyzer` 均持有 `SharedPtr<const Syntax>` 共享所有权，即使提前销毁 `Engine`，已有分析器仍可继续安全工作。
- **`Analyzer`、`Document`、`DocumentAnalyzer`、`HighlightResult`**：每个实例均由**单线程独占**，未加外部锁时不可多线程并发修改。
- **跨线程协作取消**：`Budget::cancel`（`const std::atomic<bool>*`）专为跨线程取消设计——例如 UI 线程可在收到新按键时将其置为 `true`，及时中断后台线程正在执行的 `advanceHighlight`、`advanceStructure` 或 `queryHighlight`。

---

## 头文件与命名空间

```cpp
#include "sweetline/sweetline.h"  // 聚合头文件（包含 types、syntax、document、analyzer、engine）
```

`include/sweetline/` 下的模块化头文件布局：

| 头文件 | 内容 |
|-------|------|
| `sweetline/sweetline.h` | 聚合头文件，包含 `types.h`、`syntax.h`、`document.h`、`analyzer.h`、`engine.h` |
| `sweetline/types.h` | 枚举、坐标、`LineEdit`、`Style`、`StylePalette`、`Token`、`LineEntry`、`Budget`、`AnalyzerConfig`、`HighlightQueryOptions`、`EditResult`、`AdvanceResult`、`HighlightResult`、`IndentGuideResult`、`BracketResult` |
| `sweetline/syntax.h` | `Syntax`、`SyntaxCompileError` |
| `sweetline/document.h` | `LineSource` 接口与内置分块 `Document` |
| `sweetline/analyzer.h` | 核心增量 `Analyzer` 与高层门面 `DocumentAnalyzer` |
| `sweetline/engine.h` | `Engine` 语法编译器、样式注册表、分析器工厂与一次性辅助接口 |
| `sweetline/util.h` | 可选工具类：`Utf8Util`、`StrUtil`、`PatternUtil`、`FileUtil` |
| `sweetline/macro.h` | 命名空间宏 `NS_SWEETLINE`（`sweetline`）与标准库别名（`SharedPtr`、`UniquePtr`、`U8String`、`List`、`HashMap`、`HashSet`） |

命名空间：`sweetline`（宏 `NS_SWEETLINE`）。需要 **C++17**。

---

## Engine、Syntax 与语法编译

### Engine

```cpp
class Engine {
public:
  Engine();
  ~Engine();
  Engine(const Engine&) = delete;
  Engine& operator=(const Engine&) = delete;
  Engine(Engine&&) noexcept;
  Engine& operator=(Engine&&) noexcept;

  // 编译期宏定义（用于 importSyntax 的 #ifdef 条件编译）
  void defineMacro(const U8String& name);
  void undefineMacro(const U8String& name);
  bool isMacroDefined(const U8String& name) const;

  // 共享样式名称 <-> ID 注册表
  void registerStyle(const U8String& name, int32_t style_id);
  const U8String& styleName(int32_t style_id) const;

  // 语法编译（失败时抛出 SyntaxCompileError）
  SharedPtr<const Syntax> compileJson(const U8String& json, bool inline_style = false);
  SharedPtr<const Syntax> compileFile(const U8String& path, bool inline_style = false);

  // 语法查找与文件名路由
  SharedPtr<const Syntax> findSyntaxByName(const U8String& name) const;
  SharedPtr<const Syntax> findSyntaxByFileName(const U8String& file_name) const;

  // 核心增量 Analyzer 工厂（第一层）
  UniquePtr<Analyzer> createAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source,
                                     const AnalyzerConfig& config = {}) const;
  UniquePtr<Analyzer> createAnalyzerByName(const U8String& syntax_name, SharedPtr<const LineSource> source,
                                           const AnalyzerConfig& config = {}) const;
  UniquePtr<Analyzer> createAnalyzerByFileName(const U8String& file_name, SharedPtr<const LineSource> source,
                                               const AnalyzerConfig& config = {}) const;

  // 高层 DocumentAnalyzer 工厂（第二层）
  UniquePtr<DocumentAnalyzer> createDocumentAnalyzer(SharedPtr<Document> document,
                                                     const AnalyzerConfig& config = {}) const;
  UniquePtr<DocumentAnalyzer> createDocumentAnalyzerByName(const U8String& syntax_name, SharedPtr<Document> document,
                                                           const AnalyzerConfig& config = {}) const;

  // 一次性无状态辅助接口（syntax_or_file 优先匹配语法名，其次按文件名路由）
  HighlightResult highlightText(const U8String& syntax_or_file, std::string_view text,
                                ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                const AnalyzerConfig& config = {}) const;
  void highlightText(const U8String& syntax_or_file, std::string_view text, HighlightResult& out,
                     ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                     const AnalyzerConfig& config = {}) const;

  LineEntry analyzeLine(const U8String& syntax_or_file, std::string_view line_text, uint32_t start_state,
                        List<Token>& out_tokens, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                        const AnalyzerConfig& config = {}) const;

  IndentGuideResult analyzeIndentGuides(const U8String& syntax_or_file, std::string_view text,
                                        const AnalyzerConfig& config = {}) const;
  BracketResult analyzeBracketPairs(const U8String& syntax_or_file, std::string_view text,
                                    ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                    const AnalyzerConfig& config = {}) const;
};
```

**文件名路由优先级（`findSyntaxByFileName`）**：提取路径中的基础文件名（basename）并按以下顺序确定性匹配：
1. `fileNames` 精确匹配（如 `"CMakeLists.txt"`、`"Dockerfile"`）。
2. `fileSuffixes` 最长后缀匹配（因此复合后缀 `".gradle.kts"` 优先于 `".kts"`）。
3. `fileNamePatterns` 正则匹配，按特异性排序（字面字符越多越优先，其次通配符越少越优先，最后模式串越长越优先）。

所有接受 `syntax_or_file` 的一次性方法均优先调用 `findSyntaxByName(syntax_or_file)`，未命中时回退至 `findSyntaxByFileName(syntax_or_file)`。

### Syntax

由 `Engine::compileJson` / `Engine::compileFile` 产出的不可变、线程安全已编译语法对象。

```cpp
class Syntax {
public:
  const U8String& name() const;
  const HashSet<U8String>& fileNames() const;
  const HashSet<U8String>& fileSuffixes() const;
  const List<U8String>& fileNamePatterns() const;
  const StylePalette& palette() const;
  bool hasInlineStyles() const;
  bool hasPdaTransitions() const;
  bool hasDefaultState() const;
};
```

### Style 与 StylePalette

```cpp
constexpr uint16_t kStyleBold          = 1U << 0;
constexpr uint16_t kStyleItalic        = 1U << 1;
constexpr uint16_t kStyleStrikeThrough = 1U << 2;

struct Style {
  int32_t foreground {0};   // 0xAARRGGBB（0 表示未指定）
  int32_t background {0};   // 0xAARRGGBB（0 表示未指定）
  uint16_t flags {0};       // kStyleBold | kStyleItalic | kStyleStrikeThrough 位掩码
  uint16_t reserved {0};

  bool isBold() const;
  bool isItalic() const;
  bool isStrikethrough() const;
};

struct StylePalette {
  List<U8String> names;           // 按 style_id 索引（索引 0 固定为 "default"）
  List<Style> styles;             // 当 has_inline_styles 为 true 时有效
  bool has_inline_styles {false};

  const U8String& styleName(int32_t style_id) const;
  Style style(int32_t style_id) const;
};
```

### SyntaxCompileError

当 `Engine::compileJson` 或 `Engine::compileFile` 编译失败时抛出。

```cpp
class SyntaxCompileError : public std::exception {
public:
  const char* what() const noexcept override;  // 错误分类字符串
  const U8String& message() const noexcept;    // 详细诊断信息
  int code() const noexcept;                   // 数值型 ERR_* 错误码
};
```

| 常量 | 数值 | 含义 |
|------|------|------|
| `ERR_JSON_PROPERTY_MISSED` | `-1` | 缺少必需的 JSON 属性 |
| `ERR_JSON_PROPERTY_INVALID` | `-2` | JSON 属性类型或取值非法 |
| `ERR_PATTERN_INVALID` | `-3` | 正则表达式编译失败 |
| `ERR_STATE_INVALID` | `-4` | 状态定义或导入上下文无效 |
| `ERR_JSON_INVALID` | `-5` | 输入内容不是合法 JSON |
| `ERR_FILE_NOT_EXISTS` | `-6` | 语法文件路径不存在 |
| `ERR_FILE_INVALID` | `-7` | 语法文件不可读或为空 |
| `ERR_IMPORT_SYNTAX_NOT_FOUND` | `-8` | `importSyntax` 引用的语法尚未在 `Engine` 中编译 |
| `ERR_STATE_REFERENCE_NOT_FOUND` | `-9` | `state`、`push`、`subState` 或 `onLineEndState` 引用的目标状态不存在 |
| `ERR_INLINE_STYLE_REFERENCE_NOT_FOUND` | `-10` | Token 规则引用的内联样式名称未在顶层 `styles[]` 中声明 |

---

## 核心增量层（`LineSource` + `Analyzer`）

### LineSource

供宿主编辑器实现的零拷贝外部行数据源接口：

```cpp
class LineSource {
public:
  virtual ~LineSource() = default;

  // 返回当前文档总行数
  virtual uint32_t lineCount() const = 0;

  // 读取 0 起始第 `line` 行的 UTF-8 内容（不含行尾 '\r' / '\n'）。
  // 若宿主内存连续：直接赋值给 out_view，无需使用 scratch。
  // 若跨块存储（如 PieceTree 片段）：拼装到 scratch 中并令 out_view = scratch。
  // 行号越界时返回 false。
  virtual bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const = 0;
};
```

### AnalyzerConfig 与 Budget

```cpp
struct AnalyzerConfig {
  int32_t tab_size {4};                // 缩进划线使用的 Tab 视觉宽度（列）
  uint32_t max_line_bytes {16384};     // 单行安全截断阈值（UTF-8 字节数，0 表示不截断）
  uint64_t regex_retry_limit {100000}; // Oniguruma 单次匹配回溯步数上限（0 使用库默认值）
  uint32_t approximate_lookback {64};  // APPROXIMATE 视口近似高亮向前热身行数
  bool enable_indent_guides {true};    // 是否启用结构化缩进划线分析
  bool enable_bracket_pairs {true};    // 是否启用结构化括号匹配分析
};

struct Budget {
  uint32_t max_lines {0};                      // 最大处理行数（0 表示不限）
  uint32_t max_bytes {0};                      // 最大处理 UTF-8 字节数（0 表示不限）
  uint64_t max_microseconds {0};               // 最大墙钟耗时微秒数（0 表示不限）
  const std::atomic<bool>* cancel {nullptr};   // 协作取消标志（周期性轮询，置 true 立即中止）
};

struct HighlightQueryOptions {
  ColumnUnit column_unit {ColumnUnit::UTF8_BYTES};
  HighlightMode mode {HighlightMode::APPROXIMATE};
  Budget budget {};
};
```

### Analyzer

```cpp
class Analyzer {
public:
  Analyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source,
           const AnalyzerConfig& config = {});
  ~Analyzer();
  Analyzer(const Analyzer&) = delete;
  Analyzer& operator=(const Analyzer&) = delete;
  Analyzer(Analyzer&&) noexcept;
  Analyzer& operator=(Analyzer&&) noexcept;

  // 在宿主更新 LineSource 后通知行拓扑变更，并执行可选的有限局部收敛检查
  EditResult applyEdits(const LineEdit* edits, size_t count,
                        const Budget& local_budget = {16, 0, 150, nullptr});
  EditResult applyEdit(const LineEdit& edit,
                       const Budget& local_budget = {16, 0, 150, nullptr});

  // 在预算内将精确词法状态前沿增量推进至 target_line（含）
  AdvanceResult advanceHighlight(uint32_t target_line, const Budget& budget = {});

  // 在预算内将结构化 Dyck B-Tree 增量推进至 target_line（含）
  AdvanceResult advanceStructure(uint32_t target_line, const Budget& budget = {});

  // 将 [start_line, start_line + line_count) 的高亮 Token 写入调用方复用的 HighlightResult
  void queryHighlight(uint32_t start_line, uint32_t line_count, HighlightResult& out,
                      const HighlightQueryOptions& options = {});

  // 查询 [start_line, start_line + line_count) 可见区缩进划线
  void queryIndentGuides(uint32_t start_line, uint32_t line_count, IndentGuideResult& out,
                         const Budget& budget = {});

  // 查询 [start_line, start_line + line_count) 可见区括号对
  void queryBracketPairs(uint32_t start_line, uint32_t line_count, BracketResult& out,
                         ColumnUnit column_unit = ColumnUnit::UTF8_BYTES,
                         const Budget& budget = {});

  // O(log N) 跨任意距离查找 (line, col) 处括号的配对伙伴
  bool findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                           ColumnUnit column_unit = ColumnUnit::UTF8_BYTES,
                           const Budget& budget = {});

  uint32_t highlightFrontier() const;       // 精确词法状态前沿（开区间行号）
  uint32_t structureFrontier() const;       // 结构化 Dyck B-Tree 前沿（开区间行号）
  SharedPtr<const Syntax> syntax() const;
  SharedPtr<const LineSource> lineSource() const;
  const AnalyzerConfig& config() const;
};
```

**推荐增量编辑工作流**：
1. 先更新宿主编辑器自己的文本缓冲。
2. 调用 `applyEdit` / `applyEdits` 传入受影响的行拓扑 `[start_line, old_end_line] -> [start_line, new_end_line]`。默认会执行有限局部收敛检查（`{16 行, 0 字节, 150 微秒}`）：绝大多数单行编辑会立刻收敛到后续未改动的缓存尾部，使 `exact_frontier_line` 直接跳回文档末尾（`EditResult::converged == true`）；若希望延后所有推进，可传入 `{}` 作为 `local_budget`。
3. 渲染帧调用 `queryHighlight(visible_start, visible_count, frame_buf, opts)`，跨帧复用 `frame_buf` 以消除堆分配。
4. 若 `!edit_res.converged` 或 `highlightFrontier() < total_lines`，在空闲或后台分片中以 `Budget` 推进 `advanceHighlight` 与 `advanceStructure`。

---

## 高层门面层（`Document` + `DocumentAnalyzer`）

### Document

内置 `LineSource` 实现，按 1024 行分块存储（`kBlockMaxLines = 1024`、`kBlockMinLines = 256`），提供 O(1) 局部修补并完整保留每行换行符风格（`NONE`、`LF`、`CRLF`、`CR`）。

```cpp
class Document : public LineSource {
public:
  explicit Document(U8String uri = "", std::string_view initial_text = {});

  const U8String& uri() const;
  void setText(std::string_view text);
  U8String getText() const;

  uint32_t lineCount() const override;
  bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const override;

  std::string_view lineText(uint32_t line) const;
  LineEnding lineEnding(uint32_t line) const;
  U8String lineTextWithEnding(uint32_t line) const;
  static uint8_t lineEndingWidth(LineEnding ending);

  // 局部编辑并返回供 Analyzer::applyEdit 使用的 LineEdit
  LineEdit patch(const Range& range, std::string_view new_text,
                 ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);
  LineEdit insert(const Position& pos, std::string_view text,
                  ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);
  LineEdit remove(const Range& range,
                  ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);
  LineEdit append(std::string_view text);
};
```

### DocumentAnalyzer

将 `SharedPtr<Document>` 与底层增量 `Analyzer` 组合在一起的同步高层门面：

```cpp
class DocumentAnalyzer {
public:
  DocumentAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<Document> document,
                   const AnalyzerConfig& config = {});

  HighlightResult analyze(ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);
  HighlightResult analyzeRange(LineRange range,
                               ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                               HighlightMode mode = HighlightMode::EXACT);

  HighlightResult patchAndAnalyze(const Range& range, std::string_view new_text,
                                  ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);
  HighlightResult patchAndAnalyzeRange(const Range& range, std::string_view new_text,
                                       LineRange visible_range,
                                       ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

  IndentGuideResult analyzeIndentGuides();
  IndentGuideResult analyzeIndentGuides(LineRange range);

  BracketResult analyzeBracketPairs(ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);
  BracketResult analyzeBracketPairs(LineRange range,
                                    ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                    const Budget& budget = {});

  bool findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                           ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

  // 访问底层核心组件
  Analyzer& core();
  const Analyzer& core() const;
  Document& document();
  const Document& document() const;
  SharedPtr<Document> documentPtr() const;
  SharedPtr<const Syntax> syntax() const;
};
```

---

## 核心数据结构（`types.h`）

### 枚举与坐标

```cpp
enum class ColumnUnit : uint8_t {
  UTF8_BYTES = 0,
  UTF8_CODEPOINTS = 1,
  UTF16_CODE_UNITS = 2
};

enum class LineEnding : uint8_t { NONE = 0, LF = 1, CRLF = 2, CR = 3 };
enum class AdvanceStatus : uint8_t { COMPLETE = 0, BUDGET_EXCEEDED = 1, CANCELLED = 2 };
enum class HighlightMode : uint8_t { EXACT = 0, APPROXIMATE = 1 };

struct Position {
  uint32_t line {0};
  uint32_t column {0};
  // operator<, operator==, operator!=
};

struct Range {
  Position start;   // 闭区间起点
  Position end;     // 半开区间终点（补丁、Token、括号均采用 [start, end)）
  bool contains(const Position& pos) const;
};

struct LineRange {
  uint32_t start_line {0};
  uint32_t line_count {0};
};

struct LineEdit {
  uint32_t start_line {0};    // 首个受影响行（含）
  uint32_t old_end_line {0};  // 编辑前最后一个受影响行（含）
  uint32_t new_end_line {0};  // 编辑后最后一个受影响行（含）
};
```

### 扁平高亮输出（`Token`、`LineEntry`、`HighlightResult`）

```cpp
struct Token {
  uint32_t start {0};      // 按请求 ColumnUnit 计算的起始列
  uint32_t length {0};     // 按请求 ColumnUnit 计算的长度
  uint16_t style_id {0};   // 样式 ID（0 表示默认/无样式）
  uint16_t flags {0};      // 保留位标志
};
static_assert(sizeof(Token) == 12, "Token must be 12 bytes");

constexpr uint8_t kLineFlagTruncated = 1U << 0;

struct LineEntry {
  uint32_t token_offset {0};  // 在 HighlightResult::tokens 中的起始下标
  uint32_t token_count {0};   // 本行连续 Token 数量
  uint32_t end_state {0};     // 行尾内部化词法状态/栈 ID
  uint8_t flags {0};          // 位掩码（kLineFlagTruncated）

  bool isTruncated() const;
};

struct HighlightResult {
  uint32_t start_line {0};
  uint32_t total_line_count {0};
  uint32_t exact_frontier_line {0};
  ColumnUnit column_unit {ColumnUnit::UTF8_BYTES};
  AdvanceStatus status {AdvanceStatus::COMPLETE};
  bool is_approximate {false};

  List<LineEntry> lines;
  List<Token> tokens;

  void clear();                                        // 清空元素但保留容量以便复用
  size_t spanCount() const;                            // 返回 tokens.size()
  TokenView tokensOfLine(size_t relative_line) const;  // 零拷贝切片视图 [begin(), end())
};
```

### 编辑与推进结果摘要

```cpp
struct EditResult {
  bool converged {false};
  uint32_t dirty_start_line {0};
  uint32_t dirty_line_count {0};
  uint32_t exact_frontier_line {0};
};

struct AdvanceResult {
  AdvanceStatus status {AdvanceStatus::COMPLETE};
  uint32_t exact_frontier_line {0};
  uint32_t processed_lines {0};
  bool has_state_change {false};
  uint32_t changed_start_line {0};
  uint32_t changed_line_count {0};
};
```

### 缩进划线与括号匹配

```cpp
enum class ScopeState : uint8_t { START = 0, END = 1, CONTENT = 2 };

struct LineScopeState {
  int32_t nesting_level {0};
  ScopeState scope_state {ScopeState::CONTENT};
  int32_t scope_column {0};
  int32_t indent_level {0};
};

struct IndentGuideLine {
  struct BranchPoint {
    int32_t line {0};
    int32_t column {0};
  };

  int32_t column {0};
  int32_t start_line {0};
  int32_t end_line {0};
  int32_t nesting_level {0};
  int32_t scope_rule_id {-1};   // -1 表示纯缩进回退划线
  bool continues_before {false};
  bool continues_after {false};
  List<BranchPoint> branches;
};

struct IndentGuideResult {
  uint32_t start_line {0};
  uint32_t total_line_count {0};
  List<IndentGuideLine> guide_lines;
  List<LineScopeState> line_states;
  void clear();
};

enum class BracketKind : uint8_t { OPEN = 0, CLOSE = 1 };
enum class BracketMatchState : uint8_t { MATCHED = 0, UNMATCHED = 1, UNKNOWN = 2 };

struct BracketToken {
  Range range;
  Range partner_range;                              // 仅当 state == MATCHED 时有效
  int32_t depth {0};                                // 0 起始括号嵌套深度
  BracketKind kind {BracketKind::OPEN};
  BracketMatchState state {BracketMatchState::UNMATCHED};
};

struct LineBrackets {
  List<BracketToken> tokens;
};

struct BracketResult {
  uint32_t start_line {0};
  uint32_t total_line_count {0};
  List<LineBrackets> lines;
  void clear();
};
```

---

## 可编译 C++17 完整示例

### 示例 1：Engine 初始化与一次性高亮

```cpp
#include <iostream>
#include <string>
#include "sweetline/sweetline.h"

using namespace sweetline;

int main() {
  Engine engine;

  // 注册样式名称到 ID 的映射（样式 ID 模式）
  engine.registerStyle("keyword", 1);
  engine.registerStyle("string", 2);
  engine.registerStyle("comment", 3);
  engine.registerStyle("number", 4);

  // 从文件编译语法规则（失败抛出 SyntaxCompileError）
  try {
    auto syntax = engine.compileFile("syntaxes/cpp.json");
    std::cout << "Loaded syntax: " << syntax->name()
              << " (inline=" << syntax->hasInlineStyles()
              << ", pda=" << syntax->hasPdaTransitions() << ")\n";
  } catch (const SyntaxCompileError& e) {
    std::cerr << "Compile failed [" << e.code() << "] " << e.what()
              << ": " << e.message() << "\n";
    return 1;
  }

  // 一次性全文高亮（支持按语法名或文件名路由）
  const std::string code = "int main() {\n  return 0; // ok\n}\n";
  HighlightResult result = engine.highlightText("main.cpp", code, ColumnUnit::UTF8_CODEPOINTS);

  for (size_t i = 0; i < result.lines.size(); ++i) {
    uint32_t line_no = result.start_line + static_cast<uint32_t>(i);
    for (const Token& tok : result.tokensOfLine(i)) {
      std::cout << "line=" << line_no
                << " [" << tok.start << ", " << (tok.start + tok.length) << ")"
                << " style=" << engine.styleName(tok.style_id) << "\n";
    }
  }

  // 一次性单行分析（显式传递行尾状态）
  List<Token> line_tokens;
  LineEntry e0 = engine.analyzeLine("cpp", "int x = 1; /* start", 0, line_tokens);
  LineEntry e1 = engine.analyzeLine("cpp", "still in comment */", e0.end_state, line_tokens);
  std::cout << "e0 end_state=" << e0.end_state << ", e1 end_state=" << e1.end_state << "\n";
  return 0;
}
```

### 示例 2：高层门面（`Document` + `DocumentAnalyzer`）

```cpp
#include <iostream>
#include "sweetline/sweetline.h"

using namespace sweetline;

int main() {
  Engine engine;
  engine.registerStyle("keyword", 1);
  engine.registerStyle("string", 2);
  engine.registerStyle("comment", 3);
  engine.compileFile("syntaxes/cpp.json");

  auto doc = makeSharedPtr<Document>(
      "src/demo.cpp",
      "int sum(int a, int b) {\n  return a + b;\n}\n");

  // 自动根据 doc->uri() 路由语法（"src/demo.cpp" -> "cpp"）
  auto analyzer = engine.createDocumentAnalyzer(doc);
  if (!analyzer) return 1;

  // 首次全量高亮
  HighlightResult full = analyzer->analyze(ColumnUnit::UTF8_CODEPOINTS);

  // 修补第 1 行（"a + b" -> "a * b"）并仅高亮可见视口 [0, 40)
  Range edit_range {{1, 9}, {1, 14}};
  HighlightResult visible = analyzer->patchAndAnalyzeRange(
      edit_range, "a * b", LineRange{0, 40}, ColumnUnit::UTF8_CODEPOINTS);

  // 结构化缩进划线与括号匹配（由 Dyck 幺半群 B-Tree 驱动）
  IndentGuideResult guides = analyzer->analyzeIndentGuides(LineRange{0, 40});
  BracketResult brackets = analyzer->analyzeBracketPairs(LineRange{0, 40}, ColumnUnit::UTF8_CODEPOINTS);

  // O(log N) 查找 (0, 22) 处 '{' 的配对括号
  Range self_range, partner_range;
  if (analyzer->findMatchingBracket(0, 22, self_range, partner_range)) {
    std::cout << "Matched '{' with '}' at line " << partner_range.start.line
              << ", col " << partner_range.start.column << "\n";
  }

  std::cout << "full_lines=" << full.lines.size()
            << " visible_tokens=" << visible.spanCount()
            << " guides=" << guides.guide_lines.size()
            << " bracket_lines=" << brackets.lines.size() << "\n";
  return 0;
}
```

### 示例 3：核心增量层（自定义 `LineSource` + `Analyzer` + `Budget`）

```cpp
#include <atomic>
#include <iostream>
#include <string>
#include <vector>
#include "sweetline/sweetline.h"

using namespace sweetline;

class EditorBufferLineSource : public LineSource {
public:
  std::vector<std::string> lines;

  uint32_t lineCount() const override {
    return static_cast<uint32_t>(lines.size());
  }

  bool readLine(uint32_t line, std::string_view& out_view, U8String& /*scratch*/) const override {
    if (line >= lines.size()) return false;
    // 零拷贝返回宿主连续行内存视图
    out_view = lines[line];
    return true;
  }
};

int main() {
  Engine engine;
  engine.registerStyle("keyword", 1);
  engine.registerStyle("comment", 3);
  engine.compileFile("syntaxes/cpp.json");

  auto source = makeSharedPtr<EditorBufferLineSource>();
  source->lines = {
      "void run() {",
      "  int value = 1;",
      "}"
  };

  AnalyzerConfig config;
  config.tab_size = 4;
  config.max_line_bytes = 16384;
  config.approximate_lookback = 64;

  auto analyzer = engine.createAnalyzerByFileName("app.cpp", source, config);
  if (!analyzer) return 1;

  // 跨帧复用输出缓冲，避免每帧堆内存分配
  HighlightResult frame_buf;
  std::atomic<bool> cancel_flag {false};

  // 第 1 帧：即时查询视口（APPROXIMATE 模式在超大文件下不阻塞首帧渲染）
  HighlightQueryOptions query_opts;
  query_opts.column_unit = ColumnUnit::UTF8_BYTES;
  query_opts.mode = HighlightMode::APPROXIMATE;
  query_opts.budget = {256, 0, 2000, &cancel_flag};
  analyzer->queryHighlight(0, 50, frame_buf, query_opts);

  // 空闲/后台时间片：按预算推进精确词法与结构前沿
  Budget bg_budget {1024, 0, 2000, &cancel_flag};
  AdvanceResult hl_prog = analyzer->advanceHighlight(source->lineCount() - 1, bg_budget);
  AdvanceResult st_prog = analyzer->advanceStructure(source->lineCount() - 1, bg_budget);

  // 宿主先修改自身文本缓冲，再通知 Analyzer 行拓扑变化
  source->lines[1] = "  int value = 42; /* comment */";
  LineEdit edit {1, 1, 1};
  EditResult edit_res = analyzer->applyEdit(edit);  // 默认局部收敛预算 {16, 0, 150us}

  // 复用 frame_buf 容量执行精确视口查询
  query_opts.mode = HighlightMode::EXACT;
  analyzer->queryHighlight(0, 50, frame_buf, query_opts);

  // O(log N) 查找匹配括号
  Range self_r, partner_r;
  bool matched = analyzer->findMatchingBracket(0, 11, self_r, partner_r, ColumnUnit::UTF8_BYTES);

  std::cout << "hl_done=" << (hl_prog.status == AdvanceStatus::COMPLETE)
            << " st_done=" << (st_prog.status == AdvanceStatus::COMPLETE)
            << " converged=" << edit_res.converged
            << " matched=" << matched << "\n";
  return 0;
}
```
