## 2.0.1

* Link Windows `sweetline.dll` with static MSVC CRT (`/MT`), removing external `MSVCP140.dll` / `VCRUNTIME140.dll` runtime dependencies on clean Windows systems.
* Build Oniguruma 6.9.10 directly from C source across all platforms and harden C ABI exception boundaries.

## 2.0.0

* **Breaking:** Redesign Dart FFI API around the SweetLine 2.0.0 two-layer architecture (`Engine`, `LineSource` + `Analyzer`, and `Document` + `DocumentAnalyzer`), replacing `HighlightEngine` and `TextAnalyzer`.
* Add zero-copy external `LineSource` bridging via `NativeCallable` with budgeted/cancellable incremental frontier advancement (`Budget`, `CancelToken`, `advanceHighlight`, `advanceStructure`).
* Add `HighlightMode` (`exact` / `approximate`), batched line edits (`applyEdit` / `applyEdits`), and selectable `ColumnUnit` (`utf16CodeUnits`, `utf8CodePoints`, `utf8Bytes`).
* Add compact flat `HighlightResult`, static `StylePalette` / `Style` lookups, and O(log N) `findMatchingBracket(...)` backed by the Dyck monoid B-Tree.
* Upgrade FFI bindings to the caller-owned zero-allocation `c_sweetline.h` 2.0.0 ABI and bundle refreshed 2.0.0 native libraries across Android, iOS, macOS, Linux, and Windows.

## 1.3.2

* Add `tabSize` to `HighlightConfig` and pass it to the native engine.
* Fix scope-based indent guide columns for tab-indented and visible closing lines.
* Limit visible-range indent guide analysis to the requested lines so off-screen scope endings do not shift visible guides.

## 1.3.1

* Add `HighlightEngine.removeDocument(...)` for releasing managed documents from the engine.
* Add explicit `close()` and `dispose()` resource management for native-backed objects.

## 1.3.0

* Add bracket pair analysis metadata for rainbow bracket rendering and partner lookup.

## 1.2.6

* Fix memory leak issues.

## 1.2.5

* Update indent guide analysis to support visible-range-only analysis.

## 1.2.4

* Align the package version with the latest cross-platform release.
* Update README installation and routing guidance for `createAnalyzerByFileName(...)` and `createAnalyzerBySyntaxName(...)`.
* Add `DocumentAnalyzer.analyzeLineRange(...)` and document its slice-analysis behavior.

## 1.2.2

* Align the package version with the latest cross-platform release.
* Update README examples to use file-name-based analyzer routing.

## 1.0.2

* Add Linux `aarch64` native library support.

## 1.0.1

* Add Linux native library support in the Flutter build hook.
* Add iOS simulator `arm64` native library selection in the Flutter build hook.
* Improve package documentation for syntax rule sourcing and publishing.

## 1.0.0

* Initial Flutter/Dart FFI wrapper for the SweetLine native engine.
* Add `HighlightEngine` for syntax compilation, macro definition, style registration, and analyzer creation.
* Add `TextAnalyzer` for full text, single-line, and indent guide analysis.
* Add `Document` and `DocumentAnalyzer` for managed document loading, incremental analysis, and visible-range highlight slices.
* Add Dart models for document highlights, token spans, inline styles, line states, and indent guide results.
* Add native buffer parsing and native error / syntax compile error handling.
