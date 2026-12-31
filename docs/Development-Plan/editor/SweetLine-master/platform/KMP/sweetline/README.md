# SweetLine KMP

SweetLine KMP is the Kotlin Multiplatform binding for the SweetLine native syntax highlighting engine. It provides one Kotlin API across Android, iOS, and JVM Desktop for stateless highlighting, incremental editor analysis with external `LineSource` or built-in `Document`, budgeted/cancellable advancement, indent guides, and bracket pair analysis.

## Supported platforms

| Kotlin target | Runtime requirement | Architectures | Native integration |
| --- | --- | --- | --- |
| Android | Android 7.0 / API 24+ | arm64-v8a, x86_64 | JNI |
| iOS | iOS 14.0+ | arm64 device, arm64 simulator | Kotlin/Native cinterop and `SweetLineCoreIOS.xcframework` |
| JVM Desktop | Java 22+ on Windows | x64 | Foreign Function & Memory API |
| JVM Desktop | Java 22+ on Linux | x64, arm64 | Foreign Function & Memory API |
| JVM Desktop | Java 22+ on macOS 11.0+ | x64, arm64 | Foreign Function & Memory API |

## Installation

Add the dependency to the shared source set:

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("com.qiplat:sweetline-kmp:2.0.1")
        }
    }
}
```

Android consumers receive the native library through the Android artifact. JVM desktop artifacts bundle the supported native runtimes and extract the matching library automatically.

### iOS application setup

The Kotlin dependency contains the iOS cinterop bindings, while the final Xcode application links and embeds `SweetLineCoreIOS.xcframework`:

1. Extract `SweetLineCoreIOS.xcframework.zip` from the matching SweetLine release.
2. Add `SweetLineCoreIOS.xcframework` to the Xcode application target.
3. Select **Embed & Sign** for the framework.
4. Ensure the application links `SweetLineCoreIOS` for both device and simulator builds.

## Engine setup and stateless analysis

Create one `Engine` for compiling syntax definitions and registering styles:

```kotlin
Engine().use { engine ->
    engine.defineMacro("MOBILE")
    engine.registerStyle("keyword", 1)
    engine.registerStyle("string", 2)
    engine.compileJson(syntaxJson)

    val highlight = engine.highlightText("Main.kt", sourceText)
    val lineResult = engine.analyzeLine("Main.kt", firstLine, startState = 0)
    val indentGuides = engine.analyzeIndentGuides("Main.kt", sourceText, tabSize = 4)
    val bracketPairs = engine.analyzeBracketPairs("Main.kt", sourceText)
}
```

For grammars with embedded `styles[]`, compile with `inlineStyle = true` and query the static `StylePalette`:

```kotlin
engine.compileJson(inlineStyleJson, inlineStyle = true)
val palette = engine.getPalette("java")
val style = palette?.style(token.styleId)
```

## Managed documents and synchronous incremental updates

Use `Document` and `DocumentAnalyzer` for synchronous editing workflows (column coordinates default to `ColumnUnit.UTF16_CODE_UNITS` to match Kotlin `String` indices):

```kotlin
Document("Main.kt", sourceText).use { document ->
    engine.createDocumentAnalyzer(document, config = AnalyzerConfig(tabSize = 4))?.use { analyzer ->
        val initial = analyzer.analyze()

        val updated = analyzer.patchAndAnalyze(
            range = TextRange(Position(4, 8), Position(4, 13)),
            newText = "updatedValue",
        )

        val viewport = analyzer.analyzeRange(LineRange(startLine = 40, lineCount = 80))
        val guides = analyzer.analyzeIndentGuides(LineRange(startLine = 40, lineCount = 80))
        val brackets = analyzer.analyzeBracketPairs(LineRange(startLine = 40, lineCount = 80))
        val match = analyzer.findMatchingBracket(line = 10, column = 12)
    }
}
```

## Zero-copy incremental analysis with `LineSource`, `Budget`, and `CancelToken`

Editors with their own rope or piece-tree text buffer can implement `LineSource` and drive incremental lexical and structural frontiers directly through `Analyzer`:

```kotlin
val source = object : LineSource {
    override fun lineCount(): Int = bufferLines.size
    override fun readLine(line: Int): String? = bufferLines.getOrNull(line)
}

CancelToken().use { cancelToken ->
    engine.createAnalyzer("Main.kt", source, AnalyzerConfig(tabSize = 4))?.use { analyzer ->
        val progress = analyzer.advanceHighlight(
            targetLine = 500,
            budget = Budget(maxLines = 64, maxMicroseconds = 2000L, cancelToken = cancelToken),
        )

        val viewport = analyzer.queryHighlight(
            startLine = 100,
            lineCount = 60,
            columnUnit = ColumnUnit.UTF16_CODE_UNITS,
            mode = HighlightMode.APPROXIMATE,
        )

        val editResult = analyzer.applyEdit(LineEdit(startLine = 10, oldEndLine = 10, newEndLine = 11))
    }
}
```

## Public API overview

| Type | Key operations |
| --- | --- |
| `Engine` | `defineMacro`, `undefineMacro`, `registerStyle`, `styleName`, `compileJson`, `compileFile`, `getPalette`, `highlightText`, `analyzeLine`, `analyzeIndentGuides`, `analyzeBracketPairs`, `createAnalyzer`, `createAnalyzerBySyntax`, `createDocumentAnalyzer`, `close` |
| `Document` | `uri`, `lineCount`, `setText`, `getText`, `lineText`, `patch`, `close` |
| `Analyzer` | `applyEdit`, `applyEdits`, `advanceHighlight`, `advanceStructure`, `queryHighlight`, `queryIndentGuides`, `queryBracketPairs`, `findMatchingBracket`, `highlightFrontier`, `structureFrontier`, `close` |
| `DocumentAnalyzer` | `analyze`, `analyzeRange`, `patchAndAnalyze`, `patchAndAnalyzeRange`, `analyzeIndentGuides`, `analyzeBracketPairs`, `findMatchingBracket`, `document`, `core`, `close` |
| `CancelToken` | `cancel`, `reset`, `isCancelled`, `close` |

All native handle types implement `AutoCloseable` with repeat-safe `close()`.

## Error handling

Invalid syntax definitions throw `SyntaxCompileError` (a `RuntimeException`) with native `errorCode` and `message`:

```kotlin
try {
    engine.compileJson(syntaxJson)
} catch (error: SyntaxCompileError) {
    println("Syntax error ${error.errorCode}: ${error.message}")
}
```

## JVM native library loading

On JVM desktop, SweetLine first checks `-Dsweetline.lib.path=<dir-or-file>`, then extracts the native library bundled in the artifact, and finally falls back to `System.loadLibrary("sweetline")`.

```shell
java -Dsweetline.lib.path=/path/to/native-libraries -jar application.jar
```

## Demo applications

```shell
cd platform/KMP
./gradlew :demo:assembleDebug   # Android
./gradlew :demo:jvmRun          # JVM Desktop (Java 22+)
```

For iOS, open `platform/KMP/iosApp/iosApp.xcodeproj` in Xcode and run the `iosApp` scheme.
