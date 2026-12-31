/// Synchronous high-level facade combining an in-memory `Document` with an incremental `Analyzer`.
public final class DocumentAnalyzer {
    /// Underlying in-memory document.
    public let document: Document
    /// Underlying incremental analyzer.
    public let core: Analyzer
    private var closed = false

    internal init(document: Document, core: Analyzer) {
        self.document = document
        self.core = core
    }

    deinit {
        close()
    }

    /// Highlights the entire document synchronously.
    public func analyze(columnUnit: ColumnUnit = .utf16CodeUnits) throws -> HighlightResult {
        try ensureOpen()
        return try core.queryHighlight(
            startLine: 0,
            lineCount: document.lineCount,
            columnUnit: columnUnit,
            mode: .exact,
            budget: .unlimited
        )
    }

    /// Highlights a specific line range of the document.
    public func analyzeRange(
        _ range: LineRange,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        mode: HighlightMode = .exact
    ) throws -> HighlightResult {
        try ensureOpen()
        return try core.queryHighlight(
            startLine: range.startLine,
            lineCount: range.lineCount,
            columnUnit: columnUnit,
            mode: mode,
            budget: .unlimited
        )
    }

    /// Patches the underlying document and returns the updated full-document highlight.
    public func patchAndAnalyze(
        range: TextRange,
        newText: String,
        columnUnit: ColumnUnit = .utf16CodeUnits
    ) throws -> HighlightResult {
        try ensureOpen()
        let edit = try document.patch(range: range, newText: newText, columnUnit: columnUnit)
        try core.applyEdit(edit, localBudget: Budget())
        return try analyze(columnUnit: columnUnit)
    }

    /// Patches the underlying document and returns the updated highlight for `visibleRange`.
    public func patchAndAnalyzeRange(
        range: TextRange,
        newText: String,
        visibleRange: LineRange,
        columnUnit: ColumnUnit = .utf16CodeUnits
    ) throws -> HighlightResult {
        try ensureOpen()
        let edit = try document.patch(range: range, newText: newText, columnUnit: columnUnit)
        try core.applyEdit(edit, localBudget: Budget())
        return try analyzeRange(visibleRange, columnUnit: columnUnit, mode: .exact)
    }

    /// Computes indent guides for the entire document.
    public func analyzeIndentGuides() throws -> IndentGuideResult {
        try ensureOpen()
        return try core.queryIndentGuides(startLine: 0, lineCount: document.lineCount)
    }

    /// Computes indent guides for a specific line range.
    public func analyzeIndentGuides(_ range: LineRange) throws -> IndentGuideResult {
        try ensureOpen()
        return try core.queryIndentGuides(startLine: range.startLine, lineCount: range.lineCount)
    }

    /// Computes bracket pairs for the entire document.
    public func analyzeBracketPairs(columnUnit: ColumnUnit = .utf16CodeUnits) throws -> BracketResult {
        try ensureOpen()
        return try core.queryBracketPairs(startLine: 0, lineCount: document.lineCount, columnUnit: columnUnit)
    }

    /// Computes bracket pairs for a specific line range.
    public func analyzeBracketPairs(
        _ range: LineRange,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        budget: Budget = .unlimited
    ) throws -> BracketResult {
        try ensureOpen()
        return try core.queryBracketPairs(
            startLine: range.startLine,
            lineCount: range.lineCount,
            columnUnit: columnUnit,
            budget: budget
        )
    }

    /// Finds the matching partner bracket at `(line, column)`, or returns `nil` if unmatched.
    public func findMatchingBracket(
        line: UInt32,
        column: UInt32,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        budget: Budget = .unlimited
    ) throws -> BracketMatch? {
        try ensureOpen()
        return try core.findMatchingBracket(line: line, column: column, columnUnit: columnUnit, budget: budget)
    }

    /// Closes the underlying `Analyzer`. Does not close the caller-owned `Document`.
    public func close() {
        guard !closed else { return }
        closed = true
        core.close()
    }

    private func ensureOpen() throws {
        if closed {
            throw SweetLineError.closedObject("DocumentAnalyzer")
        }
        _ = try document.nativeHandle()
    }
}
