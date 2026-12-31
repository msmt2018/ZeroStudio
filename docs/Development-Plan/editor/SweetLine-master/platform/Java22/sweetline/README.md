# SweetLine for Java 22

SweetLine for Java 22 is a Panama FFM (Foreign Function & Memory) binding over the SweetLine C API (`c_sweetline.h`). The package bundles native desktop libraries and includes a Swing demo.

## Requirements

- JDK 22 or newer
- `--enable-native-access=ALL-UNNAMED` at runtime

## Quick Start

### Stateless Highlighting

```java
import com.qiplat.sweetline.*;

try (Engine engine = new Engine()) {
    engine.registerStyle("keyword", 1);
    engine.registerStyle("string", 2);
    engine.compileFile("syntaxes/java.json");

    HighlightResult result = engine.highlightText("Demo.java", "public class Demo {}");
    for (int i = 0; i < result.lineCount(); i++) {
        for (Token token : result.tokensOfLine(i)) {
            System.out.printf("line=%d [%d, %d) style=%d%n",
                    result.startLine() + i, token.start(), token.end(), token.styleId());
        }
    }
}
```

### Built-in Document & Incremental Analysis

`DocumentAnalyzer` defaults to `ColumnUnit.UTF16_CODE_UNITS`, matching Java `String` indices (including surrogate pairs / emoji).

```java
try (Engine engine = new Engine();
     Document doc = new Document("Demo.java", "public class Demo {\n    int x = 1;\n}")) {
    engine.registerStyle("keyword", 1);
    engine.compileFile("syntaxes/java.json");

    try (DocumentAnalyzer analyzer = engine.createDocumentAnalyzer(doc)) {
        HighlightResult full = analyzer.analyze();
        HighlightResult visible = analyzer.analyzeRange(new LineRange(0, 80));
        IndentGuideResult guides = analyzer.analyzeIndentGuides();
        BracketResult brackets = analyzer.analyzeBracketPairs();
        BracketMatch match = analyzer.findMatchingBracket(0, 18);

        HighlightResult updated = analyzer.patchAndAnalyze(
                new Range(1, 12, 1, 13), "42");
    }
}
```

### Zero-Copy Host Editor Integration (`LineSource` + `Budget` + `CancelToken`)

Host editors with their own text buffer can bind directly via `LineSource` (bridged through Panama FFM upcalls) and run budgeted, cancellable viewport analysis:

```java
List<String> lines = List.of("public class Demo {", "    int x = 1;", "}");
LineSource source = new LineSource() {
    @Override
    public int lineCount() {
        return lines.size();
    }

    @Override
    public String readLine(int line) {
        return line >= 0 && line < lines.size() ? lines.get(line) : null;
    }
};

try (Engine engine = new Engine();
     CancelToken cancelToken = new CancelToken()) {
    engine.compileFile("syntaxes/java.json");

    try (Analyzer analyzer = engine.createAnalyzer("Demo.java", source, AnalyzerConfig.DEFAULT)) {
        Budget budget = Budget.ofLines(128).withCancelToken(cancelToken);
        AdvanceResult progress = analyzer.advanceHighlight(lines.size() - 1, budget);
        HighlightResult slice = analyzer.queryHighlight(
                0, lines.size(), ColumnUnit.UTF16_CODE_UNITS, HighlightMode.EXACT, budget);
    }
}
```

## Resource Management

`Engine`, `Document`, `Analyzer`, `DocumentAnalyzer`, and `CancelToken` implement `AutoCloseable`. Always release them deterministically with try-with-resources. Closing a `DocumentAnalyzer` destroys its underlying `Analyzer` without closing the `Document`; existing analyzers retain shared ownership of compiled syntaxes even after `Engine.close()`.

## Native Loading

Native loading checks:

1. `-Dsweetline.lib.path=<dir-or-file>`
2. Bundled JAR resources (auto-extracted via `NativeLibraryExtractor`)
3. `java.library.path`

```bash
-Dsweetline.lib.path=/path/to/native/lib/dir
```

## Build and Run

```bash
cd platform/Java22
./gradlew :sweetline:build
./gradlew :demo:run
```

See [CHANGELOG.md](CHANGELOG.md) for release notes.
