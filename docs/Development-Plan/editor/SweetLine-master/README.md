English | [简体中文](./README_zh.md)

# SweetLine Syntax Highlighting Engine

## Overview

SweetLine is a cross-platform, high-performance, and extensible syntax highlighting and code structure analysis engine designed for modern code editors (including million-line files) and code display scenarios. Powered by a multi-tier lexical runtime (O(1) keyword tables, pre-determinized ASCII byte DFAs, native delimited scanners, and Oniguruma fallback), a Pushdown Automaton (PDA) state stack, chunked 4-byte/line incremental state caching, and a Dyck Monoid B-Tree, it delivers responsive real-time highlighting, indent guides, and arbitrary-distance bracket matching.

## Screenshots

<p align="center">
  <img src="docs/snapshot/swing-java.png" width="45%" alt="Swing Demo (Java)" />
  <img src="docs/snapshot/winforms-c.png" width="45%" alt="WinForms Demo (C#)" />
</p>
<p align="center">
  <img src="docs/snapshot/web-kt.png" width="90%" alt="Html Web Demo" />
</p>
<p align="center">
  <img src="docs/snapshot/android-cpp.png" width="45%" alt="Android Demo (C++)" />
  <img src="docs/snapshot/android-toml.png" width="45%" alt="Android Demo (TOML)" />
</p>

## Core Features

### High Performance
- Multi-tier lexical dispatch combining O(1) `KeywordTable`, lock-free pre-determinized `TokenDfa`, native `delimited` scanners, first-byte dispatch, and [Oniguruma](https://github.com/kkos/oniguruma) fallback
- Zero-copy external text buffer integration via `LineSource` (for host ropes or piece trees) alongside a built-in chunked `Document`
- Compact incremental state caching (`4` bytes/line in `ChunkedStateTable`) that generates flat `12`-byte `Token` buffers on demand for any visible viewport
- Cooperative `Budget` limits (lines, bytes, microseconds, and atomic cancel flag) plus instant local-lookback approximation (`HighlightMode::APPROXIMATE`) for unreached viewports
- Unified Dyck Monoid B-Tree (`DyckStructureTree`) for O(log N) arbitrary-distance matching bracket lookup (`findMatchingBracket`), viewport-sliced rainbow bracket pairs, and scope-based indent guides independent of highlighting
- Native `ColumnUnit` coordinate selection (`UTF8_BYTES`, `UTF8_CODEPOINTS`, `UTF16_CODE_UNITS`) to match host string indexing directly

### High Accuracy
- Pushdown Automaton (PDA) state stack (`push`, `pop`, `onLineEndPop`) alongside FSM transitions for nested comments, string interpolation, and embedded languages (e.g., JSX/TSX, Markdown code fences)
- Declarative `keywords` / `useKeywords` and `delimited` / `useDelimited` rules with automatic `scopeRules` / `bracketRules` skip inheritance
- Multiple capture group style mapping (`styles`) and `subStates` for nested structures (generics, template parameters, inline expressions)
- Zero-width match support and per-line safety guards (`max_line_bytes`, `regex_retry_limit`)

### Highly Extensible
- JSON-based syntax rule configuration — add new language support without writing code
- Variable substitution, `keywords`, `delimited`, `fragments` (`include` / `includes`), and `#ifdef`-gated `importSyntax` composition
- `112` built-in syntax rule files covering mainstream languages, markup, configuration, template, and domain-specific syntaxes

### Cross-Platform
- Core engine written in C++17 (and natively compatible with C++23 modules via `mcpp` package `scave.sweetline`); compiled `Syntax` and `Engine` are immutable and thread-safe for concurrent sharing across analyzers
- Stable C API (`c_sweetline.h`) with caller-owned buffers for zero-overhead FFI integration
- Native support for CMake, `mcpp` (`import sweetline;` and traditional headers), and all 8 platforms: Android (JNI), Java 22 (FFM), Kotlin Multiplatform (KMP: Android/iOS/JVM Desktop), .NET/C# (P/Invoke), Flutter/Dart (FFI), HarmonyOS/ArkTS (N-API), WebAssembly (Emscripten), and Apple (iOS/macOS SwiftPM)
- Supports Windows, Linux, macOS, mobile platforms, WebAssembly, and desktop editors

## Architecture Overview

```text
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                               SweetLine Architecture                                   │
├────────────────────────────────────────────────────────────────────────────────────────┤
│ Application / Platform Bindings (8 Platforms + C / C++17)                              │
│  Android (JNI) | Java 22 (FFM) | KMP (Android/iOS/JVM) | .NET / C# (P/Invoke)          │
│  Flutter (Dart FFI) | HarmonyOS (N-API) | WebAssembly (Emscripten) | Apple (SwiftPM)   │
│  C API (c_sweetline.h) | C++17 Native API (sweetline.h)                                │
├────────────────────────────────────────────────────────────────────────────────────────┤
│                              SweetLine C++ Core (C++17)                                │
│                                                                                        │
│  ┌──────────────────────────────┐        ┌──────────────────────────────────────────┐  │
│  │           Engine             │ ─────► │  Syntax Compiler (JSON -> Immutable      │  │
│  │ (Compiler / Palette /        │        │  Syntax: Keywords, Delimited, PDA, DFA)  │  │
│  │  One-Shot / Factory)         │        └────────────────────┬─────────────────────┘  │
│  └──────────────┬───────────────┘                             │                        │
│                 │ creates                                     │ shared (thread-safe)   │
│                 ▼                                             ▼                        │
│  ┌──────────────────────────────┐        ┌──────────────────────────────────────────┐  │
│  │      DocumentAnalyzer        │ wraps  │                Analyzer                  │  │
│  │  (High-Level Facade +        │ ─────► │      (Core Incremental Engine)           │  │
│  │   Built-in Chunked Document) │        │   ◄─── Zero-Copy LineSource / Document   │  │
│  └──────────────────────────────┘        └───────────┬──────────────────┬───────────┘  │
│                                                      │                  │              │
│                        ┌─────────────────────────────▼───┐   ┌──────────▼───────────┐  │
│                        │   Tiered Lexical + PDA Runtime  │   │  DyckStructureTree   │  │
│                        │  KeywordTable · TokenDfa ·      │   │ (Dyck Monoid B-Tree) │  │
│                        │  Delimited · Oniguruma +        │   │                      │  │
│                        │  ChunkedStateTable (4 B/line)   │   │                      │  │
│                        └─────────────────────────────┬───┘   └──────────┬───────────┘  │
│                                                      ▼                  ▼              │
│                        HighlightResult (Flat 12 B Tokens)    IndentGuideResult +       │
│                        (Exact / Approximate / Budgeted)      BracketResult + O(log N)  │
│                                                              findMatchingBracket       │
└────────────────────────────────────────────────────────────────────────────────────────┘
```

## Quick Start

### C++ Usage

```cpp
#include "sweetline/sweetline.h"
using namespace sweetline;

// 1. Create engine, register styles, and compile syntax rules
Engine engine;
engine.registerStyle("keyword", 1);
engine.registerStyle("string", 2);
engine.registerStyle("comment", 4);
engine.compileFile("syntaxes/java.json");

// 2. Create a built-in chunked document and DocumentAnalyzer
auto document = std::make_shared<Document>("example.java", R"(
public class HelloWorld {
    public static void main(String[] args) {
        System.out.println("Hello, World!");
    }
}
)");

auto analyzer = engine.createDocumentAnalyzer(document);
HighlightResult highlight = analyzer->analyze(ColumnUnit::UTF8_CODEPOINTS);

// 3. Iterate flat tokens with zero-copy line views
for (size_t i = 0; i < highlight.lines.size(); ++i) {
    for (const Token& token : highlight.tokensOfLine(i)) {
        // token.start, token.length (in requested ColumnUnit), token.style_id
    }
}

// One-shot highlighting without constructing a Document:
HighlightResult quick = engine.highlightText("example.java", "int x = 42;");
```

### mcpp Integration (C++23 Modules & Headers)

SweetLine natively supports [mcpp](https://github.com/mcpp-community/mcpp) as package `scave.sweetline` (targeting `mcpp-index`), reusing `compat.oniguruma`, `compat.nlohmann-json`, and `compat.utfcpp` as private dependencies.

Add the dependency to your `mcpp.toml` (or run `mcpp add scave.sweetline@2.0.1` once published to `mcpp-index`):

```toml
[dependencies]
scave.sweetline = "2.0.1"
```

Import the C++23 module `sweetline` to access all public C++ (`sweetline::*`) and C (`sl_*`) APIs — traditional `#include "sweetline/sweetline.h"` and `#include "sweetline/c_sweetline.h"` usage is also preserved:

```cpp
import std;
import sweetline;

int main() {
    sweetline::Engine engine;
    engine.registerStyle("keyword", 1);
    engine.registerStyle("string", 2);
    engine.compileFile("syntaxes/cpp.json");

    sweetline::HighlightResult result = engine.highlightText("main.cpp", R"(int x = 42;)");
    std::println("highlighted tokens: {}", result.spanCount());
    return 0;
}
```

> **Note:** When using GCC/Clang C++23 modules, pair `import sweetline;` with `import std;` rather than mixing textual standard-library `#include`s in the same translation unit.

To access SweetLine's `112` built-in syntax JSON files under `syntaxes/` from a consumer's `build.mcpp`, resolve the package directory via `mcpp::dep_dir("sweetline")`:

```cpp
import std;
import mcpp;

std::filesystem::path findSweetLineSyntaxes() {
    std::filesystem::path root(mcpp::dep_dir("sweetline"));
    if (std::filesystem::is_directory(root / "syntaxes")) {
        return root / "syntaxes";
    }
    for (const auto& entry : std::filesystem::directory_iterator(root)) {
        if (entry.is_directory() && std::filesystem::is_directory(entry.path() / "syntaxes")) {
            return entry.path() / "syntaxes";
        }
    }
    return {};
}
```

### Incremental Updates & Zero-Copy `LineSource`

Use `DocumentAnalyzer` for managed documents with viewport-scoped patches and structural queries:

```cpp
// Patch the document and re-highlight only the visible viewport
Range change_range { {2, 4}, {2, 8} };
LineRange visible_range { 0, 60 };
HighlightResult updated_slice = analyzer->patchAndAnalyzeRange(
    change_range, "modified", visible_range, ColumnUnit::UTF16_CODE_UNITS);

// Structural queries are independent from highlighting and support viewport slicing
IndentGuideResult visible_guides = analyzer->analyzeIndentGuides(visible_range);
BracketResult visible_brackets = analyzer->analyzeBracketPairs(visible_range, ColumnUnit::UTF16_CODE_UNITS);

// O(log N) matching bracket lookup across arbitrary file distances
Range self_bracket, partner_bracket;
if (analyzer->findMatchingBracket(1, 24, self_bracket, partner_bracket, ColumnUnit::UTF16_CODE_UNITS)) {
    // self_bracket and partner_bracket hold the matched bracket ranges
}
```

For host editors with their own text storage (e.g., PieceTree or rope), implement `LineSource` and drive `Analyzer` directly with a reusable `HighlightResult`, cooperative `Budget`, and `HighlightMode::APPROXIMATE`:

```cpp
class EditorLineSource : public LineSource {
public:
    explicit EditorLineSource(const std::vector<std::string>& lines) : m_lines_(lines) {}
    uint32_t lineCount() const override { return static_cast<uint32_t>(m_lines_.size()); }
    bool readLine(uint32_t line, std::string_view& out_view, U8String& /*scratch*/) const override {
        if (line >= m_lines_.size()) return false;
        out_view = m_lines_[line];
        return true;
    }
private:
    const std::vector<std::string>& m_lines_;
};

auto source = std::make_shared<EditorLineSource>(editor_lines);
auto core = engine.createAnalyzerByFileName("example.java", source);

// Reuse one HighlightResult across frames with a 2 ms budget and approximate lookback
HighlightResult frame_buf;
HighlightQueryOptions opts;
opts.column_unit = ColumnUnit::UTF16_CODE_UNITS;
opts.mode = HighlightMode::APPROXIMATE;
opts.budget = Budget{/*max_lines=*/256, /*max_bytes=*/0, /*max_microseconds=*/2000, /*cancel=*/nullptr};

core->queryHighlight(/*start_line=*/50000, /*line_count=*/60, frame_buf, opts);

// Notify the analyzer after mutating editor_lines, then advance exact frontier incrementally
EditResult edit = core->applyEdit(LineEdit{/*start_line=*/10, /*old_end_line=*/10, /*new_end_line=*/11});
AdvanceResult progress = core->advanceHighlight(/*target_line=*/50060, opts.budget);
```

### Platform Guides

Each platform README is the source of truth for installation, API usage (`Engine`, `Analyzer`, `DocumentAnalyzer`, `LineSource`, `Budget`), and native resource lifecycle guidance.

| Platform | Guide |
|----------|-------|
| Android | [Android README](platform/Android/sweetline/README.md) |
| Java 22 FFM | [Java 22 README](platform/Java22/sweetline/README.md) |
| Kotlin Multiplatform | [KMP README](platform/KMP/sweetline/README.md) |
| .NET / C# | [.NET README](platform/CSharp/SweetLine/README.md) |
| Flutter / Dart | [Flutter README](platform/Flutter/sweetline/README.md) |
| HarmonyOS / ArkTS | [HarmonyOS README](platform/OHOS/sweetline/README.md) |
| WebAssembly | [Emscripten README](platform/Emscripten/README.md) |
| Apple (iOS/macOS) / SwiftPM | [Apple README](platform/Apple/README.md) · [SweetLine-Apple](https://github.com/FinalScave/SweetLine-Apple) |

### Custom Syntax Rules

SweetLine uses JSON to define syntax rules. Prefer declarative `keywords` / `useKeywords` (compiled to O(1) lookup tables) and `delimited` / `useDelimited` (native scanners that automatically inherit into `scopeRules` and `bracketRules` skip lists) alongside regex rules and PDA stack transitions (`push`, `pop`, `onLineEndPop`).

Routing metadata is file-name based. Use `fileName` / `fileNames` for exact base names, `fileSuffix` / `fileSuffixes` for suffix matches, and `fileNamePattern` / `fileNamePatterns` only when exact names and suffixes are not enough.

```json
{
  "name": "myLanguage",
  "fileSuffixes": [".mylang"],
  "variables": {
    "identifier": "[a-zA-Z_]\\w*"
  },
  "keywords": {
    "keyword": ["if", "else", "while", "return", "fn"],
    "builtin": ["true", "false", "null"]
  },
  "delimited": [
    {
      "name": "doubleString",
      "kind": "string",
      "start": "\"",
      "end": "\"",
      "escape": "\\",
      "multiLine": false,
      "style": "string"
    },
    {
      "name": "blockComment",
      "kind": "blockComment",
      "start": "/*",
      "end": "*/",
      "multiLine": true,
      "style": "comment"
    },
    {
      "name": "lineComment",
      "kind": "lineComment",
      "start": "//",
      "style": "comment"
    }
  ],
  "states": {
    "default": [
      { "useKeywords": ["keyword", "builtin"] },
      { "useDelimited": ["doubleString", "blockComment", "lineComment"] },
      {
        "pattern": "\\b(${identifier})\\s*(?=\\()",
        "styles": [1, "method"]
      }
    ]
  },
  "scopeRules": {
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}", "branches": ["else"] }
    ]
  },
  "bracketRules": {
    "pairs": [
      { "start": "{", "end": "}" },
      { "start": "(", "end": ")" }
    ]
  }
}
```

For complete syntax rule configuration, see the [Syntax Rule Configuration Guide](docs/en/syntax_rule.md).

If you want to add or refine syntax rules more quickly, you can also use the skill in [`skills/`](skills). The recommended entry is:
- [`sweetline-syntax-profile`](skills/sweetline-syntax-profile/SKILL.md): the SweetLine syntax-authoring workflow and repository policy for syntax rules, routing, style vocabulary, examples, tests, and demo registration

## Documentation

| Document | Description |
|----------|-------------|
| [Syntax Rule Configuration Guide](docs/en/syntax_rule.md) | Detailed guide on writing JSON syntax rule files |
| [Engine Comparison Report](docs/en/engine_comparison.md) | Multidimensional comparison with mainstream syntax highlighting engines |
| [API Reference (Index)](docs/en/api.md) | API entry page and reading order |
| [Core API](docs/en/api_core.md) | Core concepts and C++ API |
| [C API](docs/en/api_c.md) | C interface for FFI integration |
| [Apple (iOS/macOS) Swift API](platform/Apple/README.md) | iOS and macOS Swift Package API ([SweetLine-Apple](https://github.com/FinalScave/SweetLine-Apple)) |
| [Android API](platform/Android/sweetline/README.md) | Java/Kotlin API on Android |
| [Kotlin Multiplatform API](platform/KMP/sweetline/README.md) | Kotlin API for Android, iOS, and JVM desktop |
| [Flutter API](platform/Flutter/sweetline/README.md) | Dart FFI wrapper API |
| [Java 22 API](platform/Java22/sweetline/README.md) | Java 22 FFM API |
| [.NET API](platform/CSharp/SweetLine/README.md) | C# API (P/Invoke wrapper) |
| [WebAssembly API](platform/Emscripten/README.md) | JavaScript/TypeScript API |
| [HarmonyOS API](platform/OHOS/sweetline/README.md) | ArkTS/NAPI API usage |
| [Build Guide](docs/en/api_build.md) | Multi-platform build commands and options |
| [Contributing Guide](docs/en/join.md) | How to participate in the project, including using repository skills for faster syntax authoring |

## Grammar Pack

SweetLine ships `112` built-in grammars covering mainstream programming languages, markup languages, configuration formats, template syntaxes, and domain-specific grammars.

Both the built-in grammars and developer-authored custom grammars are compiled through `Engine` (`compileFile` / `compileJson`) into immutable, thread-safe `Syntax` objects before use.

See the `syntaxes/` directory for the available grammar set, and the [Syntax Rule Configuration Guide](docs/en/syntax_rule.md) for authoring details.

## Performance Tips

- **Pre-compile syntax rules once**: Compile all required grammars into `Engine` at startup; compiled `Syntax` instances are immutable and safe to share concurrently across analyzers and threads
- **Use zero-copy `LineSource` and reusable `HighlightResult` buffers**: Bind your editor's native text storage directly to `Analyzer` and reuse a single `HighlightResult` across frames to eliminate duplicate copies and per-frame allocations
- **Keep frames bounded with `Budget` and `HighlightMode::APPROXIMATE`**: Render far viewports instantly via approximate lookback, then advance `advanceHighlight` / `advanceStructure` incrementally within frame time budgets
- **Prefer declarative grammar primitives**: Use `keywords` / `useKeywords` and `delimited` / `useDelimited` instead of giant regex alternations, and avoid catastrophic mid-pattern greedy `(.*)` expressions

## License

SweetLine is released under the [MIT License](./LICENSE).

## Contributing

We welcome contributions to the SweetLine highlighting engine! If you'd like to participate, feel free to fork the repository, make changes, and submit merge requests. For syntax-related work, we recommend using the skills in [`skills/`](skills) together with the [Contributing Guide](docs/en/join.md).
