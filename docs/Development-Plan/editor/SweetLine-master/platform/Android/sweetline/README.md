# SweetLine for Android

SweetLine for Android exposes the SweetLine incremental highlighting and structural analysis engine through a Java/JNI API.

## Features

- One-shot highlighting, single-line analysis, indent guides, and bracket pairs via `Engine`
- Zero-copy external editor integration via `LineSource` + incremental `Analyzer`
- Budgeted and cooperatively cancellable advancement (`Budget`, `CancelToken`, `HighlightMode.EXACT` / `APPROXIMATE`)
- O(log N) arbitrary-distance bracket matching (`findMatchingBracket`) and structural Dyck B-Tree queries
- Built-in chunked `Document` and synchronous `DocumentAnalyzer` defaulting to `ColumnUnit.UTF16_CODE_UNITS`
- Direct `Spannable` rendering (`analyzeAsSpannable`, `patchAndAnalyzeAsSpannable`) with automatic `StylePalette` inline-style support
- Deterministic native lifetime management through `AutoCloseable`

## Quick Start (One-Shot)

```java
import com.qiplat.sweetline.*;

try (Engine engine = new Engine()) {
    engine.registerStyle("keyword", 1);
    engine.registerStyle("string", 2);
    engine.compileJson(syntaxJson);

    HighlightResult result = engine.highlightText("MainActivity.java", sourceCode);
    for (int i = 0; i < result.lineCount(); i++) {
        for (Token token : result.tokensOfLine(i)) {
            // token.start, token.length are UTF-16 code units matching Java String indices
        }
    }
}
```

## Managed Documents & Android `Spannable`

```java
try (Engine engine = new Engine();
     Document document = new Document("MainActivity.java", sourceCode)) {
    engine.registerStyle("keyword", 1);
    engine.compileJson(syntaxJson);

    try (DocumentAnalyzer analyzer = engine.createDocumentAnalyzer(document)) {
        if (analyzer != null) {
            Spannable initial = analyzer.analyzeAsSpannable(styleFactory);
            Range editRange = new Range(new Position(0, 0), new Position(0, 0));
            Spannable updated = analyzer.patchAndAnalyzeAsSpannable(editRange, "// hello\n", styleFactory);
        }
    }
}
```

## Incremental External Editor (`LineSource` + `Analyzer`)

```java
try (Engine engine = new Engine();
     CancelToken cancelToken = new CancelToken()) {
    engine.registerStyle("keyword", 1);
    engine.compileJson(syntaxJson);

    try (Analyzer analyzer = engine.createAnalyzer("Editor.java", myLineSource, AnalyzerConfig.DEFAULT)) {
        Budget frameBudget = Budget.withTimeLimit(2000L, cancelToken);
        HighlightResult viewport = analyzer.queryHighlight(
                0, 80, ColumnUnit.UTF16_CODE_UNITS, HighlightMode.APPROXIMATE, frameBudget);

        EditResult edit = analyzer.applyEdit(new LineEdit(10, 10, 11));
        AdvanceResult progress = analyzer.advanceHighlight(500, frameBudget);
        BracketMatch match = analyzer.findMatchingBracket(10, 4);
    }
}
```

## Resource Management

`Engine`, `Document`, `Analyzer`, `DocumentAnalyzer`, and `CancelToken` implement `AutoCloseable`.
Prefer try-with-resources to release native handles deterministically. Calling `close()` more than once is safe.
Closing `Engine` does not invalidate existing `Analyzer` or `DocumentAnalyzer` instances because they retain shared ownership of their compiled syntax.

## Build

```bash
cd platform/Android
./gradlew :sweetline:assembleRelease
```

The Android library builds `arm64-v8a` and `x86_64` native binaries.

See [CHANGELOG.md](CHANGELOG.md) for release notes.
