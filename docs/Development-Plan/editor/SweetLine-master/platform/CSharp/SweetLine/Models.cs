using System.Runtime.InteropServices;

namespace SweetLine;

/// <summary>
/// Column coordinate encoding used for highlight tokens, brackets, and document edits.
/// </summary>
public enum ColumnUnit {
	/// <summary>UTF-8 byte offsets within a line.</summary>
	Utf8Bytes = 0,
	/// <summary>Unicode scalar value (code point) offsets within a line.</summary>
	Utf8CodePoints = 1,
	/// <summary>UTF-16 code unit offsets within a line (matches .NET <see cref="string"/> indexing).</summary>
	Utf16CodeUnits = 2
}

/// <summary>
/// Completion status of budgeted or cancellable incremental advancement.
/// </summary>
public enum AdvanceStatus {
	/// <summary>Target range was completely analyzed.</summary>
	Complete = 0,
	/// <summary>Stopped early because line, byte, or time budget was exhausted.</summary>
	BudgetExceeded = 1,
	/// <summary>Stopped early because the cooperative <see cref="CancelToken"/> was cancelled.</summary>
	Cancelled = 2
}

/// <summary>
/// Highlight accuracy mode when querying a viewport ahead of the exact lexical frontier.
/// </summary>
public enum HighlightMode {
	/// <summary>Strictly advance the exact lexical frontier through the viewport end (subject to budget).</summary>
	Exact = 0,
	/// <summary>Immediately approximate via local lookback if the exact frontier is behind.</summary>
	Approximate = 1
}

/// <summary>
/// Zero-based (line, column) position within a document.
/// </summary>
/// <param name="Line">Zero-based line index.</param>
/// <param name="Column">Zero-based column offset in the active <see cref="ColumnUnit"/>.</param>
public readonly record struct Position(uint Line, uint Column) : IComparable<Position> {
	/// <summary>
	/// Compares this position lexicographically by line, then column.
	/// </summary>
	public int CompareTo(Position other) {
		int lineCompare = Line.CompareTo(other.Line);
		return lineCompare != 0 ? lineCompare : Column.CompareTo(other.Column);
	}

	/// <summary>Returns true if <paramref name="left"/> precedes <paramref name="right"/>.</summary>
	public static bool operator <(Position left, Position right) => left.CompareTo(right) < 0;
	/// <summary>Returns true if <paramref name="left"/> precedes or equals <paramref name="right"/>.</summary>
	public static bool operator <=(Position left, Position right) => left.CompareTo(right) <= 0;
	/// <summary>Returns true if <paramref name="left"/> follows <paramref name="right"/>.</summary>
	public static bool operator >(Position left, Position right) => left.CompareTo(right) > 0;
	/// <summary>Returns true if <paramref name="left"/> follows or equals <paramref name="right"/>.</summary>
	public static bool operator >=(Position left, Position right) => left.CompareTo(right) >= 0;
}

/// <summary>
/// Text range defined by start and end positions (half-open for document patches and tokens).
/// </summary>
/// <param name="Start">Inclusive start position.</param>
/// <param name="End">End position (exclusive for half-open ranges).</param>
public readonly record struct TextRange(Position Start, Position End) {
	/// <summary>
	/// Checks whether <paramref name="position"/> lies within <c>[Start, End]</c>.
	/// </summary>
	public bool Contains(Position position) => position >= Start && position <= End;
}

/// <summary>
/// Zero-based line range <c>[StartLine, StartLine + LineCount)</c>.
/// </summary>
/// <param name="StartLine">Zero-based starting line index.</param>
/// <param name="LineCount">Number of lines in the range.</param>
public readonly record struct LineRange(uint StartLine, uint LineCount);

/// <summary>
/// Line-topology edit descriptor passed to an <see cref="Analyzer"/> after host buffer mutation.
/// </summary>
/// <param name="StartLine">Inclusive zero-based first affected line.</param>
/// <param name="OldEndLine">Inclusive zero-based last affected line before the edit.</param>
/// <param name="NewEndLine">Inclusive zero-based last affected line after the edit.</param>
public readonly record struct LineEdit(uint StartLine, uint OldEndLine, uint NewEndLine);

/// <summary>
/// Cooperative native cancellation token backed by a pinned 32-bit flag for <c>sl_budget_t.cancel_flag</c>.
/// </summary>
public sealed class CancelToken : IDisposable {
	private readonly int[] _flag;
	private GCHandle _pinHandle;
	private readonly IntPtr _pointer;
	private int _disposed;

	/// <summary>
	/// Creates a new uncancelled cooperative cancellation token.
	/// </summary>
	public CancelToken() {
		_flag = new int[1];
		_pinHandle = GCHandle.Alloc(_flag, GCHandleType.Pinned);
		_pointer = _pinHandle.AddrOfPinnedObject();
	}

	~CancelToken() {
		Dispose(false);
	}

	/// <summary>
	/// Returns true if cancellation has been requested.
	/// </summary>
	public bool IsCancelled => Volatile.Read(ref _disposed) == 0 && Volatile.Read(ref _flag[0]) != 0;

	/// <summary>
	/// Signals cancellation to any native operation observing this token.
	/// </summary>
	public void Cancel() {
		EnsureOpen();
		Volatile.Write(ref _flag[0], 1);
	}

	/// <summary>
	/// Resets the cancellation state back to uncancelled for reuse.
	/// </summary>
	public void Reset() {
		EnsureOpen();
		Volatile.Write(ref _flag[0], 0);
	}

	internal IntPtr Pointer {
		get {
			EnsureOpen();
			return _pointer;
		}
	}

	/// <summary>
	/// Releases the pinned native cancellation flag.
	/// </summary>
	public void Dispose() {
		Dispose(true);
		GC.SuppressFinalize(this);
	}

	private void Dispose(bool disposing) {
		if (Interlocked.Exchange(ref _disposed, 1) != 0) {
			return;
		}

		if (_pinHandle.IsAllocated) {
			_pinHandle.Free();
		}
	}

	private void EnsureOpen() {
		if (Volatile.Read(ref _disposed) != 0) {
			throw new ObjectDisposedException(nameof(CancelToken));
		}
	}
}

/// <summary>
/// Cooperative line, byte, and wall-clock execution budget with optional cancellation.
/// </summary>
/// <param name="MaxLines">Maximum lines to process (0 means unlimited).</param>
/// <param name="MaxBytes">Maximum UTF-8 bytes to process (0 means unlimited).</param>
/// <param name="MaxMicroseconds">Maximum wall-clock microseconds (0 means unlimited).</param>
/// <param name="CancelToken">Optional cooperative cancellation token.</param>
public readonly record struct Budget(uint MaxLines = 0, uint MaxBytes = 0, ulong MaxMicroseconds = 0, CancelToken? CancelToken = null) {
	/// <summary>
	/// Unlimited, uncancellable execution budget.
	/// </summary>
	public static Budget Unlimited => default;

	internal SweetLineNative.SlBudget ToNative() {
		return new SweetLineNative.SlBudget {
			MaxLines = MaxLines,
			MaxBytes = MaxBytes,
			MaxMicroseconds = MaxMicroseconds,
			CancelFlag = CancelToken is not null ? CancelToken.Pointer : IntPtr.Zero
		};
	}
}

/// <summary>
/// Runtime configuration for <see cref="Analyzer"/> and <see cref="DocumentAnalyzer"/>.
/// </summary>
public readonly record struct AnalyzerConfig {
	/// <summary>Visual tab width in columns (values &lt;= 0 default to 4).</summary>
	public int TabSize { get; init; }
	/// <summary>Per-line truncation cap in UTF-8 bytes (0 disables truncation).</summary>
	public uint MaxLineBytes { get; init; }
	/// <summary>Oniguruma per-match backtracking retry limit (0 uses library default).</summary>
	public ulong RegexRetryLimit { get; init; }
	/// <summary>Number of preceding lines scanned for approximate viewport highlighting.</summary>
	public uint ApproximateLookback { get; init; }
	/// <summary>Whether structural indent guide analysis is enabled.</summary>
	public bool EnableIndentGuides { get; init; }
	/// <summary>Whether structural bracket pair analysis is enabled.</summary>
	public bool EnableBracketPairs { get; init; }

	/// <summary>
	/// Constructs an analyzer configuration with SweetLine default values.
	/// </summary>
	public AnalyzerConfig() : this(4, 16384, 100000, 64, true, true) {
	}

	/// <summary>
	/// Constructs an analyzer configuration with explicit settings.
	/// </summary>
	public AnalyzerConfig(int tabSize = 4, uint maxLineBytes = 16384, ulong regexRetryLimit = 100000,
		uint approximateLookback = 64, bool enableIndentGuides = true, bool enableBracketPairs = true) {
		TabSize = tabSize;
		MaxLineBytes = maxLineBytes;
		RegexRetryLimit = regexRetryLimit;
		ApproximateLookback = approximateLookback;
		EnableIndentGuides = enableIndentGuides;
		EnableBracketPairs = enableBracketPairs;
	}

	/// <summary>
	/// Default analyzer configuration matching SweetLine engine defaults.
	/// </summary>
	public static AnalyzerConfig Default => new();

	internal SweetLineNative.SlAnalyzerConfig ToNative() {
		return new SweetLineNative.SlAnalyzerConfig {
			TabSize = TabSize,
			MaxLineBytes = MaxLineBytes,
			RegexRetryLimit = RegexRetryLimit,
			ApproximateLookback = ApproximateLookback,
			EnableIndentGuides = EnableIndentGuides,
			EnableBracketPairs = EnableBracketPairs
		};
	}
}

/// <summary>
/// Static visual style entry with ARGB colors and font attribute flags.
/// </summary>
public readonly record struct Style {
	/// <summary>Bit flag for bold text.</summary>
	public const ushort BoldFlag = SweetLineNative.StyleBold;
	/// <summary>Bit flag for italic text.</summary>
	public const ushort ItalicFlag = SweetLineNative.StyleItalic;
	/// <summary>Bit flag for strikethrough text.</summary>
	public const ushort StrikethroughFlag = SweetLineNative.StyleStrikethrough;

	/// <summary>Foreground color in ARGB format (0 if unspecified).</summary>
	public int Foreground { get; init; }
	/// <summary>Background color in ARGB format (0 if unspecified).</summary>
	public int Background { get; init; }
	/// <summary>Bitmask of <see cref="BoldFlag"/>, <see cref="ItalicFlag"/>, and <see cref="StrikethroughFlag"/>.</summary>
	public ushort Flags { get; init; }

	/// <summary>True if bold font flag is set.</summary>
	public bool IsBold => (Flags & BoldFlag) != 0;
	/// <summary>True if italic font flag is set.</summary>
	public bool IsItalic => (Flags & ItalicFlag) != 0;
	/// <summary>True if strikethrough font flag is set.</summary>
	public bool IsStrikethrough => (Flags & StrikethroughFlag) != 0;

	/// <summary>
	/// Constructs a style entry.
	/// </summary>
	public Style(int foreground, int background, ushort flags = 0) {
		Foreground = foreground;
		Background = background;
		Flags = flags;
	}
}

/// <summary>
/// Static style palette attached to a compiled syntax.
/// </summary>
public sealed class StylePalette {
	private readonly Style[] _styles;

	/// <summary>True if the syntax was compiled with inline styles enabled.</summary>
	public bool HasInlineStyles { get; }
	/// <summary>Style definitions indexed by numeric style ID.</summary>
	public IReadOnlyList<Style> Styles => _styles;
	/// <summary>Total number of entries in the palette.</summary>
	public int Count => _styles.Length;

	/// <summary>
	/// Constructs a style palette.
	/// </summary>
	public StylePalette(Style[] styles, bool hasInlineStyles) {
		_styles = styles ?? [];
		HasInlineStyles = hasInlineStyles;
	}

	/// <summary>
	/// Looks up the inline <see cref="Style"/> for <paramref name="styleId"/>, or returns <c>default</c> if unavailable.
	/// </summary>
	public Style GetStyle(int styleId) {
		if (HasInlineStyles && (uint)styleId < (uint)_styles.Length) {
			return _styles[styleId];
		}

		return default;
	}
}

/// <summary>
/// Compact 12-byte highlight token span matching the native <c>sl_token_t</c> layout.
/// </summary>
[StructLayout(LayoutKind.Sequential)]
public readonly record struct Token {
	/// <summary>Starting column offset within the line in the requested <see cref="ColumnUnit"/>.</summary>
	public uint Start { get; }
	/// <summary>Token length within the line in the requested <see cref="ColumnUnit"/>.</summary>
	public uint Length { get; }
	/// <summary>Numeric style ID (0 means unstyled).</summary>
	public ushort StyleId { get; }
	/// <summary>Reserved token flags.</summary>
	public ushort Flags { get; }

	/// <summary>Exclusive ending column offset within the line.</summary>
	public uint End => Start + Length;

	/// <summary>
	/// Constructs a highlight token.
	/// </summary>
	public Token(uint start, uint length, ushort styleId, ushort flags = 0) {
		Start = start;
		Length = length;
		StyleId = styleId;
		Flags = flags;
	}
}

/// <summary>
/// Per-line slice metadata indexing into <see cref="HighlightResult.Tokens"/>.
/// </summary>
/// <param name="TokenOffset">Starting index in <see cref="HighlightResult.Tokens"/>.</param>
/// <param name="TokenCount">Number of contiguous tokens on this line.</param>
/// <param name="EndState">Interned lexical state/stack ID at the end of the line.</param>
/// <param name="Flags">Bitmask of line flags (such as <see cref="TruncatedFlag"/>).</param>
public readonly record struct LineEntry(uint TokenOffset, uint TokenCount, uint EndState, byte Flags = 0) {
	/// <summary>Flag bit indicating highlighting on this line was truncated by <see cref="AnalyzerConfig.MaxLineBytes"/>.</summary>
	public const byte TruncatedFlag = SweetLineNative.LineFlagTruncated;

	/// <summary>True if highlighting on this line was truncated by <see cref="AnalyzerConfig.MaxLineBytes"/>.</summary>
	public bool IsTruncated => (Flags & TruncatedFlag) != 0;
}

/// <summary>
/// Flat highlight output containing per-line descriptors and a contiguous token array.
/// </summary>
public sealed class HighlightResult {
	private readonly LineEntry[] _lines;
	private readonly Token[] _tokens;

	/// <summary>Zero-based starting line index represented by <c>Lines[0]</c>.</summary>
	public uint StartLine { get; }
	/// <summary>Total number of lines in the document at query time.</summary>
	public uint TotalLineCount { get; }
	/// <summary>Current exact lexical state frontier (exclusive line index).</summary>
	public uint ExactFrontierLine { get; }
	/// <summary>Column unit used for all token coordinates in this result.</summary>
	public ColumnUnit ColumnUnit { get; }
	/// <summary>Advance status encountered while satisfying this query.</summary>
	public AdvanceStatus Status { get; }
	/// <summary>True if tokens were produced using approximate lookback rather than exact state.</summary>
	public bool IsApproximate { get; }
	/// <summary>Per-line slice descriptors covering <c>[StartLine, StartLine + Lines.Count)</c>.</summary>
	public IReadOnlyList<LineEntry> Lines => _lines;
	/// <summary>Contiguous flat token list referenced by <see cref="LineEntry"/>.</summary>
	public IReadOnlyList<Token> Tokens => _tokens;
	/// <summary>Total number of tokens across all lines in this result.</summary>
	public int SpanCount => _tokens.Length;

	/// <summary>
	/// Constructs a highlight result.
	/// </summary>
	public HighlightResult(uint startLine, uint totalLineCount, uint exactFrontierLine, ColumnUnit columnUnit,
		AdvanceStatus status, bool isApproximate, LineEntry[] lines, Token[] tokens) {
		StartLine = startLine;
		TotalLineCount = totalLineCount;
		ExactFrontierLine = exactFrontierLine;
		ColumnUnit = columnUnit;
		Status = status;
		IsApproximate = isApproximate;
		_lines = lines ?? [];
		_tokens = tokens ?? [];
	}

	/// <summary>
	/// Creates an empty highlight result.
	/// </summary>
	public static HighlightResult Empty(ColumnUnit columnUnit = ColumnUnit.Utf16CodeUnits) {
		return new HighlightResult(0, 0, 0, columnUnit, AdvanceStatus.Complete, false, [], []);
	}

	/// <summary>
	/// Returns a zero-copy span over the tokens belonging to <paramref name="relativeLine"/>.
	/// </summary>
	/// <param name="relativeLine">Zero-based index into <see cref="Lines"/>.</param>
	public ReadOnlySpan<Token> GetLineTokens(int relativeLine) {
		if ((uint)relativeLine >= (uint)_lines.Length) {
			throw new ArgumentOutOfRangeException(nameof(relativeLine));
		}

		LineEntry entry = _lines[relativeLine];
		if (entry.TokenCount == 0) {
			return ReadOnlySpan<Token>.Empty;
		}

		return _tokens.AsSpan((int)entry.TokenOffset, (int)entry.TokenCount);
	}
}

/// <summary>
/// Single-line stateless highlight analysis output.
/// </summary>
public sealed class LineAnalyzeResult {
	private readonly Token[] _tokens;

	/// <summary>Highlight tokens produced for the analyzed line.</summary>
	public IReadOnlyList<Token> Tokens => _tokens;
	/// <summary>Zero-copy span over the analyzed line's tokens.</summary>
	public ReadOnlySpan<Token> TokenSpan => _tokens;
	/// <summary>Lexical state ID at the end of the line (pass as <c>startState</c> for the next line).</summary>
	public uint EndState { get; }
	/// <summary>True if line highlighting was truncated by line-length safety limits.</summary>
	public bool IsTruncated { get; }

	/// <summary>
	/// Constructs a single-line analysis result.
	/// </summary>
	public LineAnalyzeResult(Token[] tokens, uint endState, bool isTruncated) {
		_tokens = tokens ?? [];
		EndState = endState;
		IsTruncated = isTruncated;
	}
}

/// <summary>
/// Summary output from <see cref="Analyzer.ApplyEdit"/> or <see cref="Analyzer.ApplyEdits"/>.
/// </summary>
/// <param name="Converged">True if lexical states converged into the cached tail or reached EOF.</param>
/// <param name="DirtyStartLine">Zero-based first dirty line.</param>
/// <param name="DirtyLineCount">Number of dirty lines.</param>
/// <param name="ExactFrontierLine">Current exact lexical frontier (exclusive line index).</param>
public readonly record struct EditResult(bool Converged, uint DirtyStartLine, uint DirtyLineCount, uint ExactFrontierLine);

/// <summary>
/// Progress output from <see cref="Analyzer.AdvanceHighlight"/> and <see cref="Analyzer.AdvanceStructure"/>.
/// </summary>
/// <param name="Status">Completion status of advancement.</param>
/// <param name="ExactFrontierLine">Updated exact frontier (exclusive line index).</param>
/// <param name="ProcessedLines">Number of lines processed during this call.</param>
/// <param name="HasStateChange">True if any cached state changed during advancement.</param>
/// <param name="ChangedStartLine">First line whose cached state changed (valid when <paramref name="HasStateChange"/> is true).</param>
/// <param name="ChangedLineCount">Number of lines with changed state (valid when <paramref name="HasStateChange"/> is true).</param>
public readonly record struct AdvanceResult(AdvanceStatus Status, uint ExactFrontierLine, uint ProcessedLines,
	bool HasStateChange, uint ChangedStartLine, uint ChangedLineCount);

/// <summary>
/// Structural scope transition state of a line for indent guide analysis.
/// </summary>
public enum ScopeState {
	/// <summary>Line opens a scope block.</summary>
	Start = 0,
	/// <summary>Line closes a scope block.</summary>
	End = 1,
	/// <summary>Regular content line inside the current scope depth.</summary>
	Content = 2
}

/// <summary>
/// Per-line scope nesting and indentation metadata.
/// </summary>
/// <param name="NestingLevel">Active scope nesting depth.</param>
/// <param name="ScopeState">Scope transition state of this line.</param>
/// <param name="ScopeColumn">Column of the scope marker (0 for content lines).</param>
/// <param name="IndentLevel">Leading visual indentation level.</param>
public readonly record struct LineScopeState(int NestingLevel, ScopeState ScopeState, int ScopeColumn, int IndentLevel);

/// <summary>
/// Branch keyword anchor (such as <c>else</c>, <c>elif</c>, or <c>case</c>) attached to an indent guide line.
/// </summary>
/// <param name="Line">Zero-based line index of the branch keyword.</param>
/// <param name="Column">Zero-based column offset of the branch keyword.</param>
public readonly record struct BranchPoint(int Line, int Column);

/// <summary>
/// Vertical indent guide segment spanning a document or visible line slice.
/// </summary>
public sealed class IndentGuideLine {
	private readonly BranchPoint[] _branches;

	/// <summary>Guide column offset.</summary>
	public int Column { get; }
	/// <summary>Inclusive starting line within the queried range.</summary>
	public int StartLine { get; }
	/// <summary>Inclusive ending line within the queried range.</summary>
	public int EndLine { get; }
	/// <summary>Nesting level of this guide (0 is outermost).</summary>
	public int NestingLevel { get; }
	/// <summary>Matching scope rule ID, or -1 for pure-indentation fallback guides.</summary>
	public int ScopeRuleId { get; }
	/// <summary>True if the scope opened before the queried slice start.</summary>
	public bool ContinuesBefore { get; }
	/// <summary>True if the scope remains open past the queried slice end.</summary>
	public bool ContinuesAfter { get; }
	/// <summary>Visible branch points attached to this guide.</summary>
	public IReadOnlyList<BranchPoint> Branches => _branches;

	/// <summary>
	/// Constructs an indent guide segment.
	/// </summary>
	public IndentGuideLine(int column, int startLine, int endLine, int nestingLevel, int scopeRuleId,
		bool continuesBefore, bool continuesAfter, BranchPoint[]? branches = null) {
		Column = column;
		StartLine = startLine;
		EndLine = endLine;
		NestingLevel = nestingLevel;
		ScopeRuleId = scopeRuleId;
		ContinuesBefore = continuesBefore;
		ContinuesAfter = continuesAfter;
		_branches = branches ?? [];
	}
}

/// <summary>
/// Indent guide analysis output for a document or visible line slice.
/// </summary>
public sealed class IndentGuideResult {
	private readonly IndentGuideLine[] _guideLines;
	private readonly LineScopeState[] _lineStates;

	/// <summary>Zero-based starting line of the queried slice.</summary>
	public uint StartLine { get; }
	/// <summary>Total number of lines in the document at query time.</summary>
	public uint TotalLineCount { get; }
	/// <summary>Vertical indent guide segments intersecting the queried slice.</summary>
	public IReadOnlyList<IndentGuideLine> GuideLines => _guideLines;
	/// <summary>Per-line scope states covering <c>[StartLine, StartLine + LineStates.Count)</c>.</summary>
	public IReadOnlyList<LineScopeState> LineStates => _lineStates;

	/// <summary>
	/// Constructs an indent guide analysis result.
	/// </summary>
	public IndentGuideResult(uint startLine, uint totalLineCount, IndentGuideLine[]? guideLines = null, LineScopeState[]? lineStates = null) {
		StartLine = startLine;
		TotalLineCount = totalLineCount;
		_guideLines = guideLines ?? [];
		_lineStates = lineStates ?? [];
	}

	/// <summary>
	/// Creates an empty indent guide result.
	/// </summary>
	public static IndentGuideResult Empty() => new(0, 0, [], []);
}

/// <summary>
/// Direction of a bracket token.
/// </summary>
public enum BracketKind {
	/// <summary>Opening bracket marker (for example <c>(</c>, <c>[</c>, <c>{</c>).</summary>
	Open = 0,
	/// <summary>Closing bracket marker (for example <c>)</c>, <c>]</c>, <c>}</c>).</summary>
	Close = 1
}

/// <summary>
/// Match resolution state of a bracket token.
/// </summary>
public enum BracketMatchState {
	/// <summary>Matching partner bracket was located and <see cref="BracketToken.PartnerRange"/> is valid.</summary>
	Matched = 0,
	/// <summary>No matching partner exists in the document.</summary>
	Unmatched = 1,
	/// <summary>Partner search stopped before EOF due to budget or cancellation.</summary>
	Unknown = 2
}

/// <summary>
/// Single resolved bracket token with nesting depth and optional partner range.
/// </summary>
public sealed class BracketToken {
	/// <summary>Position range of this bracket token.</summary>
	public TextRange Range { get; }
	/// <summary>Position range of the matching partner bracket when <see cref="State"/> is <see cref="BracketMatchState.Matched"/>.</summary>
	public TextRange? PartnerRange { get; }
	/// <summary>Zero-based bracket nesting depth.</summary>
	public int Depth { get; }
	/// <summary>Opening or closing direction.</summary>
	public BracketKind Kind { get; }
	/// <summary>Match resolution state.</summary>
	public BracketMatchState State { get; }

	/// <summary>
	/// Constructs a bracket token.
	/// </summary>
	public BracketToken(TextRange range, TextRange? partnerRange, int depth, BracketKind kind, BracketMatchState state) {
		Range = range;
		PartnerRange = partnerRange;
		Depth = depth;
		Kind = kind;
		State = state;
	}
}

/// <summary>
/// Ordered bracket tokens occurring on a single line.
/// </summary>
public sealed class LineBrackets {
	private readonly BracketToken[] _tokens;

	/// <summary>Bracket tokens on this line from left to right.</summary>
	public IReadOnlyList<BracketToken> Tokens => _tokens;

	/// <summary>
	/// Constructs a line bracket collection.
	/// </summary>
	public LineBrackets(BracketToken[]? tokens = null) {
		_tokens = tokens ?? [];
	}
}

/// <summary>
/// Bracket pair analysis output for a document or visible line slice.
/// </summary>
public sealed class BracketResult {
	private readonly LineBrackets[] _lines;

	/// <summary>Zero-based starting line of the queried slice.</summary>
	public uint StartLine { get; }
	/// <summary>Total number of lines in the document at query time.</summary>
	public uint TotalLineCount { get; }
	/// <summary>Per-line bracket lists covering <c>[StartLine, StartLine + Lines.Count)</c>.</summary>
	public IReadOnlyList<LineBrackets> Lines => _lines;

	/// <summary>
	/// Constructs a bracket pair analysis result.
	/// </summary>
	public BracketResult(uint startLine, uint totalLineCount, LineBrackets[]? lines = null) {
		StartLine = startLine;
		TotalLineCount = totalLineCount;
		_lines = lines ?? [];
	}

	/// <summary>
	/// Creates an empty bracket result.
	/// </summary>
	public static BracketResult Empty() => new(0, 0, []);
}

/// <summary>
/// Matched bracket pair coordinates returned by <see cref="Analyzer.FindMatchingBracket"/>.
/// </summary>
/// <param name="Self">Range of the queried bracket.</param>
/// <param name="Partner">Range of the matching partner bracket.</param>
public readonly record struct BracketMatch(TextRange Self, TextRange Partner) {
	/// <summary>Line of the queried bracket.</summary>
	public uint SelfLine => Self.Start.Line;
	/// <summary>Starting column of the queried bracket.</summary>
	public uint SelfColumn => Self.Start.Column;
	/// <summary>Length of the queried bracket in the requested column unit.</summary>
	public uint SelfLength => Self.End.Column - Self.Start.Column;
	/// <summary>Line of the matching partner bracket.</summary>
	public uint PartnerLine => Partner.Start.Line;
	/// <summary>Starting column of the matching partner bracket.</summary>
	public uint PartnerColumn => Partner.Start.Column;
	/// <summary>Length of the matching partner bracket in the requested column unit.</summary>
	public uint PartnerLength => Partner.End.Column - Partner.Start.Column;
}

/// <summary>
/// Exception thrown when syntax rule compilation fails.
/// </summary>
public sealed class SyntaxCompileError : Exception {
	/// <summary>Operation succeeded.</summary>
	public const int Ok = 0;
	/// <summary>Null or invalid opaque handle.</summary>
	public const int ErrInvalidHandle = 1;
	/// <summary>Null or invalid input argument.</summary>
	public const int ErrInvalidArg = 2;
	/// <summary>Requested syntax name or file route was not found.</summary>
	public const int ErrSyntaxNotFound = 3;
	/// <summary>Caller-supplied output buffer is too small.</summary>
	public const int ErrBufferTooSmall = 4;
	/// <summary>Required JSON property is missing during syntax compilation.</summary>
	public const int ErrJsonPropertyMissed = -1;
	/// <summary>JSON property has an invalid type or value.</summary>
	public const int ErrJsonPropertyInvalid = -2;
	/// <summary>Regular expression failed to compile.</summary>
	public const int ErrPatternInvalid = -3;
	/// <summary>State definition or import context is invalid.</summary>
	public const int ErrStateInvalid = -4;
	/// <summary>Input text is not valid JSON.</summary>
	public const int ErrJsonInvalid = -5;
	/// <summary>Syntax file path does not exist.</summary>
	public const int ErrFileNotExists = -6;
	/// <summary>Syntax file is empty or unreadable.</summary>
	public const int ErrFileInvalid = -7;
	/// <summary>Imported syntax was not found in the engine.</summary>
	public const int ErrImportSyntaxNotFound = -8;
	/// <summary>Referenced lexical state does not exist.</summary>
	public const int ErrStateReferenceNotFound = -9;
	/// <summary>Referenced inline style is missing from <c>styles[]</c>.</summary>
	public const int ErrInlineStyleRefNotFound = -10;

	/// <summary>Native <c>sl_error_t</c> error code.</summary>
	public int ErrorCode { get; }

	/// <summary>
	/// Constructs a syntax compilation exception.
	/// </summary>
	public SyntaxCompileError(int errorCode, string? message)
		: base(string.IsNullOrEmpty(message) ? $"Syntax compile error ({errorCode})." : message) {
		ErrorCode = errorCode;
	}
}
