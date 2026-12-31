import XCTest
@testable import SweetLine

private final class ArrayLineSource: LineSource {
    var lines: [String]

    init(_ lines: [String]) {
        self.lines = lines
    }

    func lineCount() -> UInt32 {
        UInt32(lines.count)
    }

    func readLine(_ line: UInt32) -> String? {
        let index = Int(line)
        guard lines.indices.contains(index) else { return nil }
        return lines[index]
    }
}

final class SweetLineTests: XCTestCase {
    func testDefaultsAndVersion() {
        XCTAssertEqual(SweetLineSDK.version, "2.0.1")

        let config = AnalyzerConfig()
        XCTAssertEqual(config.tabSize, 4)
        XCTAssertEqual(config.maxLineBytes, 16384)
        XCTAssertEqual(config.regexRetryLimit, 100000)
        XCTAssertEqual(config.approximateLookback, 64)
        XCTAssertTrue(config.enableIndentGuides)
        XCTAssertTrue(config.enableBracketPairs)

        let budget = Budget()
        XCTAssertEqual(budget.maxLines, 0)
        XCTAssertEqual(budget.maxBytes, 0)
        XCTAssertEqual(budget.maxMicroseconds, 0)
        XCTAssertNil(budget.cancelToken)
    }

    func testErrorCodeConstantsMatchNativeABI() {
        XCTAssertEqual(SyntaxCompileError.ok, 0)
        XCTAssertEqual(SyntaxCompileError.invalidHandle, 1)
        XCTAssertEqual(SyntaxCompileError.invalidArgument, 2)
        XCTAssertEqual(SyntaxCompileError.syntaxNotFound, 3)
        XCTAssertEqual(SyntaxCompileError.bufferTooSmall, 4)
        XCTAssertEqual(SyntaxCompileError.jsonPropertyMissed, -1)
        XCTAssertEqual(SyntaxCompileError.jsonPropertyInvalid, -2)
        XCTAssertEqual(SyntaxCompileError.patternInvalid, -3)
        XCTAssertEqual(SyntaxCompileError.stateInvalid, -4)
        XCTAssertEqual(SyntaxCompileError.jsonInvalid, -5)
        XCTAssertEqual(SyntaxCompileError.fileNotExists, -6)
        XCTAssertEqual(SyntaxCompileError.fileInvalid, -7)
        XCTAssertEqual(SyntaxCompileError.importSyntaxNotFound, -8)
        XCTAssertEqual(SyntaxCompileError.stateReferenceNotFound, -9)
        XCTAssertEqual(SyntaxCompileError.inlineStyleReferenceNotFound, -10)
    }

    func testEngineOneShotApisAndMacros() throws {
        let engine = try Engine()
        defer { engine.close() }
        try registerStyleNames(engine)
        try engine.defineMacro("APPLE")
        try engine.undefineMacro("APPLE")
        XCTAssertEqual(try engine.styleName(1), "keyword")
        XCTAssertEqual(try engine.styleName(999), "default")

        try engine.compileFile(try syntaxFileURL("swift.json").path)

        let source = """
        struct Demo {
            let value = 42
        }
        """

        let highlight = try engine.highlightText(syntaxOrFile: "Demo.swift", text: source)
        XCTAssertEqual(highlight.columnUnit, .utf16CodeUnits)
        XCTAssertEqual(highlight.startLine, 0)
        XCTAssertEqual(highlight.totalLineCount, 3)
        XCTAssertEqual(highlight.lines.count, 3)
        XCTAssertGreaterThan(highlight.spanCount, 0)
        XCTAssertEqual(highlight.status, .complete)
        XCTAssertFalse(highlight.isApproximate)

        let firstLineTokens = highlight.tokensOfLine(0)
        XCTAssertFalse(firstLineTokens.isEmpty)
        XCTAssertEqual(firstLineTokens.first?.styleId, 1)
        XCTAssertEqual(firstLineTokens.first?.start, 0)
        XCTAssertEqual(firstLineTokens.first?.length, 6)

        let lineResult = try engine.analyzeLine(syntaxOrFile: "swift", lineText: "    let value = 42", startState: 0)
        XCTAssertFalse(lineResult.tokens.isEmpty)
        XCTAssertFalse(lineResult.isTruncated)
        XCTAssertEqual(lineResult.tokens.first?.styleId, 1)

        let guides = try engine.analyzeIndentGuides(syntaxOrFile: "swift", text: source, tabSize: 4)
        XCTAssertEqual(guides.startLine, 0)
        XCTAssertEqual(guides.totalLineCount, 3)
        XCTAssertEqual(guides.lineStates.count, 3)
        XCTAssertEqual(guides.lineStates[1].indentLevel, 1)

        let brackets = try engine.analyzeBracketPairs(syntaxOrFile: "swift", text: source)
        XCTAssertEqual(brackets.startLine, 0)
        XCTAssertEqual(brackets.totalLineCount, 3)
        XCTAssertEqual(brackets.lines.count, 3)
        let allBrackets = brackets.lines.flatMap(\.tokens)
        XCTAssertEqual(allBrackets.count, 2)
        XCTAssertEqual(allBrackets[0].kind, .open)
        XCTAssertEqual(allBrackets[0].state, .matched)
        XCTAssertEqual(allBrackets[0].partnerRange, allBrackets[1].range)
    }

    func testDocumentLifecycleAndPatching() throws {
        let document = try Document(uri: "Demo.swift", text: "let a = 1\nlet b = 2")
        defer { document.close() }

        XCTAssertEqual(document.uri, "Demo.swift")
        XCTAssertEqual(document.lineCount, 2)
        XCTAssertEqual(try document.lineText(0), "let a = 1")
        XCTAssertEqual(try document.lineText(1), "let b = 2")
        XCTAssertEqual(try document.getText(), "let a = 1\nlet b = 2")

        let edit = try document.patch(
            range: TextRange(start: TextPosition(line: 0, column: 4), end: TextPosition(line: 0, column: 5)),
            newText: "alpha\nlet mid = 0"
        )
        XCTAssertEqual(edit, LineEdit(startLine: 0, oldEndLine: 0, newEndLine: 1))
        XCTAssertEqual(document.lineCount, 3)
        XCTAssertEqual(try document.lineText(0), "let alpha")
        XCTAssertEqual(try document.lineText(1), "let mid = 0 = 1")
        XCTAssertEqual(try document.lineText(2), "let b = 2")

        try document.setText("")
        XCTAssertEqual(try document.getText(), "")

        document.close()
        XCTAssertThrowsError(try document.getText()) { error in
            XCTAssertEqual(error as? SweetLineError, .closedObject("Document"))
        }
    }

    func testDocumentAnalyzerFullAndIncrementalFlows() throws {
        let source = """
        struct Demo {
            func compute(x: Int) -> Int {
                if x > 0 {
                    return x + 1
                } else {
                    return 0
                }
            }
        }
        """

        let engine = try Engine()
        defer { engine.close() }
        try registerStyleNames(engine)
        try engine.compileFile(try syntaxFileURL("swift.json").path)

        let document = try Document(uri: "file:///Demo.swift", text: source)
        defer { document.close() }

        let analyzer = try XCTUnwrap(engine.createDocumentAnalyzer(document: document))
        defer { analyzer.close() }

        let full = try analyzer.analyze()
        XCTAssertEqual(full.totalLineCount, 9)
        XCTAssertEqual(full.lines.count, 9)
        XCTAssertEqual(full.exactFrontierLine, 9)
        XCTAssertEqual(analyzer.core.highlightFrontier, 9)

        let slice = try analyzer.analyzeRange(LineRange(startLine: 2, lineCount: 4))
        XCTAssertEqual(slice.startLine, 2)
        XCTAssertEqual(slice.lines.count, 4)

        let patched = try analyzer.patchAndAnalyze(
            range: TextRange(start: TextPosition(line: 3, column: 19), end: TextPosition(line: 3, column: 24)),
            newText: "x * 2"
        )
        XCTAssertEqual(patched.totalLineCount, 9)
        XCTAssertEqual(try document.lineText(3), "            return x * 2")

        let patchedRange = try analyzer.patchAndAnalyzeRange(
            range: TextRange(start: TextPosition(line: 5, column: 19), end: TextPosition(line: 5, column: 20)),
            newText: "42",
            visibleRange: LineRange(startLine: 4, lineCount: 3)
        )
        XCTAssertEqual(patchedRange.startLine, 4)
        XCTAssertEqual(patchedRange.lines.count, 3)

        let guides = try analyzer.analyzeIndentGuides()
        XCTAssertEqual(guides.startLine, 0)
        XCTAssertEqual(guides.totalLineCount, 9)
        XCTAssertEqual(guides.lineStates.count, 9)
        XCTAssertFalse(guides.guideLines.isEmpty)

        let guideSlice = try analyzer.analyzeIndentGuides(LineRange(startLine: 2, lineCount: 4))
        XCTAssertEqual(guideSlice.startLine, 2)
        XCTAssertEqual(guideSlice.lineStates.count, 4)
        XCTAssertTrue(guideSlice.guideLines.contains { $0.continuesBefore && $0.continuesAfter })

        let brackets = try analyzer.analyzeBracketPairs()
        XCTAssertEqual(brackets.totalLineCount, 9)
        XCTAssertGreaterThan(brackets.lines.flatMap(\.tokens).count, 0)

        let bracketSlice = try analyzer.analyzeBracketPairs(LineRange(startLine: 0, lineCount: 3))
        XCTAssertEqual(bracketSlice.startLine, 0)
        XCTAssertEqual(bracketSlice.lines.count, 3)

        let openBraceCol = UInt32(("struct Demo {" as NSString).length - 1)
        let match = try XCTUnwrap(analyzer.findMatchingBracket(line: 0, column: openBraceCol))
        XCTAssertEqual(match.selfLine, 0)
        XCTAssertEqual(match.selfColumn, openBraceCol)
        XCTAssertEqual(match.selfLength, 1)
        XCTAssertEqual(match.partnerLine, 8)
        XCTAssertEqual(match.partnerColumn, 0)
        XCTAssertEqual(match.partnerLength, 1)

        XCTAssertNil(try analyzer.findMatchingBracket(line: 0, column: 0))

        analyzer.close()
        XCTAssertThrowsError(try analyzer.analyze()) { error in
            XCTAssertEqual(error as? SweetLineError, .closedObject("DocumentAnalyzer"))
        }
    }

    func testCustomLineSourceIncrementalAnalyzerAndBufferReuse() throws {
        let engine = try Engine()
        defer { engine.close() }
        try registerStyleNames(engine)
        try engine.compileFile(try syntaxFileURL("swift.json").path)

        let source = ArrayLineSource([
            "func greet() {",
            "    let a = 1",
            "    let b = 2",
            "    let c = 3",
            "}",
        ])

        let byFile = try XCTUnwrap(engine.createAnalyzer(fileName: "Sample.swift", source: source))
        defer { byFile.close() }

        let bySyntax = try XCTUnwrap(engine.createAnalyzer(syntaxName: "swift", source: source))
        defer { bySyntax.close() }

        let initial = try byFile.queryHighlight(startLine: 0, lineCount: 5, columnUnit: .utf16CodeUnits, mode: .exact)
        XCTAssertEqual(initial.lines.count, 5)
        XCTAssertEqual(byFile.highlightFrontier, 5)

        let structAdv = try byFile.advanceStructure(targetLine: 4)
        XCTAssertEqual(structAdv.status, .complete)
        XCTAssertEqual(byFile.structureFrontier, 5)

        // Mutate the external LineSource and notify the analyzer via applyEdit.
        source.lines[2] = "    let b = (1 + 2 + 3 + 4 + 5 + 6 + 7 + 8 + 9 + 10)"
        let editResult = try byFile.applyEdit(LineEdit(startLine: 2, oldEndLine: 2, newEndLine: 2))
        XCTAssertTrue(editResult.converged)
        XCTAssertEqual(editResult.exactFrontierLine, 5)

        // Query a dense line repeatedly to exercise internal buffer growth and reuse.
        let denseLine = (0..<80).map { "let v\($0) = \($0)" }.joined(separator: "; ")
        source.lines[1] = denseLine
        try byFile.applyEdits([LineEdit(startLine: 1, oldEndLine: 1, newEndLine: 1)])
        let firstDense = try byFile.queryHighlight(range: LineRange(startLine: 1, lineCount: 1), options: HighlightOptions(mode: .exact))
        let secondDense = try byFile.queryHighlight(range: LineRange(startLine: 1, lineCount: 1), options: HighlightOptions(mode: .exact))
        XCTAssertEqual(firstDense, secondDense)
        XCTAssertGreaterThan(firstDense.spanCount, 100)

        let match = try XCTUnwrap(byFile.findMatchingBracket(line: 0, column: 13))
        XCTAssertEqual(match.partnerLine, 4)
        XCTAssertEqual(match.partnerColumn, 0)
    }

    func testApproximateVsExactModeAndBudgetCancellation() throws {
        let engine = try Engine()
        defer { engine.close() }
        try registerStyleNames(engine)
        try engine.compileFile(try syntaxFileURL("swift.json").path)

        var lines: [String] = []
        lines.reserveCapacity(400)
        lines.append("/* block comment start")
        for i in 1..<399 {
            lines.append("   commented line \(i) with let x = \(i)")
        }
        lines.append("*/")

        let source = ArrayLineSource(lines)
        let config = AnalyzerConfig(approximateLookback: 16)
        let analyzer = try XCTUnwrap(engine.createAnalyzer(syntaxName: "swift", source: source, config: config))
        defer { analyzer.close() }

        // Far viewport query in approximate mode does not advance exact frontier to line 350.
        let approx = try analyzer.queryHighlight(startLine: 300, lineCount: 10, mode: .approximate)
        XCTAssertTrue(approx.isApproximate)
        XCTAssertEqual(approx.startLine, 300)
        XCTAssertEqual(approx.lines.count, 10)
        XCTAssertLessThan(analyzer.highlightFrontier, 300)

        // Budget-limited exact advancement stops early with .budgetExceeded.
        let budgeted = try analyzer.advanceHighlight(targetLine: 399, budget: Budget(maxLines: 25))
        XCTAssertEqual(budgeted.status, .budgetExceeded)
        XCTAssertEqual(budgeted.processedLines, 25)
        XCTAssertEqual(budgeted.exactFrontierLine, 25)

        // Pre-cancelled token immediately stops with .cancelled.
        let token = CancelToken()
        XCTAssertFalse(token.isCancelled)
        token.cancel()
        XCTAssertTrue(token.isCancelled)

        let cancelled = try analyzer.advanceHighlight(targetLine: 399, budget: Budget(cancelToken: token))
        XCTAssertEqual(cancelled.status, .cancelled)
        XCTAssertEqual(cancelled.processedLines, 0)

        // Resetting the token allows advancement to complete to EOF.
        token.reset()
        XCTAssertFalse(token.isCancelled)
        let completed = try analyzer.advanceHighlight(targetLine: 399, budget: Budget(cancelToken: token))
        XCTAssertEqual(completed.status, .complete)
        XCTAssertEqual(completed.exactFrontierLine, 400)

        // Exact query on line 300 now reflects the active block comment state.
        let exact = try analyzer.queryHighlight(startLine: 300, lineCount: 1, mode: .exact)
        XCTAssertFalse(exact.isApproximate)
        XCTAssertEqual(exact.tokensOfLine(0).first?.styleId, 4)
    }

    func testColumnUnitsWithUtf16EmojiAndMultiByteText() throws {
        let engine = try Engine()
        defer { engine.close() }
        try registerStyleNames(engine)
        try engine.compileFile(try syntaxFileURL("swift.json").path)

        // "let " (4) + "🚀" (UTF-8: 4 bytes, codepoints: 1, UTF-16: 2 units) + " = " (3) + "\"你好\"" (UTF-8: 8 bytes, codepoints: 4, UTF-16: 4 units)
        let line = "let 🚀 = \"你好\""

        let utf8Bytes = try engine.analyzeLine(syntaxOrFile: "swift", lineText: line, columnUnit: .utf8Bytes)
        let codePoints = try engine.analyzeLine(syntaxOrFile: "swift", lineText: line, columnUnit: .utf8CodePoints)
        let utf16Units = try engine.analyzeLine(syntaxOrFile: "swift", lineText: line, columnUnit: .utf16CodeUnits)

        let strBytes = try XCTUnwrap(utf8Bytes.tokens.first { $0.styleId == 2 })
        let strCP = try XCTUnwrap(codePoints.tokens.first { $0.styleId == 2 })
        let strUTF16 = try XCTUnwrap(utf16Units.tokens.first { $0.styleId == 2 })

        XCTAssertEqual(strBytes.start, 11)
        XCTAssertEqual(strBytes.length, 8)

        XCTAssertEqual(strCP.start, 8)
        XCTAssertEqual(strCP.length, 4)

        XCTAssertEqual(strUTF16.start, 9)
        XCTAssertEqual(strUTF16.length, 4)

        let nsLine = line as NSString
        let extracted = nsLine.substring(with: NSRange(location: Int(strUTF16.start), length: Int(strUTF16.length)))
        XCTAssertEqual(extracted, "\"你好\"")
    }

    func testInlineStylePalette() throws {
        let engine = try Engine()
        defer { engine.close() }
        try engine.compileFile(try syntaxFileURL("java-inlineStyle.json").path, inlineStyle: true)

        let palette = try engine.getPalette(syntaxName: "java")
        XCTAssertTrue(palette.hasInlineStyles)
        XCTAssertGreaterThan(palette.styles.count, 1)

        let result = try engine.highlightText(syntaxOrFile: "Main.java", text: "public class Main {}")
        let firstToken = try XCTUnwrap(result.tokensOfLine(0).first)
        XCTAssertGreaterThan(firstToken.styleId, 0)

        let style = try XCTUnwrap(palette.style(for: firstToken.styleId))
        XCTAssertNotEqual(style.foreground, 0)

        let combined = Style(
            foreground: 0x112233,
            background: 0x445566,
            flags: Style.boldMask | Style.italicMask | Style.strikethroughMask
        )
        XCTAssertTrue(combined.isBold)
        XCTAssertTrue(combined.isItalic)
        XCTAssertTrue(combined.isStrikethrough)
    }

    func testAnalyzerConfigTabSizeTruncationAndUnmatchedBrackets() throws {
        let engine = try Engine()
        defer { engine.close() }
        try registerStyleNames(engine)
        try engine.compileFile(try syntaxFileURL("swift.json").path)

        let doc = try Document(uri: "Edge.swift", text: "\t    let x = ((1)\n" + String(repeating: "a", count: 80))
        defer { doc.close() }

        let config = AnalyzerConfig(tabSize: 8, maxLineBytes: 32)
        let analyzer = try XCTUnwrap(engine.createDocumentAnalyzer(document: doc, config: config))
        defer { analyzer.close() }

        let highlight = try analyzer.analyze()
        XCTAssertEqual(highlight.lines.count, 2)
        XCTAssertFalse(highlight.lines[0].isTruncated)
        XCTAssertTrue(highlight.lines[1].isTruncated)

        let guides = try analyzer.analyzeIndentGuides()
        XCTAssertEqual(guides.lineStates.count, 2)
        // Tab width 8 + 4 spaces = 12 leading visual cols -> 12 / 8 == 1 indent level.
        XCTAssertEqual(guides.lineStates[0].indentLevel, 1)

        let brackets = try analyzer.analyzeBracketPairs()
        let line0Brackets = brackets.lines[0].tokens
        XCTAssertEqual(line0Brackets.count, 3)
        XCTAssertEqual(line0Brackets[0].state, .unmatched)
        XCTAssertNil(line0Brackets[0].partnerRange)
        XCTAssertEqual(line0Brackets[1].state, .matched)
        XCTAssertEqual(line0Brackets[1].partnerRange, line0Brackets[2].range)
    }

    func testErrorHandlingAndUnmatchedRoutes() throws {
        let engine = try Engine()
        defer { engine.close() }

        XCTAssertThrowsError(try engine.compileJson("{ invalid json")) { error in
            guard let compileError = error as? SyntaxCompileError else {
                return XCTFail("Expected SyntaxCompileError, got \(error)")
            }
            XCTAssertEqual(compileError.code, SyntaxCompileError.jsonInvalid)
            XCTAssertEqual(compileError.errorCode, .jsonInvalid)
            XCTAssertFalse(compileError.message.isEmpty)
        }

        XCTAssertThrowsError(try engine.compileFile("/nonexistent/path/missing.json")) { error in
            guard let compileError = error as? SyntaxCompileError else {
                return XCTFail("Expected SyntaxCompileError, got \(error)")
            }
            XCTAssertEqual(compileError.code, SyntaxCompileError.fileNotExists)
        }

        XCTAssertThrowsError(try engine.highlightText(syntaxOrFile: "missing.unknown", text: "abc")) { error in
            XCTAssertEqual(error as? SweetLineError, .syntaxNotFound("missing.unknown"))
        }

        XCTAssertThrowsError(try engine.getPalette(syntaxName: "missing")) { error in
            XCTAssertEqual(error as? SweetLineError, .syntaxNotFound("missing"))
        }

        let source = ArrayLineSource(["hello"])
        XCTAssertNil(try engine.createAnalyzer(fileName: "missing.unknown", source: source))
        XCTAssertNil(try engine.createAnalyzer(syntaxName: "missing", source: source))

        let document = try Document(uri: "missing.unknown", text: "hello")
        defer { document.close() }
        XCTAssertNil(try engine.createDocumentAnalyzer(document: document))

        engine.close()
        XCTAssertThrowsError(try engine.registerStyle("keyword", id: 1)) { error in
            XCTAssertEqual(error as? SweetLineError, .closedObject("Engine"))
        }
    }

    private func syntaxFileURL(_ name: String) throws -> URL {
        try repoRoot().appendingPathComponent("syntaxes/\(name)")
    }

    private func repoRoot() throws -> URL {
        var url = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        while url.path != "/" {
            let candidate = url.appendingPathComponent("syntaxes/swift.json")
            if FileManager.default.isReadableFile(atPath: candidate.path) {
                return url
            }
            url.deleteLastPathComponent()
        }
        throw NSError(
            domain: "SweetLineTests",
            code: 1,
            userInfo: [NSLocalizedDescriptionKey: "Unable to find repository root containing syntaxes/swift.json."]
        )
    }

    private func registerStyleNames(_ engine: Engine) throws {
        try engine.registerStyle("keyword", id: 1)
        try engine.registerStyle("string", id: 2)
        try engine.registerStyle("number", id: 3)
        try engine.registerStyle("comment", id: 4)
        try engine.registerStyle("class", id: 5)
        try engine.registerStyle("method", id: 6)
        try engine.registerStyle("variable", id: 7)
        try engine.registerStyle("punctuation", id: 8)
        try engine.registerStyle("annotation", id: 9)
        try engine.registerStyle("preprocessor", id: 10)
        try engine.registerStyle("macro", id: 11)
        try engine.registerStyle("lifetime", id: 12)
        try engine.registerStyle("selector", id: 13)
        try engine.registerStyle("builtin", id: 14)
        try engine.registerStyle("url", id: 15)
        try engine.registerStyle("property", id: 16)
    }
}
