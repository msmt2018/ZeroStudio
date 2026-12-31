# SweetLine Core API (C++17)

This document describes the SweetLine architecture, thread-safety model, data structures, and C++17 API.

---

## Architecture Overview

SweetLine uses a **two-layer architecture** designed to serve both high-performance host editors with custom text storage (e.g., PieceTree + `mmap`) and applications that want an out-of-the-box managed document or stateless one-shot highlighting.

```
Engine (grammar compiler, style registry, analyzer factory, one-shot helpers)
  │
  ├── Layer 1: Core Incremental Layer  ──  LineSource + Analyzer
  │     ├── Zero-copy external line provider (LineSource)
  │     ├── Compact 4-byte/line ChunkedStateTable (2048-line chunks, lazy allocation)
  │     ├── Dyck Monoid Summary B-Tree: O(log N) edits, indent guides & bracket matching
  │     ├── applyEdits / applyEdit (bounded local convergence check)
  │     ├── advanceHighlight / advanceStructure (Budget + atomic cancel)
  │     ├── queryHighlight (APPROXIMATE vs EXACT, caller-reusable flat HighlightResult)
  │     └── queryIndentGuides / queryBracketPairs / findMatchingBracket(line, col)
  │
  ├── Layer 2: High-Level Facade Layer ──  Document + DocumentAnalyzer
  │     ├── Built-in 1024-line chunked Document (implements LineSource, preserves LineEnding)
  │     ├── analyze / analyzeRange / patchAndAnalyze / patchAndAnalyzeRange
  │     └── analyzeIndentGuides / analyzeBracketPairs / findMatchingBracket
  │
  └── One-Shot Stateless Helpers (directly on Engine)
        ├── highlightText (returning or into reusable HighlightResult)
        ├── analyzeLine (single-line lexing with explicit state chaining)
        └── analyzeIndentGuides / analyzeBracketPairs
```

### Choosing the Right Layer

| Layer / Entry | Text Ownership | Incremental & Budgeted | Typical Use Case |
|---------------|----------------|------------------------|------------------|
| **Core Layer (`LineSource` + `Analyzer`)** | Host editor owns text buffer (zero-copy via `LineSource`) | Full incremental edits, budgeted/cancellable advancement, `APPROXIMATE` / `EXACT` viewport queries, frame-reused `HighlightResult` | Production code editors, IDE buffers, multi-megabyte files |
| **Facade Layer (`Document` + `DocumentAnalyzer`)** | SweetLine built-in 1024-line chunked `Document` | Synchronous incremental edits (`patchAndAnalyze*`) backed by `Analyzer` (accessible via `core()`) | Simple editors, previews, desktop/mobile apps without a custom PieceTree |
| **One-Shot Helpers (`Engine::highlightText`, etc.)** | Caller's `std::string_view` (no `Document` copy) | Stateless (or manual line-by-line state chaining via `analyzeLine`) | Static code blocks, syntax diffs, CLI tools, server-side rendering |

### Core Performance Guarantees

- **4 bytes/line lexical state cache (`ChunkedStateTable`)**: `Analyzer` stores only an interned `uint32_t` lexical end-state (or PDA stack ID) per line in 2048-line chunks allocated lazily up to the analyzed frontier. Highlight tokens are never cached for the full file; they are generated on demand for the queried viewport into a caller-reusable flat `HighlightResult`.
- **O(log N) structural index (Dyck Monoid B-Tree)**: Indent guides and bracket pairs share a single Dyck Monoid Summary B-Tree over the `LineSource`. Line edits update only affected leaves while reusing untouched trailing subtrees, enabling O(log N) arbitrary-distance `findMatchingBracket(line, col)` and O(log N) visible-range indent guide / bracket pair queries.
- **Instant viewport rendering (`HighlightMode::APPROXIMATE` vs `EXACT`)**:
  - `HighlightMode::APPROXIMATE` (default in `HighlightQueryOptions`): if the requested viewport is farther ahead of `highlightFrontier()` than `AnalyzerConfig::approximate_lookback` lines, `queryHighlight` warms up lexical state from `default` over the preceding `approximate_lookback` lines and renders immediately without blocking on a full prefix scan (`HighlightResult::is_approximate == true`). Meanwhile, a background/idle loop advances the exact frontier via `advanceHighlight`.
  - `HighlightMode::EXACT`: advances `highlightFrontier()` up to the viewport end (subject to `Budget`) before emitting exact tokens (`HighlightResult::is_approximate == false`).
- **Configurable column units (`ColumnUnit`)**:
  - `ColumnUnit::UTF8_BYTES` — UTF-8 byte offsets (zero-cost O(1) conversion; default in `Analyzer::queryHighlight`, `queryBracketPairs`, and `findMatchingBracket`).
  - `ColumnUnit::UTF8_CODEPOINTS` — Unicode scalar value offsets (default in `Document`, `DocumentAnalyzer`, and `Engine` one-shot helpers).
  - `ColumnUnit::UTF16_CODE_UNITS` — UTF-16 code unit offsets (BMP characters count as 1; supplementary/emoji characters count as 2).

### Style Modes

| Mode | Compilation Flag | How Styles Are Resolved |
|------|------------------|-------------------------|
| **Style ID Mode** (default) | `inline_style = false` | Register external mappings via `Engine::registerStyle(name, id)`. `Token::style_id` emits the numeric ID (`0` is `"default"`; unregistered names receive auto-assigned positive IDs). Resolve names via `Engine::styleName(id)` or `Syntax::palette().styleName(id)`. |
| **Inline Style Mode** | `inline_style = true` | Compiles embedded `styles[]` from syntax JSON into `Syntax::palette()` (`hasInlineStyles() == true`). Look up ARGB colors and font flags in O(1) via `syntax->palette().style(token.style_id)`. |

---

## Thread-Safety Guarantees

- **`Engine` & compiled `Syntax`**: Configure `Engine` (`defineMacro`, `undefineMacro`, `registerStyle`, `compileJson`, `compileFile`) during initialization on a single thread (or under external synchronization). Once compilation finishes, `Engine` and every returned `SharedPtr<const Syntax>` are **immutable and safe to share concurrently across threads** — multiple threads may simultaneously invoke `findSyntax*`, `createAnalyzer*`, `highlightText`, `analyzeLine`, and run separate `Analyzer` instances sharing the same `Syntax` (including concurrent PDA stack interning).
- **Lifetime independence**: Every `Analyzer` and `DocumentAnalyzer` retains a `SharedPtr<const Syntax>`, so compiled grammars stay valid even after the `Engine` is destroyed.
- **`Analyzer`, `Document`, `DocumentAnalyzer`, `HighlightResult`**: Each instance is **single-thread-owned** and must not be mutated concurrently from multiple threads without external locking.
- **Cross-thread cooperative cancellation**: `Budget::cancel` (`const std::atomic<bool>*`) is explicitly designed for cross-thread signaling — for example, a UI thread can store `true` into the atomic flag on a new keystroke to preempt a worker thread running `advanceHighlight`, `advanceStructure`, or `queryHighlight`.

---

## Headers & Namespace

```cpp
#include "sweetline/sweetline.h"  // Umbrella header (includes types, syntax, document, analyzer, engine)
```

Modular headers under `include/sweetline/`:

| Header | Contents |
|--------|----------|
| `sweetline/sweetline.h` | Umbrella header including `types.h`, `syntax.h`, `document.h`, `analyzer.h`, `engine.h` |
| `sweetline/types.h` | Enums, coordinates, `LineEdit`, `Style`, `StylePalette`, `Token`, `LineEntry`, `Budget`, `AnalyzerConfig`, `HighlightQueryOptions`, `EditResult`, `AdvanceResult`, `HighlightResult`, `IndentGuideResult`, `BracketResult` |
| `sweetline/syntax.h` | `Syntax`, `SyntaxCompileError` |
| `sweetline/document.h` | `LineSource` interface and built-in chunked `Document` |
| `sweetline/analyzer.h` | Core incremental `Analyzer` and high-level `DocumentAnalyzer` |
| `sweetline/engine.h` | `Engine` compiler, registry, analyzer factory, and one-shot helpers |
| `sweetline/util.h` | Optional utilities: `Utf8Util`, `StrUtil`, `PatternUtil`, `FileUtil` |
| `sweetline/macro.h` | Namespace macro `NS_SWEETLINE` (`sweetline`) and STL aliases (`SharedPtr`, `UniquePtr`, `U8String`, `List`, `HashMap`, `HashSet`) |

Namespace: `sweetline` (`NS_SWEETLINE`). Requires **C++17**.

---

## Engine, Syntax & Compilation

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

  // Compile-time macros for #ifdef in importSyntax rules
  void defineMacro(const U8String& name);
  void undefineMacro(const U8String& name);
  bool isMacroDefined(const U8String& name) const;

  // Shared style name <-> ID registry
  void registerStyle(const U8String& name, int32_t style_id);
  const U8String& styleName(int32_t style_id) const;

  // Grammar compilation (throws SyntaxCompileError on error)
  SharedPtr<const Syntax> compileJson(const U8String& json, bool inline_style = false);
  SharedPtr<const Syntax> compileFile(const U8String& path, bool inline_style = false);

  // Syntax lookup & file-name routing
  SharedPtr<const Syntax> findSyntaxByName(const U8String& name) const;
  SharedPtr<const Syntax> findSyntaxByFileName(const U8String& file_name) const;

  // Core incremental Analyzer factory (Layer 1)
  UniquePtr<Analyzer> createAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source,
                                     const AnalyzerConfig& config = {}) const;
  UniquePtr<Analyzer> createAnalyzerByName(const U8String& syntax_name, SharedPtr<const LineSource> source,
                                           const AnalyzerConfig& config = {}) const;
  UniquePtr<Analyzer> createAnalyzerByFileName(const U8String& file_name, SharedPtr<const LineSource> source,
                                               const AnalyzerConfig& config = {}) const;

  // High-level DocumentAnalyzer factory (Layer 2)
  UniquePtr<DocumentAnalyzer> createDocumentAnalyzer(SharedPtr<Document> document,
                                                     const AnalyzerConfig& config = {}) const;
  UniquePtr<DocumentAnalyzer> createDocumentAnalyzerByName(const U8String& syntax_name, SharedPtr<Document> document,
                                                           const AnalyzerConfig& config = {}) const;

  // One-shot stateless helpers (syntax_or_file checks syntax name first, then file name)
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

**File-name routing precedence (`findSyntaxByFileName`)**: extracts the base file name from the given path and resolves deterministically in order:
1. Exact match in `fileNames` (e.g., `"CMakeLists.txt"`, `"Dockerfile"`).
2. Longest suffix match in `fileSuffixes` (so compound extensions such as `".gradle.kts"` win over `".kts"`).
3. Highest-specificity regex match in `fileNamePatterns` (more literal characters, then fewer wildcards, then longer pattern).

For one-shot methods taking `syntax_or_file`, `Engine` checks `findSyntaxByName(syntax_or_file)` first and falls back to `findSyntaxByFileName(syntax_or_file)`.

### Syntax

Immutable, thread-safe compiled syntax definition produced by `Engine::compileJson` / `Engine::compileFile`.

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

### Style & StylePalette

```cpp
constexpr uint16_t kStyleBold          = 1U << 0;
constexpr uint16_t kStyleItalic        = 1U << 1;
constexpr uint16_t kStyleStrikeThrough = 1U << 2;

struct Style {
  int32_t foreground {0};   // 0xAARRGGBB (0 = unspecified)
  int32_t background {0};   // 0xAARRGGBB (0 = unspecified)
  uint16_t flags {0};       // Bitmask of kStyleBold | kStyleItalic | kStyleStrikeThrough
  uint16_t reserved {0};

  bool isBold() const;
  bool isItalic() const;
  bool isStrikethrough() const;
};

struct StylePalette {
  List<U8String> names;           // Indexed by style_id (index 0 is always "default")
  List<Style> styles;             // Populated when has_inline_styles is true
  bool has_inline_styles {false};

  const U8String& styleName(int32_t style_id) const;
  Style style(int32_t style_id) const;
};
```

### SyntaxCompileError

Thrown by `Engine::compileJson` and `Engine::compileFile` when compilation fails.

```cpp
class SyntaxCompileError : public std::exception {
public:
  const char* what() const noexcept override;  // Error category string
  const U8String& message() const noexcept;    // Detailed diagnostic message
  int code() const noexcept;                   // Numeric ERR_* code
};
```

| Constant | Value | Meaning |
|----------|-------|---------|
| `ERR_JSON_PROPERTY_MISSED` | `-1` | Required JSON property is missing |
| `ERR_JSON_PROPERTY_INVALID` | `-2` | JSON property has an invalid type or value |
| `ERR_PATTERN_INVALID` | `-3` | Regular expression failed to compile |
| `ERR_STATE_INVALID` | `-4` | State definition or import context is invalid |
| `ERR_JSON_INVALID` | `-5` | Input text is not valid JSON |
| `ERR_FILE_NOT_EXISTS` | `-6` | Syntax file path does not exist |
| `ERR_FILE_INVALID` | `-7` | Syntax file could not be read or is empty |
| `ERR_IMPORT_SYNTAX_NOT_FOUND` | `-8` | Syntax referenced by `importSyntax` has not been compiled in the `Engine` |
| `ERR_STATE_REFERENCE_NOT_FOUND` | `-9` | Target state referenced by `state`, `push`, `subState`, or `onLineEndState` does not exist |
| `ERR_INLINE_STYLE_REFERENCE_NOT_FOUND` | `-10` | Inline style name referenced by a token rule is missing from top-level `styles[]` |

---

## Core Incremental Layer (`LineSource` + `Analyzer`)

### LineSource

Zero-copy external line provider interface implemented by host editors:

```cpp
class LineSource {
public:
  virtual ~LineSource() = default;

  // Total number of lines currently in the document
  virtual uint32_t lineCount() const = 0;

  // Read UTF-8 text of zero-based `line` (excluding trailing '\r' / '\n').
  // Contiguous host lines: assign out_view directly without touching scratch.
  // Split lines (e.g. across PieceTree chunks): assemble into scratch and set out_view = scratch.
  // Returns false if `line` is out of range.
  virtual bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const = 0;
};
```

### AnalyzerConfig & Budget

```cpp
struct AnalyzerConfig {
  int32_t tab_size {4};                // Visual tab width in columns for indent guides
  uint32_t max_line_bytes {16384};     // Per-line safety truncation cap in UTF-8 bytes (0 disables)
  uint64_t regex_retry_limit {100000}; // Oniguruma per-match backtracking retry limit (0 = default)
  uint32_t approximate_lookback {64};  // Preceding lines scanned for APPROXIMATE viewport fallback
  bool enable_indent_guides {true};    // Enable structural indent guide analysis
  bool enable_bracket_pairs {true};    // Enable structural bracket pair analysis
};

struct Budget {
  uint32_t max_lines {0};                      // Max lines to process (0 = unlimited)
  uint32_t max_bytes {0};                      // Max UTF-8 bytes to process (0 = unlimited)
  uint64_t max_microseconds {0};               // Max wall-clock duration in us (0 = unlimited)
  const std::atomic<bool>* cancel {nullptr};   // Cooperative cancellation flag (polled periodically)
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

  // Notify line-topology edits after mutating LineSource; runs optional local convergence check
  EditResult applyEdits(const LineEdit* edits, size_t count,
                        const Budget& local_budget = {16, 0, 150, nullptr});
  EditResult applyEdit(const LineEdit& edit,
                       const Budget& local_budget = {16, 0, 150, nullptr});

  // Incrementally advance exact lexical state frontier through target_line (inclusive)
  AdvanceResult advanceHighlight(uint32_t target_line, const Budget& budget = {});

  // Incrementally advance structural Dyck B-Tree through target_line (inclusive)
  AdvanceResult advanceStructure(uint32_t target_line, const Budget& budget = {});

  // Query highlight tokens for [start_line, start_line + line_count) into reusable HighlightResult
  void queryHighlight(uint32_t start_line, uint32_t line_count, HighlightResult& out,
                      const HighlightQueryOptions& options = {});

  // Query visible indent guides for [start_line, start_line + line_count)
  void queryIndentGuides(uint32_t start_line, uint32_t line_count, IndentGuideResult& out,
                         const Budget& budget = {});

  // Query bracket pairs for [start_line, start_line + line_count)
  void queryBracketPairs(uint32_t start_line, uint32_t line_count, BracketResult& out,
                         ColumnUnit column_unit = ColumnUnit::UTF8_BYTES,
                         const Budget& budget = {});

  // O(log N) arbitrary-distance matching bracket lookup at (line, col)
  bool findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                           ColumnUnit column_unit = ColumnUnit::UTF8_BYTES,
                           const Budget& budget = {});

  uint32_t highlightFrontier() const;       // Exclusive line index of exact lexical frontier
  uint32_t structureFrontier() const;       // Exclusive line index of structural Dyck B-Tree frontier
  SharedPtr<const Syntax> syntax() const;
  SharedPtr<const LineSource> lineSource() const;
  const AnalyzerConfig& config() const;
};
```

**Edit workflow**:
1. Mutate your host text buffer first.
2. Call `applyEdit` / `applyEdits` with the affected `[start_line, old_end_line] -> [start_line, new_end_line]` line indices. By default, SweetLine runs a bounded local convergence pass (`{16 lines, 0 bytes, 150 us}`): for typical edits, the lexical end-state converges back into the untouched cached tail immediately, jumping `exact_frontier_line` straight back to EOF (`EditResult::converged == true`). Pass `{}` as `local_budget` to defer all advancement.
3. Call `queryHighlight(visible_start, visible_count, frame_buf, opts)` on render frames, reusing `frame_buf` across frames to eliminate heap allocations.
4. If `!edit_res.converged` or `highlightFrontier() < total_lines`, advance in bounded idle/background slices with `advanceHighlight` and `advanceStructure`.

---

## High-Level Facade Layer (`Document` + `DocumentAnalyzer`)

### Document

Built-in `LineSource` storing lines in 1024-line blocks (`kBlockMaxLines = 1024`, `kBlockMinLines = 256`) for O(1) local patches with preserved per-line `LineEnding` (`NONE`, `LF`, `CRLF`, `CR`).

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

  // Local edits returning LineEdit for Analyzer::applyEdit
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

Synchronous high-level facade combining a `SharedPtr<Document>` and an internal `Analyzer`:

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

  // Escape hatches to underlying core primitives
  Analyzer& core();
  const Analyzer& core() const;
  Document& document();
  const Document& document() const;
  SharedPtr<Document> documentPtr() const;
  SharedPtr<const Syntax> syntax() const;
};
```

---

## Core Data Structures (`types.h`)

### Enums & Coordinates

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
  Position start;   // Inclusive
  Position end;     // Exclusive for half-open ranges (patches, tokens, brackets)
  bool contains(const Position& pos) const;
};

struct LineRange {
  uint32_t start_line {0};
  uint32_t line_count {0};
};

struct LineEdit {
  uint32_t start_line {0};    // Inclusive first affected line
  uint32_t old_end_line {0};  // Inclusive last affected line before edit
  uint32_t new_end_line {0};  // Inclusive last affected line after edit
};
```

### Flat Highlight Output (`Token`, `LineEntry`, `HighlightResult`)

```cpp
struct Token {
  uint32_t start {0};      // Starting column in requested ColumnUnit
  uint32_t length {0};     // Length in requested ColumnUnit
  uint16_t style_id {0};   // Style ID (0 = unstyled / default)
  uint16_t flags {0};      // Reserved flags
};
static_assert(sizeof(Token) == 12, "Token must be 12 bytes");

constexpr uint8_t kLineFlagTruncated = 1U << 0;

struct LineEntry {
  uint32_t token_offset {0};  // Start index into HighlightResult::tokens
  uint32_t token_count {0};   // Contiguous token count for this line
  uint32_t end_state {0};     // Interned lexical state/stack ID at line end
  uint8_t flags {0};          // Bitmask (kLineFlagTruncated)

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

  void clear();                              // Keeps vector capacity for reuse
  size_t spanCount() const;                  // Returns tokens.size()
  TokenView tokensOfLine(size_t relative_line) const; // Zero-copy range view [begin(), end())
};
```

### Edit & Advance Summaries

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

### Indent Guides & Bracket Pairs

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
  int32_t scope_rule_id {-1};   // -1 for pure-indentation fallback guides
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
  Range partner_range;                              // Valid when state == MATCHED
  int32_t depth {0};                                // Zero-based nesting depth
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

## Compilable C++17 Examples

### Example 1: Engine Setup & One-Shot Highlighting

```cpp
#include <iostream>
#include <string>
#include "sweetline/sweetline.h"

using namespace sweetline;

int main() {
  Engine engine;

  // Register style name-to-ID mappings (Style ID mode)
  engine.registerStyle("keyword", 1);
  engine.registerStyle("string", 2);
  engine.registerStyle("comment", 3);
  engine.registerStyle("number", 4);

  // Compile syntax from file (throws SyntaxCompileError on failure)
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

  // One-shot full-text highlighting (routes by syntax name or file name)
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

  // One-shot single-line analysis with explicit lexical state chaining
  List<Token> line_tokens;
  LineEntry e0 = engine.analyzeLine("cpp", "int x = 1; /* start", 0, line_tokens);
  LineEntry e1 = engine.analyzeLine("cpp", "still in comment */", e0.end_state, line_tokens);
  std::cout << "e0 end_state=" << e0.end_state << ", e1 end_state=" << e1.end_state << "\n";
  return 0;
}
```

### Example 2: High-Level Facade (`Document` + `DocumentAnalyzer`)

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

  // Automatically routes from doc->uri() ("src/demo.cpp" -> "cpp")
  auto analyzer = engine.createDocumentAnalyzer(doc);
  if (!analyzer) return 1;

  // Initial full highlight
  HighlightResult full = analyzer->analyze(ColumnUnit::UTF8_CODEPOINTS);

  // Patch line 1 ("a + b" -> "a * b") and highlight visible viewport [0, 40)
  Range edit_range {{1, 9}, {1, 14}};
  HighlightResult visible = analyzer->patchAndAnalyzeRange(
      edit_range, "a * b", LineRange{0, 40}, ColumnUnit::UTF8_CODEPOINTS);

  // Structural indent guides & bracket pairs (powered by Dyck Monoid B-Tree)
  IndentGuideResult guides = analyzer->analyzeIndentGuides(LineRange{0, 40});
  BracketResult brackets = analyzer->analyzeBracketPairs(LineRange{0, 40}, ColumnUnit::UTF8_CODEPOINTS);

  // O(log N) matching bracket lookup for '{' at (0, 22)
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

### Example 3: Core Incremental Layer (Custom `LineSource` + `Analyzer` + `Budget`)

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
    // Zero-copy view into contiguous host line storage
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

  // Reusable buffer kept across frames to avoid heap allocations
  HighlightResult frame_buf;
  std::atomic<bool> cancel_flag {false};

  // Frame 1: Immediate viewport query (APPROXIMATE mode avoids blocking on huge files)
  HighlightQueryOptions query_opts;
  query_opts.column_unit = ColumnUnit::UTF8_BYTES;
  query_opts.mode = HighlightMode::APPROXIMATE;
  query_opts.budget = {256, 0, 2000, &cancel_flag};
  analyzer->queryHighlight(0, 50, frame_buf, query_opts);

  // Idle/background slice: advance exact lexical & structural frontiers within a time budget
  Budget bg_budget {1024, 0, 2000, &cancel_flag};
  AdvanceResult hl_prog = analyzer->advanceHighlight(source->lineCount() - 1, bg_budget);
  AdvanceResult st_prog = analyzer->advanceStructure(source->lineCount() - 1, bg_budget);

  // Host mutates its own buffer first, then notifies Analyzer of the line-topology edit
  source->lines[1] = "  int value = 42; /* comment */";
  LineEdit edit {1, 1, 1};
  EditResult edit_res = analyzer->applyEdit(edit);  // default local convergence budget {16, 0, 150us}

  // Re-query exact viewport reusing frame_buf capacity
  query_opts.mode = HighlightMode::EXACT;
  analyzer->queryHighlight(0, 50, frame_buf, query_opts);

  // O(log N) matching bracket lookup
  Range self_r, partner_r;
  bool matched = analyzer->findMatchingBracket(0, 11, self_r, partner_r, ColumnUnit::UTF8_BYTES);

  std::cout << "hl_done=" << (hl_prog.status == AdvanceStatus::COMPLETE)
            << " st_done=" << (st_prog.status == AdvanceStatus::COMPLETE)
            << " converged=" << edit_res.converged
            << " matched=" << matched << "\n";
  return 0;
}
```
