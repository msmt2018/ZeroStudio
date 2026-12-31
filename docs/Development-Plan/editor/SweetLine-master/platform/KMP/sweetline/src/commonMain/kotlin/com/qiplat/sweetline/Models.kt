package com.qiplat.sweetline

/**
 * Column coordinate encoding for emitted tokens, document patches, and bracket queries.
 */
enum class ColumnUnit(val value: Int) {
    UTF8_BYTES(0),
    UTF8_CODEPOINTS(1),
    UTF16_CODE_UNITS(2);

    companion object {
        fun fromValue(value: Int): ColumnUnit = when (value) {
            1 -> UTF8_CODEPOINTS
            2 -> UTF16_CODE_UNITS
            else -> UTF8_BYTES
        }
    }
}

/**
 * Completion status of budgeted or cancellable incremental advancement.
 */
enum class AdvanceStatus(val value: Int) {
    COMPLETE(0),
    BUDGET_EXCEEDED(1),
    CANCELLED(2);

    companion object {
        fun fromValue(value: Int): AdvanceStatus = when (value) {
            1 -> BUDGET_EXCEEDED
            2 -> CANCELLED
            else -> COMPLETE
        }
    }
}

/**
 * Highlight accuracy mode when querying ahead of the exact lexical frontier.
 */
enum class HighlightMode(val value: Int) {
    EXACT(0),
    APPROXIMATE(1);

    companion object {
        fun fromValue(value: Int): HighlightMode = when (value) {
            0 -> EXACT
            else -> APPROXIMATE
        }
    }
}

/**
 * Zero-based document position in a caller-selected [ColumnUnit].
 */
data class Position(val line: Int, val column: Int)

/**
 * Half-open text range `[start, end)`.
 */
data class TextRange(val start: Position, val end: Position) {
    constructor(startLine: Int, startColumn: Int, endLine: Int, endColumn: Int) : this(
        Position(startLine, startColumn),
        Position(endLine, endColumn),
    )
}

/**
 * Contiguous line slice descriptor `[startLine, startLine + lineCount)`.
 */
data class LineRange(val startLine: Int, val lineCount: Int)

/**
 * Line-topology edit descriptor notified to [Analyzer.applyEdit] or [Analyzer.applyEdits] after host buffer mutation.
 */
data class LineEdit(val startLine: Int, val oldEndLine: Int, val newEndLine: Int)

/**
 * Cooperative line, byte, and wall-clock time budget with an optional [CancelToken].
 * A value of `0` for any numeric limit means unlimited.
 */
data class Budget(
    val maxLines: Int = 0,
    val maxBytes: Int = 0,
    val maxMicroseconds: Long = 0L,
    val cancelToken: CancelToken? = null,
) {
    init {
        require(maxLines >= 0 && maxBytes >= 0 && maxMicroseconds >= 0L) {
            "Budget limits must be non-negative"
        }
    }

    companion object {
        val UNLIMITED: Budget = Budget()
        val DEFAULT_LOCAL: Budget = Budget(maxLines = 16, maxBytes = 0, maxMicroseconds = 150L)

        fun ofLines(maxLines: Int): Budget = Budget(maxLines = maxLines)

        fun ofMicroseconds(maxMicroseconds: Long): Budget = Budget(maxMicroseconds = maxMicroseconds)

        fun ofCancelToken(cancelToken: CancelToken): Budget = Budget(cancelToken = cancelToken)
    }
}

/**
 * Runtime configuration for [Analyzer] and [DocumentAnalyzer].
 */
data class AnalyzerConfig(
    val tabSize: Int = 4,
    val maxLineBytes: Int = 16384,
    val regexRetryLimit: Long = 100_000L,
    val approximateLookback: Int = 64,
    val enableIndentGuides: Boolean = true,
    val enableBracketPairs: Boolean = true,
) {
    companion object {
        val DEFAULT: AnalyzerConfig = AnalyzerConfig()
    }
}

/**
 * Static visual style entry (ARGB colors and font flags) embedded in an inline syntax palette.
 */
data class Style(val foreground: Int = 0, val background: Int = 0, val flags: Int = 0) {
    val isBold: Boolean get() = (flags and STYLE_BOLD) != 0
    val isItalic: Boolean get() = (flags and STYLE_ITALIC) != 0
    val isStrikethrough: Boolean get() = (flags and STYLE_STRIKETHROUGH) != 0

    companion object {
        const val STYLE_BOLD: Int = 1
        const val STYLE_ITALIC: Int = 2
        const val STYLE_STRIKETHROUGH: Int = 4
        val EMPTY: Style = Style()
    }
}

/**
 * Static inline style palette associated with a compiled syntax.
 */
data class StylePalette(val styles: List<Style> = emptyList(), val hasInlineStyles: Boolean = false) {
    /**
     * Looks up the inline [Style] for [styleId], or returns [Style.EMPTY] if unavailable.
     */
    fun style(styleId: Int): Style {
        return if (hasInlineStyles && styleId in styles.indices) styles[styleId] else Style.EMPTY
    }
}

/**
 * Compact highlight token within a single line.
 */
data class Token(val start: Int, val length: Int, val styleId: Int, val flags: Int = 0) {
    val end: Int get() = start + length
}

/**
 * Per-line slice descriptor indexing into [HighlightResult.tokens].
 */
data class LineEntry(val tokenOffset: Int, val tokenCount: Int, val endState: Int, val flags: Int = 0) {
    val isTruncated: Boolean get() = (flags and LINE_FLAG_TRUNCATED) != 0

    companion object {
        const val LINE_FLAG_TRUNCATED: Int = 1
    }
}

/**
 * Immutable flat highlight output covering a document or viewport line slice.
 */
data class HighlightResult(
    val startLine: Int = 0,
    val totalLineCount: Int = 0,
    val exactFrontierLine: Int = 0,
    val columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
    val status: AdvanceStatus = AdvanceStatus.COMPLETE,
    val isApproximate: Boolean = false,
    val lines: List<LineEntry> = emptyList(),
    val tokens: List<Token> = emptyList(),
) {
    /**
     * Total number of token spans across all lines in this result.
     */
    val spanCount: Int get() = tokens.size

    /**
     * Returns the tokens belonging to zero-based [relativeLine] within this slice.
     */
    fun tokensOfLine(relativeLine: Int): List<Token> {
        val entry = lines.getOrNull(relativeLine) ?: return emptyList()
        if (entry.tokenCount <= 0) {
            return emptyList()
        }
        val start = entry.tokenOffset
        val end = start + entry.tokenCount
        if (start < 0 || end > tokens.size) {
            return emptyList()
        }
        return tokens.subList(start, end)
    }

    companion object {
        fun empty(columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult {
            return HighlightResult(columnUnit = columnUnit)
        }
    }
}

/**
 * Single-line stateless highlight analysis result returned by [Engine.analyzeLine].
 */
data class LineAnalyzeResult(
    val tokens: List<Token> = emptyList(),
    val endState: Int = 0,
    val isTruncated: Boolean = false,
) {
    companion object {
        fun empty(): LineAnalyzeResult = LineAnalyzeResult()
    }
}

/**
 * Summary output from [Analyzer.applyEdit] and [Analyzer.applyEdits].
 */
data class EditResult(
    val converged: Boolean = true,
    val dirtyStartLine: Int = 0,
    val dirtyLineCount: Int = 0,
    val exactFrontierLine: Int = 0,
)

/**
 * Progress output from [Analyzer.advanceHighlight] and [Analyzer.advanceStructure].
 */
data class AdvanceResult(
    val status: AdvanceStatus = AdvanceStatus.COMPLETE,
    val exactFrontierLine: Int = 0,
    val processedLines: Int = 0,
    val hasStateChange: Boolean = false,
    val changedStartLine: Int = 0,
    val changedLineCount: Int = 0,
)

/**
 * Scope transition state for a single line during indent guide analysis.
 */
enum class ScopeState(val value: Int) {
    START(0),
    END(1),
    CONTENT(2);

    companion object {
        fun fromValue(value: Int): ScopeState = when (value) {
            0 -> START
            1 -> END
            else -> CONTENT
        }
    }
}

/**
 * Per-line nesting and scope metadata returned by indent guide analysis.
 */
data class LineScopeState(val nestingLevel: Int, val scopeState: ScopeState, val scopeColumn: Int, val indentLevel: Int)

/**
 * Branch transition coordinate along an [IndentGuideLine] (for example `else` or `catch`).
 */
data class BranchPoint(val line: Int, val column: Int)

/**
 * Vertical indent guide line descriptor.
 */
data class IndentGuideLine(
    val column: Int,
    val startLine: Int,
    val endLine: Int,
    val nestingLevel: Int = 0,
    val scopeRuleId: Int = 0,
    val continuesBefore: Boolean = false,
    val continuesAfter: Boolean = false,
    val branches: List<BranchPoint> = emptyList(),
)

/**
 * Indent guide analysis result covering a document or viewport line slice.
 */
data class IndentGuideResult(
    val startLine: Int = 0,
    val totalLineCount: Int = 0,
    val guideLines: List<IndentGuideLine> = emptyList(),
    val lineStates: List<LineScopeState> = emptyList(),
) {
    companion object {
        fun empty(): IndentGuideResult = IndentGuideResult()
    }
}

/**
 * Bracket delimiter direction.
 */
enum class BracketKind(val value: Int) {
    OPEN(0),
    CLOSE(1);

    companion object {
        fun fromValue(value: Int): BracketKind = when (value) {
            1 -> CLOSE
            else -> OPEN
        }
    }
}

/**
 * Bracket partner match resolution state.
 */
enum class BracketMatchState(val value: Int) {
    MATCHED(0),
    UNMATCHED(1),
    UNKNOWN(2);

    companion object {
        fun fromValue(value: Int): BracketMatchState = when (value) {
            0 -> MATCHED
            1 -> UNMATCHED
            else -> UNKNOWN
        }
    }
}

/**
 * Single resolved bracket token on a line.
 */
data class BracketToken(
    val range: TextRange,
    val depth: Int,
    val kind: BracketKind,
    val matchState: BracketMatchState,
    val partnerRange: TextRange? = null,
)

/**
 * Bracket tokens belonging to a single line.
 */
data class LineBrackets(val tokens: List<BracketToken> = emptyList())

/**
 * Bracket pair analysis result covering a document or viewport line slice.
 */
data class BracketResult(
    val startLine: Int = 0,
    val totalLineCount: Int = 0,
    val lines: List<LineBrackets> = emptyList(),
) {
    companion object {
        fun empty(): BracketResult = BracketResult()
    }
}

/**
 * Matched bracket pair coordinates returned by [Analyzer.findMatchingBracket] and [DocumentAnalyzer.findMatchingBracket].
 */
data class BracketMatch(val self: TextRange, val partner: TextRange)

/**
 * Runtime exception thrown when compiling a syntax JSON definition fails.
 */
class SyntaxCompileError(val errorCode: Int, message: String) : RuntimeException(message) {
    companion object {
        const val ERR_JSON_PROPERTY_MISSED: Int = -1
        const val ERR_JSON_PROPERTY_INVALID: Int = -2
        const val ERR_PATTERN_INVALID: Int = -3
        const val ERR_STATE_INVALID: Int = -4
        const val ERR_JSON_INVALID: Int = -5
        const val ERR_FILE_NOT_EXISTS: Int = -6
        const val ERR_FILE_INVALID: Int = -7
        const val ERR_IMPORT_SYNTAX_NOT_FOUND: Int = -8
        const val ERR_STATE_REFERENCE_NOT_FOUND: Int = -9
        const val ERR_INLINE_STYLE_REF_NOT_FOUND: Int = -10
    }
}

/**
 * External line provider implemented by host text buffers for zero-copy incremental analysis.
 */
interface LineSource {
    /**
     * Returns the current total number of lines in the document.
     */
    fun lineCount(): Int

    /**
     * Returns the text of zero-based [line] excluding trailing line endings (`\r` and `\n`),
     * or `null` if [line] is out of range.
     */
    fun readLine(line: Int): String?
}
