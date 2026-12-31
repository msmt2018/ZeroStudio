# SweetLine 与主流语法高亮引擎对比

SweetLine 是一套面向真实产品交付的跨平台语法高亮与结构分析引擎。核心采用 C++17 实现，围绕**混合分层词法器**、**下推自动机（PDA）状态栈**、**纯状态分块增量缓存**与 **Dyck 幺半群 B-Tree** 构建，在实现超过 `1000 万行/秒` 状态扫描与 `4 字节/行` 状态内存的同时，提供覆盖 8 大平台的原生绑定能力。

## 产品定位

- **面向编辑器与大文件的增量内核，而不只是静态代码块渲染器：** 原生围绕零拷贝宿主文本源（`LineSource`）、带预算与可取消的后台推进（`Budget`）、即时近似到精确视口查询（`APPROXIMATE` → `EXACT`）以及增量结构分析（括号匹配与缩进导引线）设计。
- **开放、声明式、运行时可编译的语法系统：** 内置 `110+`（`112` 份）JSON 语法规则，由 `Engine::compileJson()` / `Engine::compileFile()` 在运行时编译为不可变、线程安全的 `Syntax` 对象。开发者无需重编译引擎即可编写、组合（`fragments`、`importSyntax`）并加载自定义语言。
- **单一原生内核统一交付 8 大平台：** 通过 C++17 头文件（`sweetline/sweetline.h`）与统一 C ABI（`sweetline/c_sweetline.h`）原生支持 **Android（JNI）**、**Apple（iOS/macOS Swift/ObjC）**、**C#（.NET P/Invoke）**、**Emscripten（WebAssembly）**、**Flutter（Dart FFI）**、**Java 22（FFM）**、**KMP（Kotlin Multiplatform）** 与 **OHOS（HarmonyOS NAPI）**。

---

## SweetLine 核心架构特性

1. **混合分层词法引擎与首字节分发**
   - 每个词法状态编译为 **256 项首字节分发表**，并结合单遍 128 位 ASCII 行存在掩码与单调标识符结束游标（避免超长标识符上的二次方重复扫描）。
   - 规则在编译期自动下沉到语义完全等价的最快执行层级：
     - **`memchr` 加速的 `delimited` 扫描器**：用于字符串与注释（带首字节触发过滤的 `innerState` 子状态展开，以及自动多行 PDA 续行状态）。
     - **O(1) 扁平开放寻址 `KeywordTable`**：用于声明式 `keywords` / 合并 `useKeywords` 与自动提取的关键字正则分支，并配合精确字面量与批量兜底快路径。
     - **编译期预确定化、无锁 ASCII `TokenDfa`（`LazyDFA` / `TokenDfa`，最高 256 状态）**：覆盖纯 ASCII 单样式正则。
     - **锚定 Oniguruma 回退引擎**：用于多捕获组、`subStates`、前后顾断言、Unicode 属性及非 ASCII 回退——并由 `AnalyzerConfig::regex_retry_limit`（默认 `100,000` 次回溯上限，防 ReDoS）与 `AnalyzerConfig::max_line_bytes`（默认 `16,384` 字节，按 UTF-8 码点边界截断防超长行卡顿）双重兜底。
   - 编译期 **State-Only 边界跳过过滤器**（`NEVER_CHANGES`、`LITERALS`、`BYTE_MASK`）让 `advanceHighlight()` 直接跳过不可能改变行尾状态的普通代码行，实现 **>10M lines/sec** 的精确状态扫描吞吐。
2. **下推自动机（PDA）状态栈**
   - 原生支持 `push`、`pop`、`onLineEndPop` 与栈顶替换 `state`，底层通过驻留式 `StateStackTable` 支持最高 **64 层**嵌套深度。
   - 无需手写 `jsxTag1..4` 或 `blockComment1..4` 等深度展开状态，即可准确处理嵌套块注释（OCaml、Rust、Kotlin）、模板字符串插值（`${...}`）与嵌套 JSX/TSX 标签/表达式；每条唯一栈路径仍驻留为 32 位 ID，不增加每行状态存储体积。
3. **纯状态增量缓存（`ChunkedStateTable`）与零拷贝 `LineSource`**
   - 仅缓存紧凑的 32 位驻留行尾状态（**4 字节/行**，按 2048 行分块延迟分配到已分析前沿），渲染视口时按需生成 token，不保留整份文档的 token 列表或 AST。
   - `applyEdit` / `applyEdits` 支持 O(1) 局部行拓扑编辑与**可复用尾部收敛（tail convergence）**：重扫行尾状态一旦与旧尾部一致即刻终止，直接复用文档剩余全部状态。
   - 通过零拷贝 `LineSource` 接口直接对接宿主编辑器的 PieceTree / Rope / mmap 缓冲区（打开大文件无需复制文本）；对无外部缓冲区的场景，也内置了 1024 行分块的 `Document` 与同步门面 `DocumentAnalyzer`（完整保留 LF/CRLF/CR 换行符）。
   - 支持按行数/字节数/微秒数限额与原子取消令牌的协作式推进（`Budget`），并在精确前沿尚未到达目标视口时支持 **`HighlightMode::APPROXIMATE` → `HighlightMode::EXACT`** 渐进渲染（默认向前回看 `64` 行即时出帧）。
4. **统一 Dyck 幺半群 B-Tree（`DyckStructureTree`）**
   - 在行序列上维护游程编码（RLE）的 Dyck 语言幺半群摘要 B-Tree（128 行叶节点、32 路内部节点），行插入/删除时 O(log N) 增量更新并保留未受影响的尾部叶子。
   - 提供 **O(log N) 任意距离括号伙伴查找**（`findMatchingBracket`，跨越数十万行仍为数十微秒级）、视口彩虹括号查询（`queryBracketPairs`）以及增量缩进导引线分析（`queryIndentGuides`，对 Python `:` 等缩进驱动作用域使用检查点扫描回退）。
5. **多编码列单位与 12 字节零分配扁平缓冲区**
   - 每次查询可直接指定 `ColumnUnit`（`UTF8_BYTES`、`UTF8_CODEPOINTS`、`UTF16_CODE_UNITS`），纯 ASCII 行走零转换快路径。
   - 输出紧凑的 **12 字节扁平 `Token`** 数组（`start`、`length`、`style_id`、`flags`）与 `LineEntry` 切片描述，写入调用方复用的 `HighlightResult` / `sl_highlight_out_t` 缓冲区，实现渲染帧零堆分配。

---

## 与主流技术路线的核心差异

### SweetLine vs. Prism / highlight.js

- **Prism** 与 **highlight.js** 在网页静态代码块、文档站和博客场景中开箱即用，接入成本极低。
- 它们属于无状态全量正则高亮器，不提供文档级增量更新、预算/取消调度、结构化括号树或原生跨平台 C ABI。
- **SweetLine** 面向交互式编辑器、超大文件查看器和多端 SDK，同时也通过 `Engine::highlightText()` 提供高性能单次静态高亮。

### SweetLine vs. VS Code TextMate（`vscode-textmate`）/ Shiki

- **TextMate / Shiki** 拥有最庞大的社区语法与 VS Code 主题生态，适合直接复用现成 `.tmLanguage` 与主题配置，Shiki 在前端构建期/静态高亮方面体验成熟。
- TextMate 语法主要依赖通用 Oniguruma 正则栈执行，且通常在 JS/WASM 内存中保留逐行 token 缓存；面对超长行或 10 万～100 万行大文件时通常需要激进截断。
- **SweetLine** 同属高表达力状态词法路线——并进一步提供一等 **PDA 状态栈**（`push`/`pop`/`onLineEndPop`）、显式 `subState`/`subStates`、`importSyntax` 以及声明式 `keywords`/`delimited`——同时把高频路径编译到原生 `memchr`、O(1) `KeywordTable`、无锁 ASCII `TokenDfa` 与 State-Only 跳过过滤器。其状态内存仅 **4 字节/行**，并内置 Dyck 幺半群 B-Tree 支撑括号匹配与缩进导引线。

### SweetLine vs. Tree-sitter / Lezer

- **Tree-sitter** 与 **Lezer** 构建完整的增量**具体语法树（CST）**，在超越高亮的深度代码智能领域（AST 查询、结构化折叠、选区扩展、大纲提取、重构）拥有最高上限。
- 相应代价是更高的文档内存占用（保留整棵语法树）、需要借助语法生成器编写并维护 LR/GLR 语法（常需编译为原生或 WASM 二进制），以及大范围语法错误或结构变动时的树更新成本。
- **SweetLine** 聚焦高性能语法高亮、缩进导引线与 O(log N) 括号匹配：JSON 语法编写轻量且支持运行时直接热加载，状态内存低至 4 字节/行，配合零拷贝 `LineSource` 可在亚毫秒内打开并渲染百万行文件。

### SweetLine vs. Pygments

- **Pygments** 拥有极为丰富的 Python 词法器库（`500+` 语言）与多种输出格式（HTML、LaTeX、ANSI、RTF），非常适合 Python 工具链和静态文档生成。
- 受限于 Python 运行时与非增量设计，它不适用于 60/120 fps 原生交互编辑器或低内存多端 SDK 集成。

---

## 多维度架构对比

| 维度 | SweetLine | VS Code TextMate / Shiki | Tree-sitter / Lezer | Prism / highlight.js | Pygments |
| --- | --- | --- | --- | --- | --- |
| **核心分析模型** | 混合分层词法器（`memchr` + `KeywordTable` + `TokenDfa` + Oniguruma）+ PDA 状态栈 + Dyck B-Tree | 基于规则栈的 Oniguruma 正则状态机 | 增量 GLR / LR 解析器（完整 CST） | 单遍/递归正则分词器 | Python 有状态正则词法器 |
| **嵌套与状态表达力** | 显式 PDA 栈（`push`/`pop`/`onLineEndPop`，64 层）、`subStates`、`importSyntax` | Begin/End 规则栈与 repository | 完整上下文无关语法树 | 有限 / 无跨行状态 | 基于栈的词法状态 |
| **增量编辑能力** | O(1) 分块 `LineEdit` + 尾部收敛复用；支持预算与取消 | 行状态栈复用 + 逐行重分词（Shiki 偏静态） | 增量局部子树重解析 | 不支持 | 不支持 |
| **大文件打开与跳转** | 零拷贝 `LineSource` + 即时 `APPROXIMATE`→`EXACT` 视口查询 | 需从头推进或限制行数 | 需首次全量解析（或分片推进） | 仅支持全量扫描 | 仅支持全量扫描 |
| **状态 / 结构内存** | **4 字节/行** 懒分配 `ChunkedStateTable` + 紧凑 RLE Dyck B-Tree；token 按需生成 | JS/WASM 规则栈 + 行 token 缓存 | 持久保留整文档 CST 节点 | 完整 DOM / token 树 | 完整 token 流 |
| **超长行与 ReDoS 防护** | 线性时间 `memchr`/`TokenDfa` + `regex_retry_limit` + UTF-8 对齐 `max_line_bytes` | Oniguruma 超时 / 宿主行长截断 | 线性解析；视外部 scanner 而定 | 复杂正则易受超长行影响（需截断） | Python 正则；视词法器实现 |
| **括号匹配与缩进导引线** | 内置 Dyck 幺半群 B-Tree：O(log N) 任意距离 `findMatchingBracket` + 增量缩进导引线 | 需编辑器额外实现 | 可基于 CST 查询推导 | 未内置 | 未内置 |
| **列坐标编码单位** | 每次查询原生支持 `UTF8_BYTES`、`UTF8_CODEPOINTS`、`UTF16_CODE_UNITS` | UTF-16（JS 宿主） | UTF-8 字节 / UTF-16（Tree-sitter）/ UTF-16（Lezer） | UTF-16（JS 宿主） | Unicode 码点（Python） |
| **跨平台交付能力** | C++17 + C ABI + 8 平台原生绑定（Android、Apple、C#、Emscripten、Flutter、Java 22、KMP、OHOS） | JS/TS + WASM（`vscode-oniguruma`） | C 核心 + 多语言绑定（Tree-sitter）/ JS（Lezer） | JS / Web | Python |
| **语法与主题生态** | 开放 JSON 体系（内置 `110+` 语法）+ 外部/内联样式 | 最庞大的生态（VS Code 语法与主题） | 成熟的 parser 语法生态 | 成熟的 Web 生态 | 庞大的 Python 词法器生态 |

---

## API 与产品接口能力

SweetLine 提供清晰的双层 C++17 接口（`include/sweetline/sweetline.h`）以及等价的统一 C ABI（`include/sweetline/c_sweetline.h`）：

- **编译与样式管理：`Engine` 与 `Syntax`**
  - `Engine::compileJson()` / `Engine::compileFile()`（支持外部样式 ID 模式或 `inline_style = true`）
  - `Engine::registerStyle()`、`Engine::defineMacro()`、`Engine::findSyntaxByName()`、`Engine::findSyntaxByFileName()`
  - 不可变、线程安全的 `Syntax`（`palette()`、`hasInlineStyles()`、`hasPdaTransitions()`），可在多线程间直接共享
  - 一次性便捷接口：`Engine::highlightText()`、`Engine::analyzeLine()`、`Engine::analyzeIndentGuides()`、`Engine::analyzeBracketPairs()`
- **零拷贝核心增量引擎：`LineSource` 与 `Analyzer`**
  - `LineSource`（`lineCount()`、`readLine()`），零拷贝对接宿主 PieceTree / Rope / mmap 文本存储
  - `Analyzer::applyEdit()` / `applyEdits()` 返回 `EditResult`（是否收敛、脏行区间、精确前沿）
  - `Analyzer::advanceHighlight()` 与 `Analyzer::advanceStructure()` 支持 `Budget{max_lines, max_bytes, max_microseconds, cancel}`
  - `Analyzer::queryHighlight()` 写入可复用的 `HighlightResult`（`LineEntry[]` + 12 字节扁平 `Token[]`），支持 `HighlightQueryOptions{column_unit, mode, budget}`
  - `Analyzer::queryIndentGuides()`、`Analyzer::queryBracketPairs()`、`Analyzer::findMatchingBracket()`
- **内置托管文档门面：`Document` 与 `DocumentAnalyzer`**
  - 内置 1024 行分块 `Document`（`patch`、`insert`、`remove`、`append`，保留 LF/CRLF/CR）
  - 同步高层接口：`analyze`、`analyzeRange`、`patchAndAnalyze`、`patchAndAnalyzeRange`、`analyzeIndentGuides`、`analyzeBracketPairs`、`findMatchingBracket`

---

## SweetLine 实测性能画像（`Release -O3`）

> **基准测试说明：** 不同引擎运行在完全不同的宿主环境（C++ 原生、V8/JS、WASM、Python），语法覆盖粒度与内存分配策略差异显著。为避免跨运行时、跨测试口径的失真对比，下文不拼凑第三方引擎的估算数据，而是直接给出来自 `tests/large_file_perf_test.cpp`（`./build/bin/unit_tests "[.perf_report]"`，完整 `syntaxes/cpp.json` 语法，Apple Silicon macOS）的**可复现 SweetLine `Release -O3` 实测结果**。

### 1. 超长单行线性扩展性（不截断，`max_line_bytes = 0`，C++ 语法）

在完全关闭行截断的情况下，从 2 KB 到 40 KB 单行仍保持严格的 O(L) 线性耗时：

| 单行长度 | 密集 C++ 代码行 | 纯空格行 |
| --- | --- | --- |
| `2 KB` | `0.143 ms` | `0.056 ms` |
| `10 KB` | `0.690 ms` | `0.088 ms` |
| `20 KB` | `1.454 ms` | `0.181 ms` |
| `40 KB` | `2.822 ms` | `0.352 ms` |

*（在默认 `AnalyzerConfig::max_line_bytes = 16384` 配置下，数 MB 级压缩单行会按 UTF-8 码点边界安全截断，并通过 `LineEntry::isTruncated()` 告知调用方。）*

### 2. 超大文件核心 `Analyzer`（零拷贝 `LineSource`，C++ 语法）

| 操作项 | 10 万行（`2.89 MB`） | 100 万行（`28.93 MB`） |
| --- | --- | --- |
| `Analyzer` 初始化（零拷贝 `LineSource`） | `0.032 ms` | `0.361 ms` |
| 首屏视口高亮 `queryHighlight(0, 50)` | `0.119 ms` | `0.130 ms` |
| 瞬间跳转文件末尾 `queryHighlight(末尾 50 行, APPROXIMATE)` | `0.094 ms` | `0.088 ms` |
| 全文精确状态扫描 `advanceHighlight(0..EOF)` | `7.934 ms`（`12.60 M lines/s`） | `92.156 ms`（`10.85 M lines/s`） |
| 文件末尾精确视口 `queryHighlight(末尾 50 行, EXACT)` | `0.106 ms` | `0.104 ms` |
| 单字符编辑 `applyEdit(第 10 行 +1 字符)` | `0.029 ms` | `0.004 ms` |
| 插入换行 `applyEdit(第 10 行 +换行)` | `0.009 ms` | `0.009 ms` |
| 完整 Dyck B-Tree 构建 `advanceStructure(0..EOF)` | `8.245 ms` | `84.294 ms` |
| `queryIndentGuides(末尾 50 行)` | `0.054 ms` | `0.028 ms` |
| `queryBracketPairs(末尾 50 行)` | `0.025 ms` | `0.028 ms` |
| 跨全文括号查找 `findMatchingBracket(第 0 行 -> 末尾行)` | `0.021 ms` | `0.017 ms` |
| Dyck B-Tree 启用时的插入换行编辑 | `0.009 ms` | `0.015 ms` |

### 3. 内置 `Document` + `DocumentAnalyzer` 门面（10 万行，C++ 语法）

| 操作项 | 10 万行（`2.89 MB`） |
| --- | --- |
| `Document` 构造（1024 行分块存储） | `4.755 ms` |
| `analyzeRange({0, 50})` | `0.153 ms` |
| `patchAndAnalyzeRange(第 10 行 +1 字符, {0, 50})` | `0.085 ms` |
| `patchAndAnalyzeRange(第 10 行 +换行, {0, 50})` | `0.103 ms` |
| `analyzeRange(末尾 50 行, EXACT)`（含推进完整状态前沿） | `9.510 ms` |
| `analyzeIndentGuides(末尾 50 行)`（含首次构建 Dyck 树） | `9.491 ms` |
| `analyzeBracketPairs(末尾 50 行)`（复用已构建 Dyck 树） | `0.018 ms` |

### 4. 内存占用特征

- **词法状态缓存：** 固定 **4 字节/行**（`ChunkedStateTable`），按 2048 行分块仅延迟分配至已扫描前沿（100 万行全扫描仅约 4 MiB，未扫描尾部接近零开销）。
- **Token 输出缓冲：** 扁平 **12 字节/token** 数组写入调用方复用的 `HighlightResult` / `sl_highlight_out_t`，不常驻逐行堆对象或语法树。

---

## 选型建议

**以下场景最适合选择 SweetLine：**
- 需要用一套统一 C++17 内核覆盖 **Android、Apple、C#、Emscripten/WASM、Flutter、Java 22、KMP、OHOS** 的跨平台代码编辑器、代码查看器或 SDK
- 要求 10 万～100 万行超大文件瞬间打开、亚毫秒级视口渲染，并支持零拷贝宿主文本源、时间预算与可取消后台扫描
- 需要运行时可热加载的开放 JSON 语法体系，以及对嵌套块注释、JSX/TSX、模板插值（PDA）和嵌入语言（`importSyntax`）的精细控制
- 希望无需引入完整解析器即可原生获得 O(log N) 跨全文括号匹配、彩虹括号与增量缩进导引线

**以下场景其他方案可能更合适：**
- **网页静态代码块渲染**且希望直接复用 VS Code 主题：`Shiki`、`Prism` 或 `highlight.js`
- **JS/Electron 环境中直接复用大量现成 `.tmLanguage` 语法：** `vscode-textmate` / `Shiki`
- **需要完整具体语法树（CST）** 以支持结构化重构、AST 代码折叠、符号大纲或语义查询：`Tree-sitter` 或 `Lezer`
- **Python 生态静态文档多格式导出**（LaTeX/RTF/HTML/ANSI）：`Pygments`
