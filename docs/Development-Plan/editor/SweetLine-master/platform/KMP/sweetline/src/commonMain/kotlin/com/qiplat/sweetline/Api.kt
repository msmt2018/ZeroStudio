package com.qiplat.sweetline

/**
 * Cooperative cancellation token backed by a native atomic/volatile flag.
 * Pass a [CancelToken] inside a [Budget] to interrupt long-running incremental analysis from another thread.
 */
expect class CancelToken() : AutoCloseable {
    /**
     * Signals cancellation to any ongoing native analysis observing this token.
     */
    fun cancel()

    /**
     * Resets the cancellation flag so this token can be reused.
     */
    fun reset()

    /**
     * Returns `true` if [cancel] has been called since creation or the last [reset].
     */
    fun isCancelled(): Boolean

    /**
     * Releases the underlying native flag memory. Safe to call more than once.
     */
    override fun close()
}

/**
 * Built-in chunked document storing lines in native blocks with range patching and preserved line endings.
 */
expect class Document(uri: String, content: String = "") : AutoCloseable {
    /**
     * Document URI or file name used for syntax routing.
     */
    val uri: String

    /**
     * Current total number of lines in this document.
     */
    val lineCount: Int

    /**
     * Replaces the entire document text.
     */
    fun setText(text: String)

    /**
     * Reconstructs and returns the complete document text including preserved line endings.
     */
    fun getText(): String

    /**
     * Returns the text of zero-based [line] excluding trailing line endings, or an empty string if out of range.
     */
    fun lineText(line: Int): String

    /**
     * Replaces the half-open text range `[range.start, range.end)` and returns the resulting [LineEdit].
     */
    fun patch(range: TextRange, newText: String, columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): LineEdit

    /**
     * Releases the native document handle. Safe to call more than once.
     */
    override fun close()
}

/**
 * SweetLine grammar engine responsible for style registration, macro configuration,
 * syntax compilation, stateless one-shot analysis, and incremental analyzer creation.
 */
expect class Engine() : AutoCloseable {
    /**
     * Defines a compile-time macro evaluated by `#ifdef` directives in `importSyntax` rules.
     */
    fun defineMacro(name: String)

    /**
     * Removes a previously defined compile-time macro.
     */
    fun undefineMacro(name: String)

    /**
     * Registers a style name-to-ID mapping in the engine's shared style table.
     */
    fun registerStyle(name: String, styleId: Int)

    /**
     * Looks up the style name registered for [styleId], or returns `null` if unavailable.
     */
    fun styleName(styleId: Int): String?

    /**
     * Compiles and registers a syntax definition from JSON text.
     */
    @Throws(SyntaxCompileError::class)
    fun compileJson(json: String, inlineStyle: Boolean = false)

    /**
     * Compiles and registers a syntax definition from a JSON file on disk.
     */
    @Throws(SyntaxCompileError::class)
    fun compileFile(path: String, inlineStyle: Boolean = false)

    /**
     * Returns the static [StylePalette] of a compiled syntax, or `null` if [syntaxName] is not registered.
     */
    fun getPalette(syntaxName: String): StylePalette?

    /**
     * Highlights raw text in a single stateless call.
     */
    fun highlightText(syntaxOrFile: String, text: String, columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult

    /**
     * Analyzes a single line starting from [startState].
     */
    fun analyzeLine(
        syntaxOrFile: String,
        lineText: String,
        startState: Int = 0,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
    ): LineAnalyzeResult

    /**
     * Computes indent guides for raw text in a single stateless call.
     */
    fun analyzeIndentGuides(syntaxOrFile: String, text: String, tabSize: Int = 4): IndentGuideResult

    /**
     * Computes bracket pairs for raw text in a single stateless call.
     */
    fun analyzeBracketPairs(syntaxOrFile: String, text: String, columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): BracketResult

    /**
     * Creates an incremental [Analyzer] routed by [fileName] and bound to an external [LineSource].
     */
    fun createAnalyzer(fileName: String, source: LineSource, config: AnalyzerConfig = AnalyzerConfig.DEFAULT): Analyzer?

    /**
     * Creates an incremental [Analyzer] bound to an explicit compiled [syntaxName] and external [LineSource].
     */
    fun createAnalyzerBySyntax(syntaxName: String, source: LineSource, config: AnalyzerConfig = AnalyzerConfig.DEFAULT): Analyzer?

    /**
     * Creates a [DocumentAnalyzer] facade bound directly to a built-in [Document].
     * When [syntaxOrFile] is `null`, syntax routing uses `document.uri`.
     */
    fun createDocumentAnalyzer(
        document: Document,
        syntaxOrFile: String? = null,
        config: AnalyzerConfig = AnalyzerConfig.DEFAULT,
    ): DocumentAnalyzer?

    /**
     * Releases the native engine handle. Existing analyzers retain shared ownership of their compiled syntaxes.
     */
    override fun close()
}

/**
 * Core incremental document analyzer backed by compact lexical state caching and a structural Dyck B-Tree.
 */
expect class Analyzer : AutoCloseable {
    /**
     * Exclusive line index through which exact lexical states are valid.
     */
    val highlightFrontier: Int

    /**
     * Exclusive line index through which the structural Dyck B-Tree is valid.
     */
    val structureFrontier: Int

    /**
     * Notifies the analyzer of a single line edit after host buffer mutation.
     * Pass `null` for [localBudget] to use the native default local convergence budget (`{16, 0, 150}`).
     */
    fun applyEdit(edit: LineEdit, localBudget: Budget? = null): EditResult

    /**
     * Notifies the analyzer of a batch of line edits after host buffer mutation.
     * Pass `null` for [localBudget] to use the native default local convergence budget (`{16, 0, 150}`).
     */
    fun applyEdits(edits: List<LineEdit>, localBudget: Budget? = null): EditResult

    /**
     * Incrementally advances the exact lexical state frontier through [targetLine] (inclusive).
     */
    fun advanceHighlight(targetLine: Int, budget: Budget? = null): AdvanceResult

    /**
     * Incrementally advances the structural Dyck B-Tree through [targetLine] (inclusive).
     */
    fun advanceStructure(targetLine: Int, budget: Budget? = null): AdvanceResult

    /**
     * Queries highlight tokens for `[startLine, startLine + lineCount)`.
     */
    fun queryHighlight(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
        mode: HighlightMode = HighlightMode.APPROXIMATE,
        budget: Budget? = null,
    ): HighlightResult

    /**
     * Queries indent guides for `[startLine, startLine + lineCount)`.
     */
    fun queryIndentGuides(startLine: Int, lineCount: Int, budget: Budget? = null): IndentGuideResult

    /**
     * Queries bracket pairs for `[startLine, startLine + lineCount)`.
     */
    fun queryBracketPairs(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
        budget: Budget? = null,
    ): BracketResult

    /**
     * Finds the matching partner for the bracket at `(line, column)` in O(log N), or returns `null` if unmatched.
     */
    fun findMatchingBracket(
        line: Int,
        column: Int,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
        budget: Budget? = null,
    ): BracketMatch?

    /**
     * Releases the native analyzer handle. Has no effect on borrowed views returned by [DocumentAnalyzer.core].
     */
    override fun close()
}

/**
 * Synchronous high-level facade combining a built-in [Document] with an incremental [Analyzer].
 * Column-based operations default to [ColumnUnit.UTF16_CODE_UNITS] to match Kotlin [String] indices.
 */
expect class DocumentAnalyzer : AutoCloseable {
    /**
     * Underlying [Document] managed by this analyzer.
     */
    val document: Document

    /**
     * Borrowed view of the underlying incremental [Analyzer].
     */
    val core: Analyzer

    /**
     * Highlights the entire document synchronously.
     */
    fun analyze(columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult

    /**
     * Highlights a specific line range.
     */
    fun analyzeRange(
        range: LineRange,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
        mode: HighlightMode = HighlightMode.EXACT,
    ): HighlightResult

    /**
     * Patches the underlying document and returns the updated full-document highlight.
     */
    fun patchAndAnalyze(
        range: TextRange,
        newText: String,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
    ): HighlightResult

    /**
     * Patches the underlying document and returns the updated highlight for [visibleRange].
     */
    fun patchAndAnalyzeRange(
        range: TextRange,
        newText: String,
        visibleRange: LineRange,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
    ): HighlightResult

    /**
     * Computes indent guides for the entire document.
     */
    fun analyzeIndentGuides(): IndentGuideResult

    /**
     * Computes indent guides for a specific line range.
     */
    fun analyzeIndentGuides(range: LineRange): IndentGuideResult

    /**
     * Computes bracket pairs for the entire document.
     */
    fun analyzeBracketPairs(columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): BracketResult

    /**
     * Computes bracket pairs for a specific line range.
     */
    fun analyzeBracketPairs(
        range: LineRange,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
        budget: Budget? = null,
    ): BracketResult

    /**
     * Finds the matching partner bracket at `(line, column)`, or returns `null` if unmatched.
     */
    fun findMatchingBracket(
        line: Int,
        column: Int,
        columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
    ): BracketMatch?

    /**
     * Releases the underlying analyzer handle without closing [document].
     */
    override fun close()
}
