# SweetLine for Apple (iOS & macOS)

SweetLine for Apple provides the Swift Package (`SweetLine`) binding over the SweetLine native C API (`c_sweetline.h`), backed by `SweetLineCoreIOS.xcframework` (iOS 14.0+) and `SweetLineCoreMacOS.xcframework` (macOS 11.0+).

## Installation (Swift Package Manager)

Published releases are distributed via [FinalScave/SweetLine-Apple](https://github.com/FinalScave/SweetLine-Apple):

```swift
dependencies: [
    .package(url: "https://github.com/FinalScave/SweetLine-Apple.git", from: "2.0.1"),
],
targets: [
    .target(
        name: "YourApp",
        dependencies: [
            .product(name: "SweetLine", package: "SweetLine-Apple"),
        ]
    ),
]
```

## Features

- One-shot highlighting (`highlightText`), stateless single-line analysis (`analyzeLine`), indent guides (`analyzeIndentGuides`), and bracket pairs (`analyzeBracketPairs`) via `Engine`
- Zero-copy external text buffer integration via `LineSource` + incremental `Analyzer`
- Cooperative budgets and cancellation via `Budget` and `CancelToken`, plus instant lookback fallback (`HighlightMode.approximate`)
- Built-in chunked `Document` and synchronous `DocumentAnalyzer` facade defaulting to `ColumnUnit.utf16CodeUnits` (matching `NSString` / `NSAttributedString` ranges)
- O(log N) arbitrary-distance matching bracket lookup via `findMatchingBracket`
- Static inline style palettes via `Engine.getPalette(syntaxName:)` and `compileJson(..., inlineStyle: true)` / `compileFile(..., inlineStyle: true)`
- Deterministic native handle cleanup via `close()` (with automatic cleanup in `deinit`)

## Quick Start (One-Shot)

```swift
import SweetLine

let engine = try Engine()
defer { engine.close() }

try engine.registerStyle("keyword", id: 1)
try engine.registerStyle("string", id: 2)
try engine.registerStyle("comment", id: 4)
try engine.compileFile("syntaxes/swift.json")

let source = """
struct Demo {
    let value = 42
}
"""

let result = try engine.highlightText(syntaxOrFile: "Demo.swift", text: source)
for lineIndex in 0..<result.lines.count {
    for token in result.tokensOfLine(lineIndex) {
        // token.start, token.length (UTF-16 code units by default), token.styleId
    }
}
```

## Managed Documents & Incremental Updates

```swift
let document = try Document(uri: "Demo.swift", text: source)
defer { document.close() }

if let analyzer = try engine.createDocumentAnalyzer(document: document) {
    defer { analyzer.close() }

    let full = try analyzer.analyze()
    let visible = LineRange(startLine: 0, lineCount: 60)
    let updated = try analyzer.patchAndAnalyzeRange(
        range: TextRange(
            start: TextPosition(line: 1, column: 16),
            end: TextPosition(line: 1, column: 18)
        ),
        newText: "100",
        visibleRange: visible
    )

    let guides = try analyzer.analyzeIndentGuides(visible)
    let brackets = try analyzer.analyzeBracketPairs(visible)
    let match = try analyzer.findMatchingBracket(line: 0, column: 12)
}
```

## External Editor Buffer (`LineSource` + `Analyzer`)

```swift
final class ArrayLineSource: LineSource {
    var lines: [String]
    init(_ lines: [String]) { self.lines = lines }
    func lineCount() -> UInt32 { UInt32(lines.count) }
    func readLine(_ line: UInt32) -> String? {
        let index = Int(line)
        return lines.indices.contains(index) ? lines[index] : nil
    }
}

let source = ArrayLineSource(["struct Demo {", "    let value = 42", "}"])
let cancelToken = CancelToken()
let budget = Budget(maxLines: 256, maxMicroseconds: 2000, cancelToken: cancelToken)

if let analyzer = try engine.createAnalyzer(fileName: "Demo.swift", source: source) {
    defer { analyzer.close() }

    let viewport = try analyzer.queryHighlight(
        startLine: 0,
        lineCount: 60,
        columnUnit: .utf16CodeUnits,
        mode: .approximate,
        budget: budget
    )

    source.lines[1] = "    let value = 100"
    let editResult = try analyzer.applyEdit(LineEdit(startLine: 1, oldEndLine: 1, newEndLine: 1))
    let progress = try analyzer.advanceHighlight(targetLine: 2, budget: budget)
}
```

## Resource Management

`Engine`, `Document`, `Analyzer`, and `DocumentAnalyzer` own native handles and release them in `deinit`. Call `close()` explicitly (e.g. via `defer`) when deterministic cleanup is preferred. Closing `Engine` does not invalidate existing `Analyzer` or `DocumentAnalyzer` instances, and closing `DocumentAnalyzer` closes its internal `Analyzer` without closing the caller-owned `Document`.

## Build & Test

```bash
cd platform/Apple
bash ./build.sh verify          # Sync XCFrameworks, build package, and run XCTest suite
bash ./build.sh demo-macos-run  # Run the macOS SwiftPM demo
```

See `Examples-iOS` and `Examples-macOS` for complete UI examples.
