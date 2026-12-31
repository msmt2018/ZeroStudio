package com.qiplat.sweetline

private object AndroidSweetLineLibrary {
    init {
        System.loadLibrary("sweetline")
    }

    fun load() = Unit
}

actual class CancelToken actual constructor() : AutoCloseable {
    @Volatile
    internal var nativeHandle: Long = 0L
        private set

    init {
        AndroidSweetLineLibrary.load()
        nativeHandle = nativeCreate()
    }

    actual fun cancel() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeCancel(handle)
        }
    }

    actual fun reset() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeReset(handle)
        }
    }

    actual fun isCancelled(): Boolean {
        val handle = nativeHandle
        return handle != 0L && nativeIsCancelled(handle)
    }

    @Synchronized
    actual override fun close() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeHandle = 0L
            nativeDestroy(handle)
        }
    }

    companion object {
        @JvmStatic private external fun nativeCreate(): Long
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeCancel(handle: Long)
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeIsCancelled(handle: Long): Boolean
    }
}

actual class Document actual constructor(uri: String, content: String) : AutoCloseable {
    @Volatile
    internal var nativeHandle: Long = 0L
        private set

    init {
        AndroidSweetLineLibrary.load()
        nativeHandle = nativeCreate(uri, content)
    }

    actual val uri: String
        get() {
            val handle = nativeHandle
            return if (handle != 0L) nativeGetUri(handle) else ""
        }

    actual val lineCount: Int
        get() {
            val handle = nativeHandle
            return if (handle != 0L) nativeLineCount(handle) else 0
        }

    actual fun setText(text: String) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeSetText(handle, text)
        }
    }

    actual fun getText(): String {
        val handle = nativeHandle
        return if (handle != 0L) nativeGetText(handle) else ""
    }

    actual fun lineText(line: Int): String {
        val handle = nativeHandle
        if (handle == 0L || line < 0) {
            return ""
        }
        return nativeLineText(handle, line)
    }

    actual fun patch(range: TextRange, newText: String, columnUnit: ColumnUnit): LineEdit {
        val handle = nativeHandle
        if (handle == 0L) {
            return LineEdit(0, 0, 0)
        }
        val raw = nativePatch(
            handle,
            range.start.line,
            range.start.column,
            range.end.line,
            range.end.column,
            newText,
            columnUnit.value,
        )
        return NativeBufferParser.readLineEdit(raw)
    }

    @Synchronized
    actual override fun close() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeHandle = 0L
            nativeDestroy(handle)
        }
    }

    companion object {
        @JvmStatic private external fun nativeCreate(uri: String, content: String): Long
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeGetUri(handle: Long): String
        @JvmStatic private external fun nativeLineCount(handle: Long): Int
        @JvmStatic private external fun nativeSetText(handle: Long, text: String)
        @JvmStatic private external fun nativeGetText(handle: Long): String
        @JvmStatic private external fun nativeLineText(handle: Long, line: Int): String
        @JvmStatic private external fun nativePatch(
            handle: Long,
            startLine: Int,
            startCol: Int,
            endLine: Int,
            endCol: Int,
            newText: String,
            columnUnit: Int,
        ): IntArray?
    }
}

actual class Engine actual constructor() : AutoCloseable {
    @Volatile
    private var nativeHandle: Long = 0L

    init {
        AndroidSweetLineLibrary.load()
        nativeHandle = nativeCreate()
    }

    actual fun defineMacro(name: String) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeDefineMacro(handle, name)
        }
    }

    actual fun undefineMacro(name: String) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeUndefineMacro(handle, name)
        }
    }

    actual fun registerStyle(name: String, styleId: Int) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeRegisterStyle(handle, name, styleId)
        }
    }

    actual fun styleName(styleId: Int): String? {
        val handle = nativeHandle
        return if (handle != 0L) nativeStyleName(handle, styleId) else null
    }

    @Throws(SyntaxCompileError::class)
    actual fun compileJson(json: String, inlineStyle: Boolean) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeCompileJson(handle, json, inlineStyle)
        }
    }

    @Throws(SyntaxCompileError::class)
    actual fun compileFile(path: String, inlineStyle: Boolean) {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeCompileFile(handle, path, inlineStyle)
        }
    }

    actual fun getPalette(syntaxName: String): StylePalette? {
        val handle = nativeHandle
        if (handle == 0L) {
            return null
        }
        return NativeBufferParser.readStylePalette(nativeGetPalette(handle, syntaxName))
    }

    actual fun highlightText(syntaxOrFile: String, text: String, columnUnit: ColumnUnit): HighlightResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return HighlightResult.empty(columnUnit)
        }
        val cfg = AnalyzerConfig.DEFAULT
        val raw = nativeHighlightText(
            handle,
            syntaxOrFile,
            text,
            columnUnit.value,
            cfg.tabSize,
            cfg.maxLineBytes,
            cfg.regexRetryLimit,
            cfg.approximateLookback,
            cfg.enableIndentGuides,
            cfg.enableBracketPairs,
        )
        return NativeBufferParser.readHighlightResult(raw, columnUnit)
    }

    actual fun analyzeLine(
        syntaxOrFile: String,
        lineText: String,
        startState: Int,
        columnUnit: ColumnUnit,
    ): LineAnalyzeResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return LineAnalyzeResult.empty()
        }
        val cfg = AnalyzerConfig.DEFAULT
        val raw = nativeAnalyzeLine(
            handle,
            syntaxOrFile,
            lineText,
            startState,
            columnUnit.value,
            cfg.tabSize,
            cfg.maxLineBytes,
            cfg.regexRetryLimit,
            cfg.approximateLookback,
            cfg.enableIndentGuides,
            cfg.enableBracketPairs,
        )
        return NativeBufferParser.readLineAnalyzeResult(raw)
    }

    actual fun analyzeIndentGuides(syntaxOrFile: String, text: String, tabSize: Int): IndentGuideResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return IndentGuideResult.empty()
        }
        val cfg = AnalyzerConfig.DEFAULT
        val raw = nativeAnalyzeIndentGuides(
            handle,
            syntaxOrFile,
            text,
            tabSize,
            cfg.maxLineBytes,
            cfg.regexRetryLimit,
            cfg.approximateLookback,
            cfg.enableIndentGuides,
            cfg.enableBracketPairs,
        )
        return NativeBufferParser.readIndentGuideResult(raw)
    }

    actual fun analyzeBracketPairs(syntaxOrFile: String, text: String, columnUnit: ColumnUnit): BracketResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return BracketResult.empty()
        }
        val cfg = AnalyzerConfig.DEFAULT
        val raw = nativeAnalyzeBracketPairs(
            handle,
            syntaxOrFile,
            text,
            columnUnit.value,
            cfg.tabSize,
            cfg.maxLineBytes,
            cfg.regexRetryLimit,
            cfg.approximateLookback,
            cfg.enableIndentGuides,
            cfg.enableBracketPairs,
        )
        return NativeBufferParser.readBracketResult(raw)
    }

    actual fun createAnalyzer(fileName: String, source: LineSource, config: AnalyzerConfig): Analyzer? {
        val handle = nativeHandle
        if (handle == 0L) {
            return null
        }
        val analyzerHandle = nativeCreateAnalyzerByFileName(
            handle,
            fileName,
            source,
            config.tabSize,
            config.maxLineBytes,
            config.regexRetryLimit,
            config.approximateLookback,
            config.enableIndentGuides,
            config.enableBracketPairs,
        )
        return if (analyzerHandle != 0L) Analyzer(analyzerHandle, ownsHandle = true) else null
    }

    actual fun createAnalyzerBySyntax(syntaxName: String, source: LineSource, config: AnalyzerConfig): Analyzer? {
        val handle = nativeHandle
        if (handle == 0L) {
            return null
        }
        val analyzerHandle = nativeCreateAnalyzerBySyntax(
            handle,
            syntaxName,
            source,
            config.tabSize,
            config.maxLineBytes,
            config.regexRetryLimit,
            config.approximateLookback,
            config.enableIndentGuides,
            config.enableBracketPairs,
        )
        return if (analyzerHandle != 0L) Analyzer(analyzerHandle, ownsHandle = true) else null
    }

    actual fun createDocumentAnalyzer(
        document: Document,
        syntaxOrFile: String?,
        config: AnalyzerConfig,
    ): DocumentAnalyzer? {
        val handle = nativeHandle
        val docHandle = document.nativeHandle
        if (handle == 0L || docHandle == 0L) {
            return null
        }
        val analyzerHandle = nativeCreateDocumentAnalyzer(
            handle,
            docHandle,
            syntaxOrFile ?: "",
            config.tabSize,
            config.maxLineBytes,
            config.regexRetryLimit,
            config.approximateLookback,
            config.enableIndentGuides,
            config.enableBracketPairs,
        )
        return if (analyzerHandle != 0L) DocumentAnalyzer(analyzerHandle, document) else null
    }

    @Synchronized
    actual override fun close() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeHandle = 0L
            nativeDestroy(handle)
        }
    }

    companion object {
        @JvmStatic private external fun nativeCreate(): Long
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeDefineMacro(handle: Long, name: String)
        @JvmStatic private external fun nativeUndefineMacro(handle: Long, name: String)
        @JvmStatic private external fun nativeIsMacroDefined(handle: Long, name: String): Boolean
        @JvmStatic private external fun nativeRegisterStyle(handle: Long, name: String, styleId: Int)
        @JvmStatic private external fun nativeStyleName(handle: Long, styleId: Int): String?
        @JvmStatic private external fun nativeCompileJson(handle: Long, json: String, inlineStyle: Boolean): String?
        @JvmStatic private external fun nativeCompileFile(handle: Long, path: String, inlineStyle: Boolean): String?
        @JvmStatic private external fun nativeGetPalette(handle: Long, syntaxName: String): IntArray?
        @JvmStatic private external fun nativeGetPaletteNames(handle: Long, syntaxName: String): Array<String>?
        @JvmStatic private external fun nativeHighlightText(
            handle: Long,
            syntaxOrFile: String,
            text: String,
            columnUnit: Int,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): IntArray?
        @JvmStatic private external fun nativeAnalyzeLine(
            handle: Long,
            syntaxOrFile: String,
            lineText: String,
            startState: Int,
            columnUnit: Int,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): IntArray?
        @JvmStatic private external fun nativeAnalyzeIndentGuides(
            handle: Long,
            syntaxOrFile: String,
            text: String,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): IntArray?
        @JvmStatic private external fun nativeAnalyzeBracketPairs(
            handle: Long,
            syntaxOrFile: String,
            text: String,
            columnUnit: Int,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): IntArray?
        @JvmStatic private external fun nativeCreateAnalyzerByFileName(
            handle: Long,
            fileName: String,
            source: LineSource,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): Long
        @JvmStatic private external fun nativeCreateAnalyzerBySyntax(
            handle: Long,
            syntaxName: String,
            source: LineSource,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): Long
        @JvmStatic private external fun nativeCreateDocumentAnalyzer(
            handle: Long,
            docHandle: Long,
            syntaxOrFile: String?,
            tabSize: Int,
            maxLineBytes: Int,
            regexRetryLimit: Long,
            approxLookback: Int,
            enableIndent: Boolean,
            enableBracket: Boolean,
        ): Long
    }
}

actual class Analyzer internal constructor(
    @Volatile private var nativeHandle: Long,
    private val ownsHandle: Boolean,
) : AutoCloseable {
    actual val highlightFrontier: Int
        get() {
            val handle = nativeHandle
            return if (handle != 0L) nativeHighlightFrontier(handle) else 0
        }

    actual val structureFrontier: Int
        get() {
            val handle = nativeHandle
            return if (handle != 0L) nativeStructureFrontier(handle) else 0
        }

    actual fun applyEdit(edit: LineEdit, localBudget: Budget?): EditResult {
        return applyEdits(listOf(edit), localBudget)
    }

    actual fun applyEdits(edits: List<LineEdit>, localBudget: Budget?): EditResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return EditResult()
        }
        val b = localBudget ?: Budget.DEFAULT_LOCAL
        val raw = nativeApplyEdits(
            handle,
            NativeBufferParser.packLineEdits(edits),
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readEditResult(raw)
    }

    actual fun advanceHighlight(targetLine: Int, budget: Budget?): AdvanceResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return AdvanceResult()
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeAdvanceHighlight(
            handle,
            targetLine,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readAdvanceResult(raw)
    }

    actual fun advanceStructure(targetLine: Int, budget: Budget?): AdvanceResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return AdvanceResult()
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeAdvanceStructure(
            handle,
            targetLine,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readAdvanceResult(raw)
    }

    actual fun queryHighlight(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit,
        mode: HighlightMode,
        budget: Budget?,
    ): HighlightResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return HighlightResult.empty(columnUnit)
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeQueryHighlight(
            handle,
            startLine,
            lineCount,
            columnUnit.value,
            mode.value,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readHighlightResult(raw, columnUnit)
    }

    actual fun queryIndentGuides(startLine: Int, lineCount: Int, budget: Budget?): IndentGuideResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return IndentGuideResult.empty()
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeQueryIndentGuides(
            handle,
            startLine,
            lineCount,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readIndentGuideResult(raw)
    }

    actual fun queryBracketPairs(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit,
        budget: Budget?,
    ): BracketResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return BracketResult.empty()
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeQueryBracketPairs(
            handle,
            startLine,
            lineCount,
            columnUnit.value,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readBracketResult(raw)
    }

    actual fun findMatchingBracket(
        line: Int,
        column: Int,
        columnUnit: ColumnUnit,
        budget: Budget?,
    ): BracketMatch? {
        val handle = nativeHandle
        if (handle == 0L || line < 0 || column < 0) {
            return null
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeFindMatchingBracket(
            handle,
            line,
            column,
            columnUnit.value,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readBracketMatch(raw)
    }

    @Synchronized
    internal fun destroyInternal() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeHandle = 0L
            nativeDestroy(handle)
        }
    }

    @Synchronized
    actual override fun close() {
        if (!ownsHandle) {
            return
        }
        destroyInternal()
    }

    companion object {
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeApplyEdits(
            handle: Long,
            edits: IntArray,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeAdvanceHighlight(
            handle: Long,
            targetLine: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeAdvanceStructure(
            handle: Long,
            targetLine: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeQueryHighlight(
            handle: Long,
            startLine: Int,
            lineCount: Int,
            columnUnit: Int,
            mode: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeQueryIndentGuides(
            handle: Long,
            startLine: Int,
            lineCount: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeQueryBracketPairs(
            handle: Long,
            startLine: Int,
            lineCount: Int,
            columnUnit: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeFindMatchingBracket(
            handle: Long,
            line: Int,
            col: Int,
            columnUnit: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeHighlightFrontier(handle: Long): Int
        @JvmStatic private external fun nativeStructureFrontier(handle: Long): Int
        @JvmStatic private external fun nativeGetPalette(handle: Long): IntArray?
        @JvmStatic private external fun nativeGetPaletteNames(handle: Long): Array<String>?
    }
}

actual class DocumentAnalyzer internal constructor(
    @Volatile private var nativeHandle: Long,
    actual val document: Document,
) : AutoCloseable {
    actual val core: Analyzer = Analyzer(nativeGetCoreAnalyzer(nativeHandle), ownsHandle = false)

    actual fun analyze(columnUnit: ColumnUnit): HighlightResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return HighlightResult.empty(columnUnit)
        }
        return NativeBufferParser.readHighlightResult(nativeAnalyze(handle, columnUnit.value), columnUnit)
    }

    actual fun analyzeRange(range: LineRange, columnUnit: ColumnUnit, mode: HighlightMode): HighlightResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return HighlightResult.empty(columnUnit)
        }
        val raw = nativeAnalyzeRange(handle, range.startLine, range.lineCount, columnUnit.value, mode.value)
        return NativeBufferParser.readHighlightResult(raw, columnUnit)
    }

    actual fun patchAndAnalyze(range: TextRange, newText: String, columnUnit: ColumnUnit): HighlightResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return HighlightResult.empty(columnUnit)
        }
        val raw = nativePatchAndAnalyze(
            handle,
            range.start.line,
            range.start.column,
            range.end.line,
            range.end.column,
            newText,
            columnUnit.value,
        )
        return NativeBufferParser.readHighlightResult(raw, columnUnit)
    }

    actual fun patchAndAnalyzeRange(
        range: TextRange,
        newText: String,
        visibleRange: LineRange,
        columnUnit: ColumnUnit,
    ): HighlightResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return HighlightResult.empty(columnUnit)
        }
        val raw = nativePatchAndAnalyzeRange(
            handle,
            range.start.line,
            range.start.column,
            range.end.line,
            range.end.column,
            newText,
            visibleRange.startLine,
            visibleRange.lineCount,
            columnUnit.value,
        )
        return NativeBufferParser.readHighlightResult(raw, columnUnit)
    }

    actual fun analyzeIndentGuides(): IndentGuideResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return IndentGuideResult.empty()
        }
        return NativeBufferParser.readIndentGuideResult(nativeAnalyzeIndentGuides(handle))
    }

    actual fun analyzeIndentGuides(range: LineRange): IndentGuideResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return IndentGuideResult.empty()
        }
        return NativeBufferParser.readIndentGuideResult(
            nativeAnalyzeIndentGuidesRange(handle, range.startLine, range.lineCount),
        )
    }

    actual fun analyzeBracketPairs(columnUnit: ColumnUnit): BracketResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return BracketResult.empty()
        }
        return NativeBufferParser.readBracketResult(nativeAnalyzeBracketPairs(handle, columnUnit.value))
    }

    actual fun analyzeBracketPairs(range: LineRange, columnUnit: ColumnUnit, budget: Budget?): BracketResult {
        val handle = nativeHandle
        if (handle == 0L) {
            return BracketResult.empty()
        }
        val b = budget ?: Budget.UNLIMITED
        val raw = nativeAnalyzeBracketPairsRange(
            handle,
            range.startLine,
            range.lineCount,
            columnUnit.value,
            b.maxLines,
            b.maxBytes,
            b.maxMicroseconds,
            b.cancelToken?.nativeHandle ?: 0L,
        )
        return NativeBufferParser.readBracketResult(raw)
    }

    actual fun findMatchingBracket(line: Int, column: Int, columnUnit: ColumnUnit): BracketMatch? {
        val handle = nativeHandle
        if (handle == 0L || line < 0 || column < 0) {
            return null
        }
        return NativeBufferParser.readBracketMatch(nativeFindMatchingBracket(handle, line, column, columnUnit.value))
    }

    @Synchronized
    actual override fun close() {
        core.destroyInternal()
        val handle = nativeHandle
        if (handle != 0L) {
            nativeHandle = 0L
            nativeDestroy(handle)
        }
    }

    companion object {
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeAnalyze(handle: Long, columnUnit: Int): IntArray?
        @JvmStatic private external fun nativeAnalyzeRange(
            handle: Long,
            startLine: Int,
            lineCount: Int,
            columnUnit: Int,
            mode: Int,
        ): IntArray?
        @JvmStatic private external fun nativePatchAndAnalyze(
            handle: Long,
            startLine: Int,
            startCol: Int,
            endLine: Int,
            endCol: Int,
            newText: String,
            columnUnit: Int,
        ): IntArray?
        @JvmStatic private external fun nativePatchAndAnalyzeRange(
            handle: Long,
            startLine: Int,
            startCol: Int,
            endLine: Int,
            endCol: Int,
            newText: String,
            visStart: Int,
            visCount: Int,
            columnUnit: Int,
        ): IntArray?
        @JvmStatic private external fun nativeAnalyzeIndentGuides(handle: Long): IntArray?
        @JvmStatic private external fun nativeAnalyzeIndentGuidesRange(
            handle: Long,
            startLine: Int,
            lineCount: Int,
        ): IntArray?
        @JvmStatic private external fun nativeAnalyzeBracketPairs(handle: Long, columnUnit: Int): IntArray?
        @JvmStatic private external fun nativeAnalyzeBracketPairsRange(
            handle: Long,
            startLine: Int,
            lineCount: Int,
            columnUnit: Int,
            maxLines: Int,
            maxBytes: Int,
            maxMicros: Long,
            cancelHandle: Long,
        ): IntArray?
        @JvmStatic private external fun nativeFindMatchingBracket(
            handle: Long,
            line: Int,
            col: Int,
            columnUnit: Int,
        ): IntArray?
        @JvmStatic private external fun nativeGetDocument(handle: Long): Long
        @JvmStatic private external fun nativeGetCoreAnalyzer(handle: Long): Long
        @JvmStatic private external fun nativeGetPalette(handle: Long): IntArray?
        @JvmStatic private external fun nativeGetPaletteNames(handle: Long): Array<String>?
    }
}
