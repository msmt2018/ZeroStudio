part of '../sweetline.dart';

/// Column coordinate encoding used for tokens, brackets, and document edits.
enum ColumnUnit {
  /// UTF-8 byte offsets within a line.
  utf8Bytes,

  /// Unicode scalar value (code point) offsets within a line.
  utf8CodePoints,

  /// UTF-16 code unit offsets within a line (matches Dart [String] indexing).
  utf16CodeUnits,
}

/// Completion status of budgeted or cancellable incremental advancement.
enum AdvanceStatus {
  /// Target range was completely analyzed.
  complete,

  /// Stopped early because line, byte, or time budget was exhausted.
  budgetExceeded,

  /// Stopped early because the cooperative [CancelToken] was cancelled.
  cancelled,
}

/// Highlight accuracy mode when querying ahead of the exact lexical frontier.
enum HighlightMode {
  /// Strictly advance the exact lexical frontier through viewport end (subject to budget).
  exact,

  /// Immediately approximate via local lookback if the exact frontier is behind.
  approximate,
}

/// Zero-based `(line, column)` position within a document.
class TextPosition {
  /// Creates a zero-based text position.
  const TextPosition(this.line, this.column);

  /// Zero-based line index.
  final int line;

  /// Zero-based column offset within the line.
  final int column;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is TextPosition && line == other.line && column == other.column;

  @override
  int get hashCode => Object.hash(line, column);

  @override
  String toString() => 'TextPosition(line: $line, column: $column)';
}

/// Half-open text range `[start, end)` within a document.
class TextRange {
  /// Creates a text range from [start] (inclusive) to [end] (exclusive).
  const TextRange(this.start, this.end);

  /// Inclusive start position.
  final TextPosition start;

  /// Exclusive end position.
  final TextPosition end;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is TextRange && start == other.start && end == other.end;

  @override
  int get hashCode => Object.hash(start, end);

  @override
  String toString() => 'TextRange(start: $start, end: $end)';
}

/// Zero-based half-open line range `[startLine, startLine + lineCount)`.
class LineRange {
  /// Creates a line range starting at [startLine] covering [lineCount] lines.
  const LineRange(this.startLine, this.lineCount);

  /// Zero-based index of the first line.
  final int startLine;

  /// Number of lines in the range.
  final int lineCount;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is LineRange &&
          startLine == other.startLine &&
          lineCount == other.lineCount;

  @override
  int get hashCode => Object.hash(startLine, lineCount);

  @override
  String toString() =>
      'LineRange(startLine: $startLine, lineCount: $lineCount)';
}

/// Line-topology edit descriptor notified after host buffer mutation.
class LineEdit {
  /// Creates a line edit covering `[startLine, oldEndLine]` before the edit and
  /// `[startLine, newEndLine]` after the edit.
  const LineEdit(this.startLine, this.oldEndLine, this.newEndLine);

  /// Inclusive zero-based first affected line.
  final int startLine;

  /// Inclusive zero-based last affected line before the edit.
  final int oldEndLine;

  /// Inclusive zero-based last affected line after the edit.
  final int newEndLine;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is LineEdit &&
          startLine == other.startLine &&
          oldEndLine == other.oldEndLine &&
          newEndLine == other.newEndLine;

  @override
  int get hashCode => Object.hash(startLine, oldEndLine, newEndLine);

  @override
  String toString() =>
      'LineEdit(startLine: $startLine, oldEndLine: $oldEndLine, '
      'newEndLine: $newEndLine)';
}

/// Native cancellation flag passed through [Budget.cancelToken] to `sl_budget_t.cancel_flag`.
///
/// Call [close] when the token is no longer needed to free its native `int32` allocation.
class CancelToken {
  /// Allocates a new native cancellation token in the non-cancelled state.
  CancelToken() : _flag = calloc<ffi.Int32>();

  final ffi.Pointer<ffi.Int32> _flag;
  bool _closed = false;

  /// Signals cancellation to any native operation polling this token.
  void cancel() {
    _ensureOpen();
    _flag.value = 1;
  }

  /// Resets the cancellation state back to non-cancelled.
  void reset() {
    _ensureOpen();
    _flag.value = 0;
  }

  /// Whether cancellation is currently signalled.
  bool get isCancelled {
    _ensureOpen();
    return _flag.value != 0;
  }

  /// Frees the native memory backing this cancellation token.
  void close() {
    if (_closed) {
      return;
    }
    _closed = true;
    calloc.free(_flag);
  }

  /// Alias for [close].
  void dispose() => close();

  ffi.Pointer<ffi.Int32> get _nativePointer {
    _ensureOpen();
    return _flag;
  }

  void _ensureOpen() {
    if (_closed) {
      throw StateError('CancelToken is already closed');
    }
  }
}

/// Cooperative line, byte, time, and cancellation budget for incremental operations.
class Budget {
  /// Creates an execution budget where zero values mean unlimited.
  const Budget({
    this.maxLines = 0,
    this.maxBytes = 0,
    this.maxMicroseconds = 0,
    this.cancelToken,
  });

  /// Unlimited, uncancellable execution budget.
  static const Budget unlimited = Budget();

  /// Maximum number of lines to process (`0` = unlimited).
  final int maxLines;

  /// Maximum number of UTF-8 bytes to process (`0` = unlimited).
  final int maxBytes;

  /// Maximum wall-clock duration in microseconds (`0` = unlimited).
  final int maxMicroseconds;

  /// Optional cooperative cancellation token.
  final CancelToken? cancelToken;
}

/// Runtime configuration for [Analyzer] and [DocumentAnalyzer].
class AnalyzerConfig {
  /// Creates an analyzer configuration with SweetLine defaults.
  const AnalyzerConfig({
    this.tabSize = 4,
    this.maxLineBytes = 16384,
    this.regexRetryLimit = 100000,
    this.approximateLookback = 64,
    this.enableIndentGuides = true,
    this.enableBracketPairs = true,
  });

  /// Visual tab width in columns (values `<= 0` default to `4`).
  final int tabSize;

  /// Per-line safety truncation cap in UTF-8 bytes (`0` = unlimited).
  final int maxLineBytes;

  /// Oniguruma per-match backtracking retry cap (`0` = library default).
  final int regexRetryLimit;

  /// Number of lookback lines used for approximate viewport highlighting.
  final int approximateLookback;

  /// Whether structural indent guide analysis is enabled.
  final bool enableIndentGuides;

  /// Whether structural bracket pair analysis is enabled.
  final bool enableBracketPairs;
}

/// Static visual style entry containing ARGB colors and font attribute flags.
class Style {
  /// Bold font bit flag (`SL_STYLE_BOLD`).
  static const int flagBold = 1;

  /// Italic font bit flag (`SL_STYLE_ITALIC`).
  static const int flagItalic = 2;

  /// Strikethrough font bit flag (`SL_STYLE_STRIKETHROUGH`).
  static const int flagStrikethrough = 4;

  /// Creates a visual style entry.
  const Style({this.foreground = 0, this.background = 0, this.flags = 0});

  /// Foreground color in `0xAARRGGBB` format (`0` if unspecified).
  final int foreground;

  /// Background color in `0xAARRGGBB` format (`0` if unspecified).
  final int background;

  /// Bitmask of [flagBold], [flagItalic], and [flagStrikethrough].
  final int flags;

  /// Whether bold font rendering is enabled.
  bool get isBold => (flags & flagBold) != 0;

  /// Whether italic font rendering is enabled.
  bool get isItalic => (flags & flagItalic) != 0;

  /// Whether strikethrough rendering is enabled.
  bool get isStrikethrough => (flags & flagStrikethrough) != 0;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is Style &&
          foreground == other.foreground &&
          background == other.background &&
          flags == other.flags;

  @override
  int get hashCode => Object.hash(foreground, background, flags);

  @override
  String toString() =>
      'Style(foreground: $foreground, background: $background, flags: $flags)';
}

/// Static style palette compiled for a syntax definition.
class StylePalette {
  /// Creates a style palette.
  const StylePalette({required this.styles, required this.hasInlineStyles});

  /// Inline styles indexed by numeric style ID.
  final List<Style> styles;

  /// Whether the syntax was compiled with inline `styles[]` enabled.
  final bool hasInlineStyles;

  /// Number of entries in this palette.
  int get length => styles.length;

  /// Looks up the inline [Style] for [styleId], or returns an empty [Style] if unavailable.
  Style styleOf(int styleId) {
    if (hasInlineStyles && styleId >= 0 && styleId < styles.length) {
      return styles[styleId];
    }
    return const Style();
  }
}

/// Compact highlight token span within a single line.
class Token {
  /// Creates a highlight token.
  const Token({
    required this.start,
    required this.length,
    required this.styleId,
    this.flags = 0,
  });

  /// Starting column offset in the requested [ColumnUnit].
  final int start;

  /// Length in the requested [ColumnUnit].
  final int length;

  /// Numeric style ID (`0` = unstyled).
  final int styleId;

  /// Reserved bit flags.
  final int flags;

  /// Exclusive ending column offset (`start + length`).
  int get end => start + length;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is Token &&
          start == other.start &&
          length == other.length &&
          styleId == other.styleId &&
          flags == other.flags;

  @override
  int get hashCode => Object.hash(start, length, styleId, flags);

  @override
  String toString() =>
      'Token(start: $start, length: $length, styleId: $styleId, flags: $flags)';
}

/// Per-line slice descriptor indexing into [HighlightResult.tokens].
class LineEntry {
  /// Bit flag indicating the line was truncated by `maxLineBytes` (`SL_LINE_FLAG_TRUNCATED`).
  static const int flagTruncated = 1;

  /// Creates a per-line entry descriptor.
  const LineEntry({
    required this.tokenOffset,
    required this.tokenCount,
    required this.endState,
    this.flags = 0,
  });

  /// Starting index into [HighlightResult.tokens].
  final int tokenOffset;

  /// Number of contiguous tokens belonging to this line.
  final int tokenCount;

  /// Interned lexical state/stack ID at line end.
  final int endState;

  /// Bitmask of line flags (such as [flagTruncated]).
  final int flags;

  /// Whether highlighting on this line was truncated by `maxLineBytes`.
  bool get isTruncated => (flags & flagTruncated) != 0;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is LineEntry &&
          tokenOffset == other.tokenOffset &&
          tokenCount == other.tokenCount &&
          endState == other.endState &&
          flags == other.flags;

  @override
  int get hashCode => Object.hash(tokenOffset, tokenCount, endState, flags);

  @override
  String toString() =>
      'LineEntry(tokenOffset: $tokenOffset, tokenCount: $tokenCount, '
      'endState: $endState, flags: $flags)';
}

/// Flat highlight output covering `[startLine, startLine + lines.length)`.
class HighlightResult {
  /// Creates a highlight result.
  const HighlightResult({
    this.startLine = 0,
    this.totalLineCount = 0,
    this.exactFrontierLine = 0,
    this.columnUnit = ColumnUnit.utf16CodeUnits,
    this.status = AdvanceStatus.complete,
    this.isApproximate = false,
    this.lines = const <LineEntry>[],
    this.tokens = const <Token>[],
  });

  /// Zero-based starting line index represented by `lines[0]`.
  final int startLine;

  /// Total line count of the document at query time.
  final int totalLineCount;

  /// Exact lexical state frontier (exclusive) at query completion.
  final int exactFrontierLine;

  /// Column encoding used by all tokens in this result.
  final ColumnUnit columnUnit;

  /// Advance status encountered while satisfying this query.
  final AdvanceStatus status;

  /// Whether tokens were produced via local lookback approximation.
  final bool isApproximate;

  /// Per-line slice descriptors covering `[startLine, startLine + lines.length)`.
  final List<LineEntry> lines;

  /// Flat array of tokens referenced by [LineEntry.tokenOffset] and [LineEntry.tokenCount].
  final List<Token> tokens;

  /// Total number of tokens across all lines in this result.
  int get spanCount => tokens.length;

  /// Returns a zero-copy list view of tokens for [relativeLine] (`0 .. lines.length - 1`).
  List<Token> tokensOfLine(int relativeLine) {
    final entry = lines[relativeLine];
    if (entry.tokenCount == 0) {
      return const <Token>[];
    }
    return _TokenSlice(tokens, entry.tokenOffset, entry.tokenCount);
  }
}

final class _TokenSlice extends ListBase<Token> {
  _TokenSlice(this._tokens, this._offset, this._length);

  final List<Token> _tokens;
  final int _offset;
  final int _length;

  @override
  int get length => _length;

  @override
  set length(int newLength) {
    throw UnsupportedError('Token slice is unmodifiable');
  }

  @override
  Token operator [](int index) {
    RangeError.checkValidIndex(index, this, 'index', _length);
    return _tokens[_offset + index];
  }

  @override
  void operator []=(int index, Token value) {
    throw UnsupportedError('Token slice is unmodifiable');
  }
}

/// Result of single-line stateless analysis via [Engine.analyzeLine].
class LineAnalyzeResult {
  /// Creates a single-line analysis result.
  const LineAnalyzeResult({
    required this.tokens,
    required this.endState,
    required this.isTruncated,
  });

  /// Highlight tokens matched on the analyzed line.
  final List<Token> tokens;

  /// Lexical state ID at the end of the line.
  final int endState;

  /// Whether the line was truncated by the safety line cap.
  final bool isTruncated;
}

/// Summary returned from [Analyzer.applyEdit] and [Analyzer.applyEdits].
class EditResult {
  /// Creates an edit result summary.
  const EditResult({
    required this.converged,
    required this.dirtyStartLine,
    required this.dirtyLineCount,
    required this.exactFrontierLine,
  });

  /// Whether lexical states converged into the cached tail or reached EOF.
  final bool converged;

  /// Zero-based first dirty line.
  final int dirtyStartLine;

  /// Number of dirty lines.
  final int dirtyLineCount;

  /// Current exact lexical frontier (exclusive).
  final int exactFrontierLine;

  @override
  String toString() =>
      'EditResult(converged: $converged, dirtyStartLine: $dirtyStartLine, '
      'dirtyLineCount: $dirtyLineCount, exactFrontierLine: $exactFrontierLine)';
}

/// Progress summary returned from [Analyzer.advanceHighlight] and [Analyzer.advanceStructure].
class AdvanceResult {
  /// Creates an advance progress summary.
  const AdvanceResult({
    required this.status,
    required this.exactFrontierLine,
    required this.processedLines,
    required this.hasStateChange,
    required this.changedStartLine,
    required this.changedLineCount,
  });

  /// Completion status.
  final AdvanceStatus status;

  /// Updated exact frontier (exclusive).
  final int exactFrontierLine;

  /// Number of lines processed during this call.
  final int processedLines;

  /// Whether any cached state changed during advancement.
  final bool hasStateChange;

  /// First changed line (valid when [hasStateChange] is true).
  final int changedStartLine;

  /// Number of changed lines (valid when [hasStateChange] is true).
  final int changedLineCount;

  @override
  String toString() =>
      'AdvanceResult(status: $status, exactFrontierLine: $exactFrontierLine, '
      'processedLines: $processedLines, hasStateChange: $hasStateChange, '
      'changedStartLine: $changedStartLine, changedLineCount: $changedLineCount)';
}

/// Structural scope transition state of a line for indent guide analysis.
enum ScopeState {
  /// Line opens a scope block.
  start,

  /// Line closes a scope block.
  end,

  /// Regular content line inside current scope depth.
  content,
}

/// Per-line scope nesting and indentation metadata.
class LineScopeState {
  /// Creates a per-line scope state record.
  const LineScopeState({
    required this.nestingLevel,
    required this.scopeState,
    required this.scopeColumn,
    required this.indentLevel,
  });

  /// Active scope nesting depth.
  final int nestingLevel;

  /// Scope transition state of this line.
  final ScopeState scopeState;

  /// Column where the scope start/end marker occurs (`0` for content lines).
  final int scopeColumn;

  /// Leading visual indentation level.
  final int indentLevel;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is LineScopeState &&
          nestingLevel == other.nestingLevel &&
          scopeState == other.scopeState &&
          scopeColumn == other.scopeColumn &&
          indentLevel == other.indentLevel;

  @override
  int get hashCode =>
      Object.hash(nestingLevel, scopeState, scopeColumn, indentLevel);
}

/// Branch keyword anchor (such as `else`, `elif`, `case`) attached to an indent guide.
class BranchPoint {
  /// Creates a branch point at ([line], [column]).
  const BranchPoint(this.line, this.column);

  /// Zero-based line index of the branch keyword.
  final int line;

  /// Zero-based column of the branch keyword.
  final int column;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is BranchPoint && line == other.line && column == other.column;

  @override
  int get hashCode => Object.hash(line, column);

  @override
  String toString() => 'BranchPoint(line: $line, column: $column)';
}

/// Vertical indent guide segment spanning a visible or full line range.
class IndentGuideLine {
  /// Creates an indent guide segment.
  const IndentGuideLine({
    required this.column,
    required this.startLine,
    required this.endLine,
    required this.nestingLevel,
    required this.scopeRuleId,
    required this.continuesBefore,
    required this.continuesAfter,
    this.branches = const <BranchPoint>[],
  });

  /// Guide column offset.
  final int column;

  /// Inclusive starting line within the queried range.
  final int startLine;

  /// Inclusive ending line within the queried range.
  final int endLine;

  /// Nesting level of this guide (`0` = outermost).
  final int nestingLevel;

  /// Matching scope rule ID, or `-1` for pure-indentation fallback guides.
  final int scopeRuleId;

  /// Whether the scope opened before the queried start line.
  final bool continuesBefore;

  /// Whether the scope remains open beyond the queried end line.
  final bool continuesAfter;

  /// Visible branch points belonging to this scope.
  final List<BranchPoint> branches;
}

/// Indent guide analysis output for a document or visible line slice.
class IndentGuideResult {
  /// Creates an indent guide analysis result.
  const IndentGuideResult({
    this.startLine = 0,
    this.totalLineCount = 0,
    this.guideLines = const <IndentGuideLine>[],
    this.lineStates = const <LineScopeState>[],
  });

  /// Zero-based starting line of the queried slice.
  final int startLine;

  /// Total line count of the document at query time.
  final int totalLineCount;

  /// Vertical indent guide segments intersecting the queried slice.
  final List<IndentGuideLine> guideLines;

  /// Per-line scope states covering `[startLine, startLine + lineStates.length)`.
  final List<LineScopeState> lineStates;
}

/// Direction of a bracket token.
enum BracketKind {
  /// Opening bracket marker (e.g. `(`, `[`, `{`).
  open,

  /// Closing bracket marker (e.g. `)`, `]`, `}`).
  close,
}

/// Match resolution state of a bracket token.
enum BracketMatchState {
  /// Matching partner bracket was located; [BracketToken.partnerRange] is valid.
  matched,

  /// No matching partner exists anywhere in the document.
  unmatched,

  /// Search stopped before EOF due to budget or cancellation.
  unknown,
}

/// Single resolved bracket token with nesting depth and optional partner range.
class BracketToken {
  /// Creates a resolved bracket token.
  const BracketToken({
    required this.range,
    required this.depth,
    required this.kind,
    required this.state,
    this.partnerRange,
  });

  /// Half-open position range of this bracket token.
  final TextRange range;

  /// Zero-based bracket nesting depth.
  final int depth;

  /// Opening or closing direction.
  final BracketKind kind;

  /// Match resolution state.
  final BracketMatchState state;

  /// Half-open position range of the matching partner bracket, or `null` when not matched.
  final TextRange? partnerRange;
}

/// All bracket tokens occurring on a single line.
class LineBrackets {
  /// Creates a per-line bracket list.
  const LineBrackets([this.tokens = const <BracketToken>[]]);

  /// Ordered list of bracket tokens from left to right on this line.
  final List<BracketToken> tokens;
}

/// Bracket pair analysis output for a document or visible line slice.
class BracketResult {
  /// Creates a bracket pair analysis result.
  const BracketResult({
    this.startLine = 0,
    this.totalLineCount = 0,
    this.lines = const <LineBrackets>[],
  });

  /// Zero-based starting line of the queried slice.
  final int startLine;

  /// Total line count of the document at query time.
  final int totalLineCount;

  /// Per-line bracket lists covering `[startLine, startLine + lines.length)`.
  final List<LineBrackets> lines;
}

/// Matched bracket pair coordinates returned by [Analyzer.findMatchingBracket]
/// and [DocumentAnalyzer.findMatchingBracket].
class BracketMatch {
  /// Creates a matched bracket pair result.
  const BracketMatch({required this.selfRange, required this.partnerRange});

  /// Half-open range of the queried bracket.
  final TextRange selfRange;

  /// Half-open range of the matching partner bracket.
  final TextRange partnerRange;

  /// Zero-based line index of the queried bracket.
  int get selfLine => selfRange.start.line;

  /// Starting column of the queried bracket.
  int get selfColumn => selfRange.start.column;

  /// Length of the queried bracket in the requested [ColumnUnit].
  int get selfLength => selfRange.end.column - selfRange.start.column;

  /// Zero-based line index of the matching partner bracket.
  int get partnerLine => partnerRange.start.line;

  /// Starting column of the matching partner bracket.
  int get partnerColumn => partnerRange.start.column;

  /// Length of the matching partner bracket in the requested [ColumnUnit].
  int get partnerLength => partnerRange.end.column - partnerRange.start.column;

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is BracketMatch &&
          selfRange == other.selfRange &&
          partnerRange == other.partnerRange;

  @override
  int get hashCode => Object.hash(selfRange, partnerRange);

  @override
  String toString() =>
      'BracketMatch(selfRange: $selfRange, partnerRange: $partnerRange)';
}
