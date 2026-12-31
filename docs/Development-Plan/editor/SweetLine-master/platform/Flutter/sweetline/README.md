# sweetline

SweetLine Flutter/Dart FFI package.

It wraps the SweetLine native C API (`c_sweetline.h`) and provides a Dart-friendly API for:

- one-shot full-text highlighting, single-line analysis, indent guides, and bracket pairs
- zero-copy external `LineSource` incremental analysis via `Analyzer`
- budgeted and cancellable lexical/structural frontier advancement (`Budget`, `CancelToken`)
- built-in chunked `Document` and synchronous `DocumentAnalyzer` facade
- UTF-16 code unit, UTF-8 code point, and UTF-8 byte column encodings (`ColumnUnit`)
- O(log N) matching bracket lookup (`findMatchingBracket`)
- static inline style palettes (`StylePalette`, `Style`)

## Features

- `Engine` for macro management, style registration, grammar compilation, style palette lookup, one-shot analysis, and analyzer creation
- `LineSource` + `Analyzer` for incremental editing (`applyEdit` / `applyEdits`), budgeted frontier advancement (`advanceHighlight` / `advanceStructure`), and reusable-buffer viewport queries
- `Document` + `DocumentAnalyzer` for managed UTF-8 text patching and UTF-16-default highlighting
- Compact flat `HighlightResult` (`lines`, `tokens`, `tokensOfLine(...)`) plus `IndentGuideResult`, `BracketResult`, and `BracketMatch`
- Explicit native resource release with `close()` or `dispose()`

## Supported platforms

The published package bundles prebuilt native libraries for:

- Android `arm64-v8a`
- Android `x86_64`
- Linux `aarch64`
- Linux `x86_64`
- macOS `arm64`
- macOS `x86_64`
- Windows `x86_64`
- iOS device `arm64`
- iOS simulator `arm64`

Web is not supported.
The Apple native binaries require iOS 14.0 or macOS 11.0 and newer.

## Load syntax rules

SweetLine does not hardcode language grammars in the Dart layer. Provide syntax JSON files from the repository's [`syntaxes/`](https://github.com/FinalScave/SweetLine/tree/master/syntaxes) directory and compile them into an `Engine`:

```dart
import 'package:flutter/services.dart' show rootBundle;
import 'package:sweetline/sweetline.dart';

Future<Engine> createEngine() async {
  final engine = Engine();
  engine.registerStyle('keyword', 1);
  engine.registerStyle('string', 2);

  final dartSyntax = await rootBundle.loadString('assets/syntaxes/dart.json');
  engine.compileJson(dartSyntax);
  return engine;
}
```

Use `compileJson(json, inlineStyle: true)` (or `compileFile(path, inlineStyle: true)`) when compiling grammars with embedded `styles[]`, then retrieve the static palette with `engine.getPalette(syntaxName)`.

## Quick start (one-shot highlighting)

```dart
import 'package:sweetline/sweetline.dart';

void highlightSnippet(Engine engine) {
  final result = engine.highlightText(
    'main.dart',
    'class Foo<T> {\n  final int value;\n}',
  );

  for (var line = 0; line < result.lines.length; line++) {
    for (final token in result.tokensOfLine(line)) {
      print(
        'line=${result.startLine + line} '
        'start=${token.start} length=${token.length} styleId=${token.styleId}',
      );
    }
  }
}
```

## Managed document analysis (`DocumentAnalyzer`)

Use `Document` and `DocumentAnalyzer` when you want SweetLine to manage document text and incremental patching with UTF-16 code unit coordinates by default:

```dart
import 'package:sweetline/sweetline.dart';

void analyzeDocument(Engine engine, String source) {
  final document = Document('main.dart', source);
  DocumentAnalyzer? analyzer;

  try {
    analyzer = engine.createDocumentAnalyzer(
      document,
      config: const AnalyzerConfig(tabSize: 4),
    );
    if (analyzer == null) {
      throw StateError('No matching syntax for main.dart');
    }

    final full = analyzer.analyze();
    final updated = analyzer.patchAndAnalyzeRange(
      const TextRange(TextPosition(1, 0), TextPosition(1, 0)),
      '  print(value);\n',
      const LineRange(0, 40),
    );
    final guides = analyzer.analyzeIndentGuides();
    final brackets = analyzer.analyzeBracketPairs();
    final match = analyzer.findMatchingBracket(0, 13);

    print('${full.spanCount} -> ${updated.spanCount}, guides=${guides.guideLines.length}');
    print('brackets=${brackets.lines.length}, match=$match');
  } finally {
    analyzer?.close();
    document.close();
  }
}
```

## External editor buffer (`LineSource` + `Analyzer`)

Implement `LineSource` to bind your own rope or piece-tree buffer directly to `Analyzer`:

```dart
import 'package:sweetline/sweetline.dart';

class ListLineSource implements LineSource {
  ListLineSource(this.lines);

  final List<String> lines;

  @override
  int get lineCount => lines.length;

  @override
  String? readLine(int line) =>
      line >= 0 && line < lines.length ? lines[line] : null;
}

void incrementalViewport(Engine engine, ListLineSource source) {
  final analyzer = engine.createAnalyzer('main.dart', source);
  if (analyzer == null) {
    return;
  }
  final cancelToken = CancelToken();
  try {
    final progress = analyzer.advanceHighlight(
      source.lineCount > 0 ? source.lineCount - 1 : 0,
      budget: Budget(maxLines: 500, cancelToken: cancelToken),
    );
    final viewport = analyzer.queryHighlight(
      0,
      40,
      columnUnit: ColumnUnit.utf16CodeUnits,
      mode: HighlightMode.approximate,
    );
    print('status=${progress.status}, frontier=${viewport.exactFrontierLine}');
  } finally {
    cancelToken.close();
    analyzer.close();
  }
}
```

## API overview

### `Engine`

- `defineMacro(String name)` / `undefineMacro(String name)`
- `registerStyle(String name, int styleId)` / `getStyleName(int styleId)`
- `compileJson(String json, {bool inlineStyle = false})` / `compileFile(String path, {bool inlineStyle = false})`
- `getPalette(String syntaxName)`
- `highlightText(String syntaxOrFile, String text, {ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits})`
- `analyzeLine(String syntaxOrFile, String lineText, {int startState = 0, ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits})`
- `analyzeIndentGuides(String syntaxOrFile, String text, {int tabSize = 4})`
- `analyzeBracketPairs(String syntaxOrFile, String text, {ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits})`
- `createAnalyzer(String fileName, LineSource source, {AnalyzerConfig config})`
- `createAnalyzerBySyntax(String syntaxName, LineSource source, {AnalyzerConfig config})`
- `createDocumentAnalyzer(Document document, {String? syntaxOrFile, AnalyzerConfig config})`
- `close()` / `dispose()`

### `Document`

- `Document(String uri, [String content = ''])`
- `uri` / `lineCount`
- `setText(String content)` / `getText()` / `getLine(int line)`
- `patch(TextRange range, String newText, {ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits})`
- `close()` / `dispose()`

### `Analyzer`

- `applyEdit(LineEdit edit, {Budget? localBudget})` / `applyEdits(List<LineEdit> edits, {Budget? localBudget})`
- `advanceHighlight(int targetLine, {Budget? budget})` / `advanceStructure(int targetLine, {Budget? budget})`
- `queryHighlight(int startLine, int lineCount, {ColumnUnit columnUnit, HighlightMode mode, Budget? budget})`
- `queryIndentGuides(int startLine, int lineCount, {Budget? budget})`
- `queryBracketPairs(int startLine, int lineCount, {ColumnUnit columnUnit, Budget? budget})`
- `findMatchingBracket(int line, int column, {ColumnUnit columnUnit, Budget? budget})`
- `highlightFrontier` / `structureFrontier`
- `close()` / `dispose()`

### `DocumentAnalyzer`

- `document` / `core`
- `analyze({ColumnUnit columnUnit})`
- `analyzeRange(LineRange range, {ColumnUnit columnUnit, HighlightMode mode, Budget? budget})`
- `patchAndAnalyze(TextRange range, String newText, {ColumnUnit columnUnit})`
- `patchAndAnalyzeRange(TextRange range, String newText, LineRange visibleRange, {ColumnUnit columnUnit, HighlightMode mode, Budget? budget})`
- `analyzeIndentGuides({LineRange? range, Budget? budget})`
- `analyzeBracketPairs({LineRange? range, ColumnUnit columnUnit, Budget? budget})`
- `findMatchingBracket(int line, int column, {ColumnUnit columnUnit, Budget? budget})`
- `close()` / `dispose()`

## Error handling

- `Engine.compileJson(...)` and `Engine.compileFile(...)` throw `SyntaxCompileError` with native `sl_error_t` codes when syntax compilation fails.
- Other native errors throw `SweetLineException`.

## Lifecycle

`Engine`, `Document`, `Analyzer`, `DocumentAnalyzer`, and `CancelToken` own native resources. Call `close()` (or its alias `dispose()`) when each instance is no longer needed. Existing analyzers retain native ownership of their compiled syntaxes even if the `Engine` is closed first. Closing a `DocumentAnalyzer` closes its internal `Analyzer` without closing the caller-owned `Document`.
