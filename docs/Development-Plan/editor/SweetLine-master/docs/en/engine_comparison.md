# SweetLine vs. Mainstream Syntax Highlighting Engines

SweetLine is a cross-platform syntax highlighting and structural code analysis engine engineered for production editors, large-file viewers, and multi-platform SDKs. Built in C++17 around a hybrid tiered lexer, a Pushdown Automaton (PDA) state stack, a state-only chunked incremental cache, and a Dyck Monoid B-Tree, it combines multi-million-lines-per-second scanning with 4-byte-per-line state memory and native bindings across 8 platforms.

## Product Positioning

- **Editor-grade incremental core, not just a static renderer:** Designed around zero-copy host text buffers (`LineSource`), budgeted/cancellable background advancement (`Budget`), instant approximate-to-exact viewport queries (`APPROXIMATE` → `EXACT`), and incremental structural analysis (brackets and indent guides).
- **Open, declarative, compilable grammar system:** Ships with `110+` (`112`) bundled JSON grammars compiled at runtime via `Engine::compileJson()` / `Engine::compileFile()` into immutable, thread-safe `Syntax` objects. Developers can author, compose (`fragments`, `importSyntax`), and load custom grammars without recompiling the engine.
- **Single native core across 8 platforms:** Delivered through C++17 headers (`sweetline/sweetline.h`) and a unified C ABI (`sweetline/c_sweetline.h`) powering **Android (JNI)**, **Apple (iOS/macOS Swift/ObjC)**, **C# (.NET P/Invoke)**, **Emscripten (WebAssembly)**, **Flutter (Dart FFI)**, **Java 22 (FFM)**, **KMP (Kotlin Multiplatform)**, and **OHOS (HarmonyOS NAPI)**.

---

## SweetLine Architecture Highlights

1. **Hybrid Tiered Lexer & First-Byte Dispatch**
   - Every lexical state compiles into a **256-entry first-byte dispatch table** paired with a single-pass 128-bit ASCII line presence bitmask and monotonic identifier-end cursor (preventing quadratic rescans on multi-kilobyte identifiers).
   - Rules compile automatically to their fastest exact execution tier:
     - **`memchr`-accelerated `delimited` scanner** for strings and comments (with trigger-byte-gated `innerState` expansion and automatic multi-line PDA continuation).
     - **O(1) flat open-addressed `KeywordTable`** for declarative `keywords` / merged `useKeywords` and auto-extracted keyword alternations, plus exact-literal and bulk catch-all fast paths.
     - **Compile-time pre-determinized, lock-free ASCII `TokenDfa`** (`LazyDFA` / `TokenDfa`, up to 256 states) for single-style regular expressions.
     - **Anchored Oniguruma fallback** for multi-capture groups, `subStates`, lookarounds, Unicode properties, and non-ASCII bailout — guarded by `AnalyzerConfig::regex_retry_limit` (default `100,000` backtracking retries, ReDoS guard) and `AnalyzerConfig::max_line_bytes` (default `16,384` bytes, UTF-8-boundary-aligned long-line protection).
   - Compile-time **State-Only Boundary Skip Filters** (`NEVER_CHANGES`, `LITERALS`, `BYTE_MASK`) allow `advanceHighlight()` to skip lines that cannot alter end-of-line lexical state, achieving **>10M lines/sec** exact frontier scanning.
2. **Pushdown Automaton (PDA) State Stack**
   - Supports first-class `push`, `pop`, `onLineEndPop`, and stack-top `state` transitions via an interned `StateStackTable` (nesting depth up to **64**).
   - Cleanly models arbitrarily nested block comments (OCaml, Rust, Kotlin), template string interpolations (`${...}`), and nested JSX/TSX tags and expressions without depth-unrolled duplicate states (`jsxTag1..4`), while still interning each stack path to a 32-bit ID.
3. **State-Only Incremental Cache (`ChunkedStateTable`) & Zero-Copy `LineSource`**
   - Stores only compact 32-bit interned lexical end-states (**4 bytes/line**, lazy allocation in 2048-line chunks up to the analyzed frontier), generating tokens on demand for the queried viewport rather than retaining full-document token lists or ASTs.
   - Supports O(1) local line edits (`applyEdit` / `applyEdits`) with **reusable-tail convergence**: once re-lexed end-states match the cached tail, the rest of the file is reused immediately.
   - Integrates directly with host PieceTree/rope/mmap buffers via `LineSource` (zero file duplication on open), or uses the built-in 1024-line chunked `Document` facade (`DocumentAnalyzer`) preserving LF/CRLF/CR line endings.
   - Supports cooperative line/byte/time budgets and atomic cancellation (`Budget`), plus instant **`HighlightMode::APPROXIMATE`** viewport rendering (via local lookback, default `64` lines) while advancing toward **`HighlightMode::EXACT`** in the background.
4. **Unified Dyck Monoid B-Tree (`DyckStructureTree`)**
   - Maintains run-length encoded Dyck-language monoid summaries across a B-Tree of lines (128-line leaves, 32-way internal nodes), updating incrementally in O(log N) on line insertions/deletions while preserving untouched trailing leaves.
   - Delivers **O(log N) arbitrary-distance bracket matching** (`findMatchingBracket` across hundreds of thousands of lines), viewport rainbow brackets (`queryBracketPairs`), and incremental indent guides (`queryIndentGuides`, plus checkpointed fallback for indentation-driven scopes like Python `:`).
5. **Native Multi-Encoding Columns & Flat Zero-Allocation Buffers**
   - Emits tokens directly in the caller's chosen `ColumnUnit` (`UTF8_BYTES`, `UTF8_CODEPOINTS`, or `UTF16_CODE_UNITS`) with a pure-ASCII fast path.
   - Writes contiguous **12-byte flat `Token`** structs (`start`, `length`, `style_id`, `flags`) and `LineEntry` descriptors into reusable caller-owned `HighlightResult` / `sl_highlight_out_t` buffers for zero-allocation frame rendering.

---

## Core Architectural Differences from Mainstream Routes

### SweetLine vs. Prism / highlight.js

- **Prism** and **highlight.js** excel at zero-friction static highlighting in web browsers, documentation sites, and blog code blocks.
- They are stateless/full-pass regex highlighters without incremental document state, budgeted background scanning, structural bracket trees, or native cross-platform FFI cores.
- **SweetLine** targets interactive editors, large-file viewers, and multi-platform applications while also providing fast one-shot static highlighting (`Engine::highlightText()`).

### SweetLine vs. VS Code TextMate (`vscode-textmate`) / Shiki

- **TextMate / Shiki** lead in ecosystem breadth: thousands of community TextMate grammars and VS Code themes are immediately reusable, and Shiki makes static web/build-time rendering effortless.
- TextMate grammars rely heavily on general Oniguruma regex evaluation over a rule stack and typically cache tokenized lines in JS/WASM memory, making ultra-long lines and 100k–1M-line files expensive unless capped aggressively.
- **SweetLine** shares the expressive stateful-lexer lineage — and adds a **PDA stack** (`push`/`pop`/`onLineEndPop`), explicit `subState`/`subStates`, `importSyntax`, and declarative `keywords`/`delimited` — while compiling hot paths into native `memchr`, O(1) `KeywordTable`, lock-free ASCII `TokenDfa`, and state-only skip filters. It retains only **4 bytes/line** of state and pairs lexing with a Dyck Monoid B-Tree for brackets and indent guides.

### SweetLine vs. Tree-sitter / Lezer

- **Tree-sitter** and **Lezer** build full incremental **Concrete Syntax Trees (CSTs)**, giving them the highest ceiling for deep structural tasks beyond highlighting: AST queries, semantic code folding, structural selection, symbol outlines, and refactoring.
- That structural power comes with higher memory per document (retaining syntax trees), grammar authoring via parser generators (handling LR/GLR conflicts), and tree-rebuild overhead when edits invalidate large subtrees.
- **SweetLine** focuses specifically on high-speed highlighting, indent guides, and O(log N) bracket matching: JSON grammars are fast to author and load at runtime without C/WASM grammar compilation, state memory stays at 4 bytes/line, and ultra-large files open in sub-millisecond time with zero copy.

### SweetLine vs. Pygments

- **Pygments** offers a huge Python lexer catalog (`500+` languages) and rich output formatters (HTML, LaTeX, ANSI, RTF) ideal for Python toolchains and static document pipelines.
- Being Python-based and non-incremental, it is not designed for interactive 60/120 fps native editors or low-memory mobile/desktop SDK embedding.

---

## Multidimensional Architectural Comparison

| Dimension | SweetLine | VS Code TextMate / Shiki | Tree-sitter / Lezer | Prism / highlight.js | Pygments |
| --- | --- | --- | --- | --- | --- |
| **Core analysis model** | Hybrid tiered lexer (`memchr` + `KeywordTable` + `TokenDfa` + Oniguruma) + PDA stack + Dyck B-Tree | Stack-based Oniguruma regex state machine | Incremental GLR / LR parser (full CST) | Single-pass / recursive regex tokenizer | Python stateful regex lexer |
| **Nesting & state control** | Explicit PDA stack (`push`/`pop`/`onLineEndPop`, depth 64), `subStates`, `importSyntax` | Begin/end rule stack with repository patterns | Full context-free parse tree | Limited / stateless | Stack-based lexer states |
| **Incremental editing** | O(1) chunked `LineEdit` + reusable-tail convergence; budgeted & cancellable | Line-state stack reuse with per-line re-tokenization (Shiki static) | Incremental subtree re-parsing | Not supported | Not supported |
| **Large-file open & viewport jump** | Zero-copy `LineSource` + instant `APPROXIMATE`→`EXACT` viewport queries | Requires scanning from line 0 or capping line count | Requires initial full parse (or incremental chunks) | Full-text pass only | Full-text pass only |
| **State / structure memory** | **4 bytes/line** lazy `ChunkedStateTable` + compact RLE Dyck B-Tree; tokens generated on demand | JS/WASM rule stacks + cached line token arrays | Retained CST nodes across document | Full DOM / token tree | Full token stream |
| **Ultra-long line & ReDoS guard** | Linear-time `memchr`/`TokenDfa` + `regex_retry_limit` + UTF-8-aligned `max_line_bytes` | Oniguruma timeout / host line-length cutoff | Linear parser; depends on external scanner | Vulnerable to complex regexes unless truncated | Python regex; depends on lexer |
| **Bracket matching & indent guides** | Built-in Dyck Monoid B-Tree: O(log N) arbitrary-distance `findMatchingBracket` + incremental indent guides | Separate editor service required | Derived from CST queries | Not built-in | Not built-in |
| **Column coordinate units** | Native `UTF8_BYTES`, `UTF8_CODEPOINTS`, `UTF16_CODE_UNITS` per query | UTF-16 (JS host) | UTF-8 bytes / UTF-16 (Tree-sitter) / UTF-16 (Lezer) | UTF-16 (JS host) | Unicode code points (Python) |
| **Cross-platform delivery** | C++17 + C ABI + 8 native bindings (Android, Apple, C#, Emscripten, Flutter, Java 22, KMP, OHOS) | JS/TS + WASM (`vscode-oniguruma`) | C core + many language bindings (Tree-sitter) / JS (Lezer) | JS / Web | Python |
| **Grammar & theme ecosystem** | Open JSON (`110+` bundled grammars) + external/inline styles | Largest ecosystem (VS Code grammars & themes) | Large grammar ecosystem | Mature web ecosystem | Very large Python lexer ecosystem |

---

## API and Product Interface Surface

SweetLine exposes a clean two-layer C++17 API (`include/sweetline/sweetline.h`) mirrored in its unified C ABI (`include/sweetline/c_sweetline.h`):

- **Compilation & Style Registry — `Engine` & `Syntax`**
  - `Engine::compileJson()` / `Engine::compileFile()` (external style ID mode or `inline_style = true`)
  - `Engine::registerStyle()`, `Engine::defineMacro()`, `Engine::findSyntaxByName()`, `Engine::findSyntaxByFileName()`
  - Immutable, thread-safe `Syntax` (`palette()`, `hasInlineStyles()`, `hasPdaTransitions()`) safe to share across threads
  - One-shot helpers: `Engine::highlightText()`, `Engine::analyzeLine()`, `Engine::analyzeIndentGuides()`, `Engine::analyzeBracketPairs()`
- **Zero-Copy Core Incremental Engine — `LineSource` & `Analyzer`**
  - `LineSource` (`lineCount()`, `readLine()`) for zero-copy integration with PieceTree / rope / mmap host buffers
  - `Analyzer::applyEdit()` / `applyEdits()` returning `EditResult` (convergence flag, dirty range, exact frontier)
  - `Analyzer::advanceHighlight()` & `Analyzer::advanceStructure()` with `Budget{max_lines, max_bytes, max_microseconds, cancel}`
  - `Analyzer::queryHighlight()` into reusable `HighlightResult` (`LineEntry[]` + flat 12-byte `Token[]`) with `HighlightQueryOptions{column_unit, mode, budget}`
  - `Analyzer::queryIndentGuides()`, `Analyzer::queryBracketPairs()`, `Analyzer::findMatchingBracket()`
- **Managed Document Facade — `Document` & `DocumentAnalyzer`**
  - Built-in 1024-line chunked `Document` (`patch`, `insert`, `remove`, `append`, preserving LF/CRLF/CR)
  - Synchronous convenience methods: `analyze`, `analyzeRange`, `patchAndAnalyze`, `patchAndAnalyzeRange`, `analyzeIndentGuides`, `analyzeBracketPairs`, `findMatchingBracket`

---

## Verified SweetLine Performance Profile (`Release -O3`)

> **Benchmark Transparency Note:** Cross-engine numbers depend heavily on host runtime (C++ native vs. V8/JS vs. WASM vs. Python), grammar complexity, token-allocation model, and hardware. Rather than juxtaposing synthetic or stale third-party numbers from different runtimes, the tables below report **reproducible SweetLine `Release -O3` measurements** captured directly from `tests/large_file_perf_test.cpp` (`./build/bin/unit_tests "[.perf_report]"` using the full `syntaxes/cpp.json` grammar on Apple Silicon macOS).

### 1. Ultra-Long Single Line Linearity (Untruncated, `max_line_bytes = 0`, C++)

Demonstrates linear O(L) scaling across 2 KB → 40 KB single lines even with truncation disabled:

| Line Length | Dense C++ Code | Pure Spaces |
| --- | --- | --- |
| `2 KB` | `0.143 ms` | `0.056 ms` |
| `10 KB` | `0.690 ms` | `0.088 ms` |
| `20 KB` | `1.454 ms` | `0.181 ms` |
| `40 KB` | `2.822 ms` | `0.352 ms` |

*(With the default `AnalyzerConfig::max_line_bytes = 16384`, pathological multi-megabyte minified lines are safely truncated at a UTF-8 codepoint boundary and flagged via `LineEntry::isTruncated()`.)*

### 2. Large-File Core `Analyzer` (Zero-Copy `LineSource`, C++)

| Operation | 100k Lines (`2.89 MB`) | 1,000k Lines (`28.93 MB`) |
| --- | --- | --- |
| `Analyzer` open (zero-copy `LineSource`) | `0.032 ms` | `0.361 ms` |
| First viewport frame `queryHighlight(0, 50)` | `0.119 ms` | `0.130 ms` |
| Instant bottom jump `queryHighlight(bottom 50, APPROXIMATE)` | `0.094 ms` | `0.088 ms` |
| Full exact state scan `advanceHighlight(0..EOF)` | `7.934 ms` (`12.60 M lines/s`) | `92.156 ms` (`10.85 M lines/s`) |
| Exact bottom viewport `queryHighlight(bottom 50, EXACT)` | `0.106 ms` | `0.104 ms` |
| Local edit `applyEdit(line 10, +1 char)` | `0.029 ms` | `0.004 ms` |
| Line-insert edit `applyEdit(line 10, +newline)` | `0.009 ms` | `0.009 ms` |
| Full Dyck B-Tree build `advanceStructure(0..EOF)` | `8.245 ms` | `84.294 ms` |
| `queryIndentGuides(bottom 50)` | `0.054 ms` | `0.028 ms` |
| `queryBracketPairs(bottom 50)` | `0.025 ms` | `0.028 ms` |
| Full-file bracket match `findMatchingBracket(line 0 -> EOF)` | `0.021 ms` | `0.017 ms` |
| Newline edit with Dyck B-Tree active | `0.009 ms` | `0.015 ms` |

### 3. Managed `Document` + `DocumentAnalyzer` Facade (100k Lines, C++)

| Operation | 100k Lines (`2.89 MB`) |
| --- | --- |
| `Document` construct (chunked 1024-line blocks) | `4.755 ms` |
| `analyzeRange({0, 50})` | `0.153 ms` |
| `patchAndAnalyzeRange(+1 char at line 10, {0, 50})` | `0.085 ms` |
| `patchAndAnalyzeRange(+newline at line 10, {0, 50})` | `0.103 ms` |
| `analyzeRange(bottom 50, EXACT)` (including full frontier advance) | `9.510 ms` |
| `analyzeIndentGuides(bottom 50)` (including initial Dyck build) | `9.491 ms` |
| `analyzeBracketPairs(bottom 50)` (reusing built Dyck B-Tree) | `0.018 ms` |

### 4. Memory Footprint Characteristics

- **Lexical state table:** **4 bytes/line** (`ChunkedStateTable`), allocated lazily in 2048-line chunks only up to the analyzed frontier (~4 MiB for 1,000,000 fully scanned lines; near-zero for unscanned tails).
- **Token buffers:** **12 bytes/token** flat array inside caller-reused `HighlightResult` / `sl_highlight_out_t` buffers — zero retained per-line heap objects or syntax trees.

---

## Choosing the Right Engine

**SweetLine is the strongest fit when you need:**
- Cross-platform native code editors, large-file viewers, or SDKs sharing one C++17 core across **Android, Apple, C#, Emscripten/WASM, Flutter, Java 22, KMP, and OHOS**
- Instant open and sub-millisecond viewport rendering on 100k–1M-line files with zero-copy host text buffers and cooperative budgets/cancellation
- Expressive, runtime-loadable JSON grammars with PDA nesting (nested comments, JSX/TSX, template interpolation) and embedded languages (`importSyntax`)
- Built-in O(log N) arbitrary-distance bracket matching, rainbow brackets, and incremental indent guides without pulling in a full parser

**Other engines remain a better fit when you need:**
- **Drop-in static web code-block rendering** with existing VS Code themes: `Shiki`, `Prism`, or `highlight.js`
- **Direct reuse of thousands of existing TextMate `.tmLanguage` grammars** in a JS/Electron host: `vscode-textmate` / `Shiki`
- **Full Concrete Syntax Trees (CST)** for structural refactoring, AST code folding, symbol navigation, or semantic queries: `Tree-sitter` or `Lezer`
- **Python-native document export pipelines** (LaTeX/RTF/HTML/ANSI): `Pygments`
