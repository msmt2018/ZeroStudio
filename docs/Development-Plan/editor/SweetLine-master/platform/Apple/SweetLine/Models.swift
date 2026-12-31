import Darwin
#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

/// Column coordinate encoding used for tokens, brackets, and document patches.
public enum ColumnUnit: UInt32, Sendable, Equatable {
    /// UTF-8 byte offsets within a line.
    case utf8Bytes = 0
    /// Unicode scalar value (code point) offsets within a line.
    case utf8CodePoints = 1
    /// UTF-16 code unit offsets within a line (matches `NSString` / `NSRange`).
    case utf16CodeUnits = 2

    internal var nativeValue: sl_column_unit_t {
        switch self {
        case .utf8Bytes:
            return SL_COL_UTF8_BYTES
        case .utf8CodePoints:
            return SL_COL_UTF8_CODEPOINTS
        case .utf16CodeUnits:
            return SL_COL_UTF16_CODE_UNITS
        }
    }
}

/// Completion status of a budgeted or cancellable incremental analysis step.
public enum AdvanceStatus: UInt8, Sendable, Equatable {
    /// Requested target range was completely analyzed.
    case complete = 0
    /// Stopped early because the line, byte, or time budget was exhausted.
    case budgetExceeded = 1
    /// Stopped early because the cooperative cancellation token was signalled.
    case cancelled = 2

    internal init(nativeValue: sl_advance_status_t) {
        switch nativeValue {
        case SL_ADVANCE_BUDGET_EXCEEDED:
            self = .budgetExceeded
        case SL_ADVANCE_CANCELLED:
            self = .cancelled
        default:
            self = .complete
        }
    }
}

/// Highlight accuracy mode when querying a viewport beyond the exact lexical frontier.
public enum HighlightMode: UInt8, Sendable, Equatable {
    /// Strictly advance the exact lexical frontier through the viewport end (subject to budget).
    case exact = 0
    /// Immediately approximate via local lookback if the exact frontier is behind.
    case approximate = 1

    internal var nativeValue: sl_highlight_mode_t {
        switch self {
        case .exact:
            return SL_HIGHLIGHT_EXACT
        case .approximate:
            return SL_HIGHLIGHT_APPROXIMATE
        }
    }
}

/// Zero-based `(line, column)` position within a document.
public struct TextPosition: Sendable, Equatable, Comparable, Hashable {
    /// Zero-based line index.
    public let line: UInt32
    /// Zero-based column offset within the line in the active `ColumnUnit`.
    public let column: UInt32

    /// Creates a position at the given zero-based line and column.
    public init(line: UInt32, column: UInt32) {
        self.line = line
        self.column = column
    }

    public static func < (lhs: TextPosition, rhs: TextPosition) -> Bool {
        lhs.line != rhs.line ? lhs.line < rhs.line : lhs.column < rhs.column
    }
}

/// Text range defined by start and end positions.
public struct TextRange: Sendable, Equatable, Hashable {
    /// Inclusive start position.
    public let start: TextPosition
    /// End position (exclusive for half-open ranges such as patches and tokens).
    public let end: TextPosition

    /// Creates a range from `start` to `end`.
    public init(start: TextPosition, end: TextPosition) {
        self.start = start
        self.end = end
    }

    /// Returns `true` if `position` falls within `[start, end]`.
    public func contains(_ position: TextPosition) -> Bool {
        position >= start && position <= end
    }

    internal var nativeValue: sl_range_t {
        sl_range_t(
            start_line: start.line,
            start_col: start.column,
            end_line: end.line,
            end_col: end.column
        )
    }
}

/// Zero-based half-open line range `[startLine, startLine + lineCount)`.
public struct LineRange: Sendable, Equatable, Hashable {
    /// Zero-based index of the first line.
    public let startLine: UInt32
    /// Number of lines in the range.
    public let lineCount: UInt32

    /// Creates a line range starting at `startLine` covering `lineCount` lines.
    public init(startLine: UInt32, lineCount: UInt32) {
        self.startLine = startLine
        self.lineCount = lineCount
    }
}

/// Line-topology edit descriptor reported after mutating a document or `LineSource`.
public struct LineEdit: Sendable, Equatable, Hashable {
    /// Inclusive zero-based index of the first affected line.
    public let startLine: UInt32
    /// Inclusive zero-based index of the last affected line before the edit.
    public let oldEndLine: UInt32
    /// Inclusive zero-based index of the last affected line after the edit.
    public let newEndLine: UInt32

    /// Creates a line edit descriptor.
    public init(startLine: UInt32, oldEndLine: UInt32, newEndLine: UInt32) {
        self.startLine = startLine
        self.oldEndLine = oldEndLine
        self.newEndLine = newEndLine
    }

    internal var nativeValue: sl_line_edit_t {
        sl_line_edit_t(start_line: startLine, old_end_line: oldEndLine, new_end_line: newEndLine)
    }
}

/// Thread-safe cooperative cancellation token passed to native calls via `Budget`.
public final class CancelToken: @unchecked Sendable {
    private let flag: UnsafeMutablePointer<Int32>
    private let lock: UnsafeMutablePointer<os_unfair_lock_s>

    /// Creates a new non-cancelled token.
    public init() {
        flag = .allocate(capacity: 1)
        flag.initialize(to: 0)
        lock = .allocate(capacity: 1)
        lock.initialize(to: os_unfair_lock_s())
    }

    deinit {
        flag.deinitialize(count: 1)
        flag.deallocate()
        lock.deinitialize(count: 1)
        lock.deallocate()
    }

    /// Returns `true` if cancellation has been requested and not subsequently reset.
    public var isCancelled: Bool {
        os_unfair_lock_lock(lock)
        defer { os_unfair_lock_unlock(lock) }
        return flag.pointee != 0
    }

    /// Signals cancellation so any active budgeted analysis stops cooperatively.
    public func cancel() {
        os_unfair_lock_lock(lock)
        flag.pointee = 1
        os_unfair_lock_unlock(lock)
    }

    /// Clears the cancellation signal so this token can be reused.
    public func reset() {
        os_unfair_lock_lock(lock)
        flag.pointee = 0
        os_unfair_lock_unlock(lock)
    }

    internal var rawPointer: UnsafePointer<Int32> {
        UnsafePointer(flag)
    }
}

/// Cooperative line, byte, and time budget with an optional cancellation token.
public struct Budget: Sendable, Equatable {
    /// Maximum number of lines to process (`0` means unlimited).
    public var maxLines: UInt32
    /// Maximum number of UTF-8 bytes to process (`0` means unlimited).
    public var maxBytes: UInt32
    /// Maximum wall-clock duration in microseconds (`0` means unlimited).
    public var maxMicroseconds: UInt64
    /// Optional cooperative cancellation token polled during analysis.
    public var cancelToken: CancelToken?

    /// Unlimited, uncancellable execution budget.
    public static let unlimited = Budget()

    /// Default short local convergence budget used after edits (`16` lines, `150` microseconds).
    public static let defaultLocal = Budget(maxLines: 16, maxBytes: 0, maxMicroseconds: 150)

    /// Creates a cooperative execution budget.
    public init(maxLines: UInt32 = 0, maxBytes: UInt32 = 0, maxMicroseconds: UInt64 = 0, cancelToken: CancelToken? = nil) {
        self.maxLines = maxLines
        self.maxBytes = maxBytes
        self.maxMicroseconds = maxMicroseconds
        self.cancelToken = cancelToken
    }

    public static func == (lhs: Budget, rhs: Budget) -> Bool {
        lhs.maxLines == rhs.maxLines
            && lhs.maxBytes == rhs.maxBytes
            && lhs.maxMicroseconds == rhs.maxMicroseconds
            && lhs.cancelToken === rhs.cancelToken
    }
}

/// Runtime configuration for incremental `Analyzer` and `DocumentAnalyzer` instances.
public struct AnalyzerConfig: Sendable, Equatable {
    /// Visual tab width in columns used for indent guide calculations (`<= 0` defaults to `4`).
    public var tabSize: Int32
    /// Per-line truncation limit in UTF-8 bytes (`0` disables truncation).
    public var maxLineBytes: UInt32
    /// Oniguruma per-match backtracking retry cap (`0` uses the library default).
    public var regexRetryLimit: UInt64
    /// Number of preceding lines scanned when approximating unreached viewports.
    public var approximateLookback: UInt32
    /// Enables structural indent guide analysis.
    public var enableIndentGuides: Bool
    /// Enables structural bracket pair analysis.
    public var enableBracketPairs: Bool

    /// Creates an analyzer configuration with standard default values.
    public init(
        tabSize: Int32 = 4,
        maxLineBytes: UInt32 = 16384,
        regexRetryLimit: UInt64 = 100000,
        approximateLookback: UInt32 = 64,
        enableIndentGuides: Bool = true,
        enableBracketPairs: Bool = true
    ) {
        self.tabSize = tabSize
        self.maxLineBytes = maxLineBytes
        self.regexRetryLimit = regexRetryLimit
        self.approximateLookback = approximateLookback
        self.enableIndentGuides = enableIndentGuides
        self.enableBracketPairs = enableBracketPairs
    }

    internal var nativeValue: sl_analyzer_config_t {
        sl_analyzer_config_t(
            tab_size: tabSize,
            max_line_bytes: maxLineBytes,
            regex_retry_limit: regexRetryLimit,
            approximate_lookback: approximateLookback,
            enable_indent_guides: enableIndentGuides,
            enable_bracket_pairs: enableBracketPairs
        )
    }
}

/// Query options for `Analyzer.queryHighlight`.
public struct HighlightOptions: Sendable, Equatable {
    /// Column coordinate encoding for emitted tokens.
    public var columnUnit: ColumnUnit
    /// Exact vs. approximate highlighting behavior ahead of the exact frontier.
    public var mode: HighlightMode
    /// Cooperative budget and cancellation constraints.
    public var budget: Budget

    /// Creates highlight query options.
    public init(columnUnit: ColumnUnit = .utf16CodeUnits, mode: HighlightMode = .approximate, budget: Budget = .unlimited) {
        self.columnUnit = columnUnit
        self.mode = mode
        self.budget = budget
    }
}

/// Static visual style entry containing ARGB colors and font attribute flags.
public struct Style: Sendable, Equatable, Hashable {
    /// Bitmask for bold font style (`SL_STYLE_BOLD`).
    public static let boldMask: UInt16 = 1
    /// Bitmask for italic font style (`SL_STYLE_ITALIC`).
    public static let italicMask: UInt16 = 2
    /// Bitmask for strikethrough font style (`SL_STYLE_STRIKETHROUGH`).
    public static let strikethroughMask: UInt16 = 4

    /// Foreground color in `0xAARRGGBB` format (`0` if unspecified).
    public let foreground: Int32
    /// Background color in `0xAARRGGBB` format (`0` if unspecified).
    public let background: Int32
    /// Bitmask of `boldMask`, `italicMask`, and `strikethroughMask`.
    public let flags: UInt16

    /// Returns `true` when the bold font flag is set.
    public var isBold: Bool { (flags & Self.boldMask) != 0 }
    /// Returns `true` when the italic font flag is set.
    public var isItalic: Bool { (flags & Self.italicMask) != 0 }
    /// Returns `true` when the strikethrough flag is set.
    public var isStrikethrough: Bool { (flags & Self.strikethroughMask) != 0 }

    /// Creates a visual style entry.
    public init(foreground: Int32 = 0, background: Int32 = 0, flags: UInt16 = 0) {
        self.foreground = foreground
        self.background = background
        self.flags = flags
    }
}

/// Inline style palette attached to a compiled syntax.
public struct StylePalette: Sendable, Equatable {
    /// Style definitions indexed by `Token.styleId`.
    public let styles: [Style]
    /// `true` when the syntax was compiled with inline `styles[]` enabled.
    public let hasInlineStyles: Bool

    /// Creates a style palette.
    public init(styles: [Style] = [], hasInlineStyles: Bool = false) {
        self.styles = styles
        self.hasInlineStyles = hasInlineStyles
    }

    /// Returns the inline `Style` for `styleId`, or `nil` if inline styles are disabled or out of range.
    public func style(for styleId: UInt16) -> Style? {
        let index = Int(styleId)
        guard hasInlineStyles, styles.indices.contains(index) else { return nil }
        return styles[index]
    }
}

/// Compact highlight token span within a single line.
public struct Token: Sendable, Equatable, Hashable {
    /// Starting column offset within the line in the queried `ColumnUnit`.
    public let start: UInt32
    /// Token length within the line in the queried `ColumnUnit`.
    public let length: UInt32
    /// Numeric style identifier (`0` means unstyled).
    public let styleId: UInt16
    /// Reserved bit flags.
    public let flags: UInt16

    /// Exclusive ending column offset (`start + length`).
    public var end: UInt32 { start + length }

    /// Creates a highlight token.
    public init(start: UInt32, length: UInt32, styleId: UInt16, flags: UInt16 = 0) {
        self.start = start
        self.length = length
        self.styleId = styleId
        self.flags = flags
    }
}

/// Per-line slice metadata indexing into `HighlightResult.tokens`.
public struct LineEntry: Sendable, Equatable, Hashable {
    /// Bit flag indicating the line was truncated by `AnalyzerConfig.maxLineBytes`.
    public static let truncatedFlag: UInt8 = 1

    /// Starting index in `HighlightResult.tokens` for this line.
    public let tokenOffset: UInt32
    /// Number of contiguous tokens belonging to this line.
    public let tokenCount: UInt32
    /// Interned lexical state/stack ID at the end of this line.
    public let endState: UInt32
    /// Bitmask of line flags (such as `truncatedFlag`).
    public let flags: UInt8

    /// Returns `true` if highlighting on this line was truncated by `maxLineBytes`.
    public var isTruncated: Bool { (flags & Self.truncatedFlag) != 0 }

    /// Creates a line entry descriptor.
    public init(tokenOffset: UInt32, tokenCount: UInt32, endState: UInt32, flags: UInt8 = 0) {
        self.tokenOffset = tokenOffset
        self.tokenCount = tokenCount
        self.endState = endState
        self.flags = flags
    }
}

/// Flat highlight output containing per-line descriptors and a contiguous token array.
public struct HighlightResult: Sendable, Equatable {
    /// Zero-based starting line represented by `lines[0]`.
    public let startLine: UInt32
    /// Total number of lines in the document at query time.
    public let totalLineCount: UInt32
    /// Current exact lexical frontier (exclusive line index).
    public let exactFrontierLine: UInt32
    /// Column encoding used by all tokens in this result.
    public let columnUnit: ColumnUnit
    /// Advance status encountered while satisfying this query.
    public let status: AdvanceStatus
    /// `true` if tokens were produced via local lookback approximation.
    public let isApproximate: Bool
    /// Per-line descriptors covering `[startLine, startLine + lines.count)`.
    public let lines: [LineEntry]
    /// Contiguous flat array of tokens indexed by `LineEntry.tokenOffset` and `LineEntry.tokenCount`.
    public let tokens: [Token]

    /// Total number of tokens across all lines in this result.
    public var spanCount: Int { tokens.count }

    /// Creates a highlight result.
    public init(
        startLine: UInt32 = 0,
        totalLineCount: UInt32 = 0,
        exactFrontierLine: UInt32 = 0,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        status: AdvanceStatus = .complete,
        isApproximate: Bool = false,
        lines: [LineEntry] = [],
        tokens: [Token] = []
    ) {
        self.startLine = startLine
        self.totalLineCount = totalLineCount
        self.exactFrontierLine = exactFrontierLine
        self.columnUnit = columnUnit
        self.status = status
        self.isApproximate = isApproximate
        self.lines = lines
        self.tokens = tokens
    }

    /// Returns a zero-copy slice of tokens for `relativeLine` (`0 ..< lines.count`).
    public func tokensOfLine(_ relativeLine: Int) -> ArraySlice<Token> {
        guard lines.indices.contains(relativeLine) else { return ArraySlice() }
        let entry = lines[relativeLine]
        let start = Int(entry.tokenOffset)
        let end = start + Int(entry.tokenCount)
        guard start >= 0, end <= tokens.count, start <= end else { return ArraySlice() }
        return tokens[start..<end]
    }
}

/// Result of analyzing a single standalone line via `Engine.analyzeLine`.
public struct LineAnalyzeResult: Sendable, Equatable {
    /// Highlight tokens matched on the line.
    public let tokens: [Token]
    /// Lexical state ID at the end of the line.
    public let endState: UInt32
    /// `true` if the line exceeded truncation limits during analysis.
    public let isTruncated: Bool

    /// Creates a single-line analysis result.
    public init(tokens: [Token] = [], endState: UInt32 = 0, isTruncated: Bool = false) {
        self.tokens = tokens
        self.endState = endState
        self.isTruncated = isTruncated
    }
}

/// Summary returned from `Analyzer.applyEdit` and `Analyzer.applyEdits`.
public struct EditResult: Sendable, Equatable {
    /// `true` if lexical states converged back into the cached tail or reached EOF.
    public let converged: Bool
    /// Zero-based first line whose highlight may have changed.
    public let dirtyStartLine: UInt32
    /// Number of lines whose highlight may have changed.
    public let dirtyLineCount: UInt32
    /// Updated exact lexical frontier (exclusive line index).
    public let exactFrontierLine: UInt32

    /// Creates an edit convergence result.
    public init(converged: Bool, dirtyStartLine: UInt32, dirtyLineCount: UInt32, exactFrontierLine: UInt32) {
        self.converged = converged
        self.dirtyStartLine = dirtyStartLine
        self.dirtyLineCount = dirtyLineCount
        self.exactFrontierLine = exactFrontierLine
    }
}

/// Progress summary returned from `Analyzer.advanceHighlight` and `Analyzer.advanceStructure`.
public struct AdvanceResult: Sendable, Equatable {
    /// Completion status of the advancement step.
    public let status: AdvanceStatus
    /// Updated exact frontier (exclusive line index).
    public let exactFrontierLine: UInt32
    /// Number of lines processed during this call.
    public let processedLines: UInt32
    /// `true` if any previously cached line state changed during advancement.
    public let hasStateChange: Bool
    /// First line whose cached state changed (valid when `hasStateChange` is `true`).
    public let changedStartLine: UInt32
    /// Number of lines in the changed state span (valid when `hasStateChange` is `true`).
    public let changedLineCount: UInt32

    /// Creates an incremental advancement result.
    public init(
        status: AdvanceStatus,
        exactFrontierLine: UInt32,
        processedLines: UInt32,
        hasStateChange: Bool,
        changedStartLine: UInt32,
        changedLineCount: UInt32
    ) {
        self.status = status
        self.exactFrontierLine = exactFrontierLine
        self.processedLines = processedLines
        self.hasStateChange = hasStateChange
        self.changedStartLine = changedStartLine
        self.changedLineCount = changedLineCount
    }
}

/// Structural scope transition state of a line for indent guide analysis.
public enum ScopeState: UInt8, Sendable, Equatable {
    /// Line opens a scope block.
    case start = 0
    /// Line closes a scope block.
    case end = 1
    /// Regular content line inside the current scope depth.
    case content = 2

    internal init(nativeValue: Int32) {
        switch nativeValue {
        case 0:
            self = .start
        case 1:
            self = .end
        default:
            self = .content
        }
    }
}

/// Per-line scope nesting and visual indentation metadata.
public struct LineScopeState: Sendable, Equatable {
    /// Active scope nesting depth.
    public let nestingLevel: Int32
    /// Scope transition state of this line.
    public let scopeState: ScopeState
    /// Column where the scope start or end marker occurs (`0` for `.content` lines).
    public let scopeColumn: Int32
    /// Leading visual indentation level (`leadingWhitespaceColumns / tabSize`).
    public let indentLevel: Int32

    /// Creates a line scope state record.
    public init(nestingLevel: Int32, scopeState: ScopeState, scopeColumn: Int32, indentLevel: Int32) {
        self.nestingLevel = nestingLevel
        self.scopeState = scopeState
        self.scopeColumn = scopeColumn
        self.indentLevel = indentLevel
    }
}

/// Branch keyword anchor (such as `else`, `elif`, `case`) attached to an indent guide line.
public struct BranchPoint: Sendable, Equatable, Hashable {
    /// Zero-based line index of the branch keyword.
    public let line: Int32
    /// Zero-based column of the branch keyword.
    public let column: Int32

    /// Creates a branch point anchor.
    public init(line: Int32, column: Int32) {
        self.line = line
        self.column = column
    }
}

/// Vertical indent guide segment spanning a visible or full line range.
public struct IndentGuideLine: Sendable, Equatable {
    /// Guide column offset.
    public let column: Int32
    /// Inclusive starting line within the queried range.
    public let startLine: Int32
    /// Inclusive ending line within the queried range.
    public let endLine: Int32
    /// Nesting level of this guide (`0` is outermost).
    public let nestingLevel: Int32
    /// Matching syntax scope rule ID, or `-1` for pure-indentation fallback guides.
    public let scopeRuleId: Int32
    /// `true` if the scope opened before the queried `startLine`.
    public let continuesBefore: Bool
    /// `true` if the scope remains open beyond the queried range.
    public let continuesAfter: Bool
    /// Visible branch points attached to this guide.
    public let branches: [BranchPoint]

    /// Creates an indent guide line segment.
    public init(
        column: Int32,
        startLine: Int32,
        endLine: Int32,
        nestingLevel: Int32 = 0,
        scopeRuleId: Int32 = -1,
        continuesBefore: Bool = false,
        continuesAfter: Bool = false,
        branches: [BranchPoint] = []
    ) {
        self.column = column
        self.startLine = startLine
        self.endLine = endLine
        self.nestingLevel = nestingLevel
        self.scopeRuleId = scopeRuleId
        self.continuesBefore = continuesBefore
        self.continuesAfter = continuesAfter
        self.branches = branches
    }
}

/// Indent guide analysis output for a document or visible line slice.
public struct IndentGuideResult: Sendable, Equatable {
    /// Zero-based starting line of the queried slice.
    public let startLine: UInt32
    /// Total line count of the document at query time.
    public let totalLineCount: UInt32
    /// Vertical indent guide segments intersecting the queried slice.
    public let guideLines: [IndentGuideLine]
    /// Per-line scope states covering `[startLine, startLine + lineStates.count)`.
    public let lineStates: [LineScopeState]

    /// Creates an indent guide result.
    public init(
        startLine: UInt32 = 0,
        totalLineCount: UInt32 = 0,
        guideLines: [IndentGuideLine] = [],
        lineStates: [LineScopeState] = []
    ) {
        self.startLine = startLine
        self.totalLineCount = totalLineCount
        self.guideLines = guideLines
        self.lineStates = lineStates
    }
}

/// Direction of a bracket token.
public enum BracketKind: UInt8, Sendable, Equatable {
    /// Opening bracket marker (such as `(`, `[`, `{`).
    case open = 0
    /// Closing bracket marker (such as `)`, `]`, `}`).
    case close = 1

    internal init(nativeValue: Int32) {
        self = nativeValue == 1 ? .close : .open
    }
}

/// Match resolution state of a bracket token.
public enum BracketMatchState: UInt8, Sendable, Equatable {
    /// Matching partner bracket was located and `partnerRange` is valid.
    case matched = 0
    /// No matching partner exists anywhere in the document.
    case unmatched = 1
    /// Search stopped before EOF due to budget or cancellation.
    case unknown = 2

    internal init(nativeValue: Int32) {
        switch nativeValue {
        case 0:
            self = .matched
        case 1:
            self = .unmatched
        default:
            self = .unknown
        }
    }
}

/// Single resolved bracket token with nesting depth and optional partner coordinates.
public struct BracketToken: Sendable, Equatable {
    /// Position range of this bracket token.
    public let range: TextRange
    /// Position range of the matching partner bracket when `state == .matched`, or `nil`.
    public let partnerRange: TextRange?
    /// Zero-based bracket nesting depth.
    public let depth: Int32
    /// Opening or closing direction.
    public let kind: BracketKind
    /// Match resolution state.
    public let state: BracketMatchState

    /// Creates a bracket token.
    public init(range: TextRange, partnerRange: TextRange? = nil, depth: Int32, kind: BracketKind, state: BracketMatchState) {
        self.range = range
        self.partnerRange = partnerRange
        self.depth = depth
        self.kind = kind
        self.state = state
    }
}

/// All bracket tokens occurring on a single line.
public struct LineBrackets: Sendable, Equatable {
    /// Ordered list of bracket tokens from left to right on this line.
    public let tokens: [BracketToken]

    /// Creates a per-line bracket container.
    public init(tokens: [BracketToken] = []) {
        self.tokens = tokens
    }
}

/// Bracket pair analysis output for a document or visible line slice.
public struct BracketResult: Sendable, Equatable {
    /// Zero-based starting line of the queried slice.
    public let startLine: UInt32
    /// Total line count of the document at query time.
    public let totalLineCount: UInt32
    /// Per-line bracket lists covering `[startLine, startLine + lines.count)`.
    public let lines: [LineBrackets]

    /// Creates a bracket pair result.
    public init(startLine: UInt32 = 0, totalLineCount: UInt32 = 0, lines: [LineBrackets] = []) {
        self.startLine = startLine
        self.totalLineCount = totalLineCount
        self.lines = lines
    }
}

/// Matched bracket pair coordinates returned by `findMatchingBracket`.
public struct BracketMatch: Sendable, Equatable {
    /// Range of the queried bracket.
    public let selfRange: TextRange
    /// Range of the matching partner bracket.
    public let partnerRange: TextRange

    /// Zero-based line index of the queried bracket.
    public var selfLine: UInt32 { selfRange.start.line }
    /// Zero-based starting column of the queried bracket.
    public var selfColumn: UInt32 { selfRange.start.column }
    /// Length of the queried bracket in the requested `ColumnUnit`.
    public var selfLength: UInt32 { selfRange.end.column - selfRange.start.column }
    /// Zero-based line index of the matching partner bracket.
    public var partnerLine: UInt32 { partnerRange.start.line }
    /// Zero-based starting column of the matching partner bracket.
    public var partnerColumn: UInt32 { partnerRange.start.column }
    /// Length of the matching partner bracket in the requested `ColumnUnit`.
    public var partnerLength: UInt32 { partnerRange.end.column - partnerRange.start.column }

    /// Creates a bracket match from ranges.
    public init(selfRange: TextRange, partnerRange: TextRange) {
        self.selfRange = selfRange
        self.partnerRange = partnerRange
    }

    internal init(native: sl_bracket_match_t) {
        self.selfRange = TextRange(
            start: TextPosition(line: native.self_line, column: native.self_col),
            end: TextPosition(line: native.self_line, column: native.self_col + native.self_len)
        )
        self.partnerRange = TextRange(
            start: TextPosition(line: native.partner_line, column: native.partner_col),
            end: TextPosition(line: native.partner_line, column: native.partner_col + native.partner_len)
        )
    }
}
