# SweetLine Repo Map

Use this file when wiring a syntax change through the repository.

## Core source layout (read-only boundary for normal syntax tasks)

- Public headers (`include/sweetline/`):
  - `include/sweetline/types.h` — core types (`Token`, `LineEntry`, `HighlightResult`, `Budget`, `AnalyzerConfig`, `ColumnUnit`, `IndentGuideResult`, `BracketResult`, etc.)
  - `include/sweetline/syntax.h` — immutable `Syntax` and `SyntaxCompileError`
  - `include/sweetline/document.h` — zero-copy `LineSource` interface and built-in chunked `Document`
  - `include/sweetline/analyzer.h` — core incremental `Analyzer` and high-level `DocumentAnalyzer`
  - `include/sweetline/engine.h` — `Engine` (compiler, style registry, analyzer factory, one-shot APIs)
  - `include/sweetline/sweetline.h` — umbrella C++ header
  - `include/sweetline/c_sweetline.h` — stable C ABI for FFI bindings
  - `include/sweetline/util.h`, `include/sweetline/macro.h` — shared utility and container aliases
- Core implementation (`src/`):
  - `src/syntax.cpp`, `src/internal_syntax.h` — JSON grammar compiler (`keywords`, `delimited`, PDA stack table, `scopeRules`, `bracketRules`, `importSyntax`)
  - `src/highlight.cpp`, `src/internal_highlight.h` — tiered lexical scanner and PDA/FSM line executor
  - `src/lazy_dfa.cpp`, `src/lazy_dfa.h` — O(1) `KeywordTable` and pre-determinized ASCII `TokenDfa`
  - `src/chunked_state.h` — chunked 4-byte/line incremental lexical state table
  - `src/dyck_tree.cpp`, `src/dyck_tree.h` — unified Dyck Monoid B-Tree for indent guides and O(log N) bracket matching
  - `src/document.cpp` — chunked UTF-8 `Document` implementation
  - `src/analyzer.cpp`, `src/internal_analyzer.h` — `Analyzer` and `DocumentAnalyzer` implementations
  - `src/engine.cpp` — `Engine` implementation and basename routing
  - `src/c_sweetline.cpp` — C API wrapper
  - `src/util.cpp`, `src/global.cpp` — UTF-8/UTF-16 helpers and runtime initialization

## Syntax and examples

- `syntaxes/*.json` (`112` built-in grammars)
- `tests/files/example.*` for the main example set
- occasional syntax-specific self-hosting assets such as `syntaxes/json-sweetline.json`
- the example set also includes alias-style routed names such as `example.aarch64`, `example.myu`, and `example.t`

## Syntax-focused tests

- `tests/syntax_test.cpp`
  - compile built-in syntaxes via `Engine::compileFile`
  - analyzer creation and routing by file name (`Engine::findSyntaxByFileName` / `Engine::createDocumentAnalyzer`)
  - fragment, `keywords`, `delimited`, PDA, and `importSyntax` behavior tests
- `tests/highlight_test.cpp` and `tests/languages/*.cpp` (especially `tests/languages/highlight_test.cpp`)
  - focused exact-style assertions
  - representative language-family regression tests
- `tests/indent_test.cpp`
  - indentation and `scopeRules` indent-guide behavior
- `tests/bracket_pair_test.cpp`
  - `bracketRules`, rainbow bracket depth, and `findMatchingBracket` behavior
- `tests/edge_and_concurrency_test.cpp`, `tests/large_file_perf_test.cpp`
  - long-line safety, backtracking limits, concurrency, and large-file incremental performance

## Common style IDs in tests

- `keyword` `1`
- `string` `2`
- `number` `3`
- `comment` `4`
- `class` `5`
- `method` `6`
- `variable` `7`
- `punctuation` `8`
- `annotation` `9`
- `builtin` `10`
- `preprocessor` `11`
- `macro` `12`
- `property` `13`
- `lifetime` `14`
- `selector` `15`
- `url` `16`

## Demo surfaces commonly touched by syntax additions

Most native demos now precompile common syntaxes and rely on core file-name routing, so syntax additions usually do not require demo-side routing edits.

The shipped demo surfaces still commonly touched are:
- Flutter:
  - `platform/Flutter/demo/tool/sync_demo_assets.dart`
  - `platform/Flutter/demo/lib/generated/demo_assets.g.dart`
  - `platform/Flutter/demo/lib/main.dart`
- Emscripten:
  - `platform/Emscripten/demo.html`

## Validation commands commonly useful in this repo

- `jq empty syntaxes/<name>.json`
- `cmake --build build --target unit_tests`
- `./build/tests/unit_tests "Compile built-in syntaxes from syntaxes directory"` (or run any focused Catch2 test case by name)
- `ctest --test-dir build --output-on-failure`

## Practical reminders

- Prefer top-level `keywords` / `useKeywords` and `delimited` / `useDelimited` for keywords, strings, and comments; reuse `fragments` for shared regex patterns.
- Use PDA `push` / `pop` / `onLineEndPop` for nested comments, string interpolation, and embedded tag/expression languages.
- Keep new or modified example files realistic and within `120` to `250` lines.
- Route test names should reflect the real routed basename, especially for exact-name routes and alias-style sample names.
- `CMakeLists.txt`, `Dockerfile`, `Containerfile`, `Makefile`, `makefile`, `GNUmakefile`, `BSDmakefile`, and `.gitignore` are exact-name routing cases worth checking explicitly.
- `generated.route` and `templated.route` are full-match pattern examples; `generated.route.bak` and `prefix-generated.route` should not route.
- If a syntax reuses an ambiguous suffix, verify core routing first, then update only the demo asset exposure layers that still enumerate shipped syntaxes or examples.
- Do not ship route-colliding variants together in a common-syntax bundle.
- Watch for suffix collisions such as Objective-C versus MATLAB on `.m`.
