# SweetLine for .NET

SweetLine is a high-performance syntax highlighting and code structure analysis engine.
This package provides the .NET / C# binding over the SweetLine native C API (`c_sweetline.h`) via P/Invoke.

## Features

- One-shot highlighting with `Engine.HighlightText(...)` and stateless single-line analysis with `Engine.AnalyzeLine(...)`
- One-shot indent guide and bracket pair analysis with `Engine.AnalyzeIndentGuides(...)` and `Engine.AnalyzeBracketPairs(...)`
- Incremental viewport-driven analysis via `Analyzer` and custom host buffers via `ILineSource`
- Built-in chunked `Document` and high-level `DocumentAnalyzer` facade defaulting to `ColumnUnit.Utf16CodeUnits` (matching .NET `string` indexing)
- Cooperative budgets and cancellation via `Budget` and `CancelToken`
- O(log N) matching bracket lookup via `FindMatchingBracket(...)`
- Static inline style palettes via `Engine.GetPalette(...)` and `CompileJson(..., inlineStyle: true)` / `CompileFile(..., inlineStyle: true)`
- Preprocessor macro support via `Engine.DefineMacro(...)` / `Engine.UndefineMacro(...)`
- Deterministic native resource release through `IDisposable`

## Install

```bash
dotnet add package SweetLine
```

## Syntax Rules

Built-in syntax rule JSON files are not embedded in the NuGet package.
Download the language rules you need from the repository `syntaxes/` directory:

- [syntaxes/](https://github.com/FinalScave/SweetLine/tree/master/syntaxes)

Load them with `Engine.CompileFile(...)` or `Engine.CompileJson(...)`.

## Quick Start

```csharp
using SweetLine;

using var engine = new Engine();
engine.RegisterStyle("keyword", 1);
engine.RegisterStyle("string", 2);
engine.RegisterStyle("comment", 3);

engine.CompileFile("syntaxes/csharp.json");
// or: engine.CompileJson(jsonString, inlineStyle: false);

HighlightResult result = engine.HighlightText("Program.cs", "public class Demo {}");
for (int i = 0; i < result.Lines.Count; i++) {
	ReadOnlySpan<Token> tokens = result.GetLineTokens(i);
	foreach (Token token in tokens) {
		Console.WriteLine($"line={result.StartLine + i} [{token.Start}, {token.End}) style={token.StyleId}");
	}
}

IndentGuideResult guides = engine.AnalyzeIndentGuides("Program.cs", "public class Demo {\n    int x;\n}");
BracketResult brackets = engine.AnalyzeBracketPairs("Program.cs", "public class Demo {}");
```

## Document and Incremental Analysis

```csharp
using var doc = new Document("Program.cs", sourceText);
using DocumentAnalyzer? analyzer = engine.CreateDocumentAnalyzer(doc);
if (analyzer is not null) {
	HighlightResult full = analyzer.Analyze();

	var editRange = new TextRange(new Position(2, 4), new Position(2, 8));
	HighlightResult updated = analyzer.PatchAndAnalyze(editRange, "newText");

	HighlightResult viewport = analyzer.AnalyzeRange(new LineRange(0, 80));
	HighlightResult updatedViewport = analyzer.PatchAndAnalyzeRange(editRange, "updated", new LineRange(0, 80));

	IndentGuideResult guides = analyzer.AnalyzeIndentGuides(new LineRange(0, 80));
	BracketResult brackets = analyzer.AnalyzeBracketPairs(new LineRange(0, 80));
	BracketMatch? partner = analyzer.FindMatchingBracket(0, 18);
}
```

## Custom Line Source, Budgets, and Cancellation

Implement `ILineSource` to connect your own editor text storage without duplicating document memory:

```csharp
sealed class ListLineSource(List<string> lines) : ILineSource {
	public uint LineCount => (uint)lines.Count;
	public string? ReadLine(uint line) => line < lines.Count ? lines[(int)line] : null;
}

var source = new ListLineSource(editorLines);
using Analyzer? analyzer = engine.CreateAnalyzer("main.cpp", source, new AnalyzerConfig(tabSize: 4));
if (analyzer is not null) {
	using var cancel = new CancelToken();
	var budget = new Budget(MaxLines: 200, MaxMicroseconds: 2000, CancelToken: cancel);

	AdvanceResult progress = analyzer.AdvanceHighlight(500, budget);
	HighlightResult viewport = analyzer.QueryHighlight(0, 80, ColumnUnit.Utf16CodeUnits, HighlightMode.Approximate, budget);

	// After mutating editorLines:
	EditResult edit = analyzer.ApplyEdit(new LineEdit(StartLine: 10, OldEndLine: 10, NewEndLine: 12));
}
```

## Single-Line Analysis

```csharp
LineAnalyzeResult line0 = engine.AnalyzeLine("cpp", "/* multi-line", startState: 0);
LineAnalyzeResult line1 = engine.AnalyzeLine("cpp", "   comment */ int x = 1;", startState: line0.EndState);
```

## Output Models

| Type | Description |
|------|-------------|
| `Token` | Compact 12-byte `readonly record struct` (`Start`, `Length`, `End`, `StyleId`, `Flags`) |
| `LineEntry` | Per-line token slice descriptor (`TokenOffset`, `TokenCount`, `EndState`, `Flags`, `IsTruncated`) |
| `HighlightResult` | Flat viewport/document result with `Lines`, `Tokens`, `GetLineTokens(int)`, `SpanCount`, `ExactFrontierLine`, `Status`, and `IsApproximate` |
| `LineAnalyzeResult` | Stateless single-line result with `Tokens`, `TokenSpan`, `EndState`, and `IsTruncated` |
| `EditResult` | Incremental edit summary (`Converged`, `DirtyStartLine`, `DirtyLineCount`, `ExactFrontierLine`) |
| `AdvanceResult` | Frontier advancement progress (`Status`, `ExactFrontierLine`, `ProcessedLines`, `HasStateChange`, `ChangedStartLine`, `ChangedLineCount`) |
| `Style` / `StylePalette` | Static inline ARGB color and font style table for a compiled syntax |
| `IndentGuideResult` | `StartLine`, `TotalLineCount`, `GuideLines`, and per-line `LineStates` (`ScopeState`) |
| `BracketResult` | `StartLine`, `TotalLineCount`, and per-line `LineBrackets` (`BracketToken`, `BracketKind`, `BracketMatchState`) |
| `BracketMatch` | Matched `Self` and `Partner` bracket `TextRange` coordinates |

## Resource Management

`Engine`, `Document`, `Analyzer`, `DocumentAnalyzer`, and `CancelToken` own native or pinned resources and implement `IDisposable`.
Existing `Analyzer` and `DocumentAnalyzer` instances retain shared native ownership of their compiled syntaxes even after `Engine` is disposed.
Disposing `DocumentAnalyzer` releases its underlying `Analyzer` (`Core`) without disposing the caller-owned `Document`.

## Native Library Resolution

Desktop native loading checks `SWEETLINE_LIB_PATH`, `DYLD_LIBRARY_PATH` (macOS) / `LD_LIBRARY_PATH` (Linux), local application folders, runtime native folders (`runtimes/<rid>/native`), and finally the system loader.

## Requirements

- .NET 8.0 or newer
- Native `sweetline` library (`sweetline.dll`, `libsweetline.so`, `libsweetline.dylib`, or iOS `SweetLineCoreIOS.xcframework`)

## Links

- Repository: [FinalScave/SweetLine](https://github.com/FinalScave/SweetLine)
- Changelog: [CHANGELOG.md](CHANGELOG.md)
- General docs: [docs](https://github.com/FinalScave/SweetLine/tree/master/docs)
