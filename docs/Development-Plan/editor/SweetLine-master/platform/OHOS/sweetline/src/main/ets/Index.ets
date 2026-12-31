import lib from 'libsweetline.so';

export namespace sweetline {

  interface NativeSyntaxCompileErrorShape {
    name?: string;
    errorCode?: number;
    message?: string;
  }

  function normalizeSyntaxCompileError(error: Object): Error {
    if (error instanceof SyntaxCompileError) {
      return error;
    }
    const nativeError = error as NativeSyntaxCompileErrorShape;
    if (nativeError.name === 'SyntaxCompileError' && typeof nativeError.errorCode === 'number') {
      const message = error instanceof Error ? error.message : (nativeError.message ?? `${error}`);
      return new SyntaxCompileError(nativeError.errorCode, message);
    }
    if (error instanceof Error) {
      return error;
    }
    return new Error(`${error}`);
  }

  function withSyntaxCompileError<T>(block: () => T): T {
    try {
      return block();
    } catch (error) {
      throw normalizeSyntaxCompileError(error as Object);
    }
  }

  /**
   * Column coordinate encoding used for tokens, brackets, and document edits.
   */
  export enum ColumnUnit {
    /**
     * UTF-8 byte offset within the line.
     */
    UTF8_BYTES = 0,
    /**
     * Unicode scalar value (code point) offset within the line.
     */
    UTF8_CODEPOINTS = 1,
    /**
     * UTF-16 code unit offset within the line (matches ArkTS/JavaScript string indices).
     */
    UTF16_CODE_UNITS = 2
  }

  /**
   * Completion status of a budgeted or cancellable incremental analysis call.
   */
  export enum AdvanceStatus {
    /**
     * Requested target was fully analyzed.
     */
    COMPLETE = 0,
    /**
     * Stopped early because the line, byte, or time budget was exhausted.
     */
    BUDGET_EXCEEDED = 1,
    /**
     * Stopped early because cancellation was requested.
     */
    CANCELLED = 2
  }

  /**
   * Highlight accuracy mode when querying a viewport beyond the exact lexical frontier.
   */
  export enum HighlightMode {
    /**
     * Strictly advance the exact lexical frontier through the viewport end (subject to budget).
     */
    EXACT = 0,
    /**
     * Immediately approximate via local lookback if the exact frontier is behind.
     */
    APPROXIMATE = 1
  }

  /**
   * Structural scope transition state of a line for indent guide analysis.
   */
  export enum ScopeState {
    /**
     * Line opens a scope block.
     */
    START = 0,
    /**
     * Line closes a scope block.
     */
    END = 1,
    /**
     * Regular content line inside the current scope depth.
     */
    CONTENT = 2
  }

  /**
   * Direction of a bracket token.
   */
  export enum BracketKind {
    /**
     * Opening bracket marker (such as `(`, `[`, `{`).
     */
    OPEN = 0,
    /**
     * Closing bracket marker (such as `)`, `]`, `}`).
     */
    CLOSE = 1
  }

  /**
   * Match resolution state of a bracket token.
   */
  export enum BracketMatchState {
    /**
     * Matching partner bracket was located and partnerRange is valid.
     */
    MATCHED = 0,
    /**
     * No matching partner exists anywhere in the document.
     */
    UNMATCHED = 1,
    /**
     * Search stopped before EOF due to budget or cancellation.
     */
    UNKNOWN = 2
  }

  /**
   * Zero-based (line, column) position within a document.
   */
  export class Position {
    /**
     * Zero-based line index.
     */
    public line: number = 0;
    /**
     * Zero-based column offset within the line in the requested ColumnUnit.
     */
    public column: number = 0;

    /**
     * Construct a document position.
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     */
    public constructor(line: number = 0, column: number = 0) {
      this.line = line;
      this.column = column;
    }
  }

  /**
   * Text range defined by start and end positions.
   */
  export class TextRange {
    /**
     * Inclusive start position.
     */
    public start: Position = new Position();
    /**
     * End position (exclusive for half-open ranges such as patches and tokens).
     */
    public end: Position = new Position();

    /**
     * Construct a text range.
     * @param start Start position.
     * @param end End position.
     */
    public constructor(start: Position = new Position(), end: Position = new Position()) {
      this.start = start;
      this.end = end;
    }

    /**
     * Check whether a position falls within [start, end] (inclusive).
     * @param pos Position to test.
     * @returns True if pos lies within this range.
     */
    public contains(pos: Position): boolean {
      const afterStart = pos.line > this.start.line
        || (pos.line === this.start.line && pos.column >= this.start.column);
      const beforeEnd = pos.line < this.end.line
        || (pos.line === this.end.line && pos.column <= this.end.column);
      return afterStart && beforeEnd;
    }
  }

  /**
   * Zero-based line range `[startLine, startLine + lineCount)`.
   */
  export class LineRange {
    /**
     * Zero-based index of the first line.
     */
    public startLine: number = 0;
    /**
     * Number of lines in the range.
     */
    public lineCount: number = 0;

    /**
     * Construct a line range.
     * @param startLine Zero-based starting line index.
     * @param lineCount Number of lines in the range.
     */
    public constructor(startLine: number = 0, lineCount: number = 0) {
      this.startLine = startLine;
      this.lineCount = lineCount;
    }
  }

  /**
   * Lightweight line-topology edit descriptor notified after host buffer mutation.
   */
  export class LineEdit {
    /**
     * Inclusive zero-based index of the first affected line.
     */
    public startLine: number = 0;
    /**
     * Inclusive zero-based index of the last affected line before the edit.
     */
    public oldEndLine: number = 0;
    /**
     * Inclusive zero-based index of the last affected line after the edit.
     */
    public newEndLine: number = 0;

    /**
     * Construct a line edit descriptor.
     * @param startLine First affected line index.
     * @param oldEndLine Last affected line index before the edit.
     * @param newEndLine Last affected line index after the edit.
     */
    public constructor(startLine: number = 0, oldEndLine: number = 0, newEndLine: number = 0) {
      this.startLine = startLine;
      this.oldEndLine = oldEndLine;
      this.newEndLine = newEndLine;
    }
  }

  /**
   * Cooperative line, byte, and wall-clock time budget for incremental analysis.
   */
  export class Budget {
    /**
     * Maximum number of lines to process (0 means unlimited).
     */
    public maxLines: number = 0;
    /**
     * Maximum number of UTF-8 bytes to process (0 means unlimited).
     */
    public maxBytes: number = 0;
    /**
     * Maximum wall-clock duration in microseconds (0 means unlimited).
     */
    public maxMicroseconds: number = 0;
    /**
     * Cooperative cancellation flag; true stops work immediately.
     */
    public cancelled: boolean = false;

    /**
     * Construct an incremental analysis budget.
     * @param maxLines Maximum lines to process (0 = unlimited).
     * @param maxBytes Maximum UTF-8 bytes to process (0 = unlimited).
     * @param maxMicroseconds Maximum duration in microseconds (0 = unlimited).
     * @param cancelled Whether execution is already cancelled.
     */
    public constructor(maxLines: number = 0, maxBytes: number = 0, maxMicroseconds: number = 0,
                       cancelled: boolean = false) {
      this.maxLines = maxLines;
      this.maxBytes = maxBytes;
      this.maxMicroseconds = maxMicroseconds;
      this.cancelled = cancelled;
    }
  }

  /**
   * Runtime configuration for Analyzer and DocumentAnalyzer.
   */
  export class AnalyzerConfig {
    /**
     * Visual tab width in columns for indent guide calculations.
     */
    public tabSize: number = 4;
    /**
     * Per-line safety truncation threshold in UTF-8 bytes (0 disables truncation).
     */
    public maxLineBytes: number = 16384;
    /**
     * Oniguruma per-match backtracking retry limit (0 uses library default).
     */
    public regexRetryLimit: number = 100000;
    /**
     * Number of preceding lines scanned when approximating unreached viewports.
     */
    public approximateLookback: number = 64;
    /**
     * Enable structural indent guide analysis.
     */
    public enableIndentGuides: boolean = true;
    /**
     * Enable structural bracket pair analysis.
     */
    public enableBracketPairs: boolean = true;

    /**
     * Construct an analyzer configuration with default values.
     * @param tabSize Visual tab width in columns (default 4).
     * @param maxLineBytes Per-line byte truncation limit (default 16384).
     * @param regexRetryLimit Oniguruma regex retry cap (default 100000).
     * @param approximateLookback Lookback lines for approximate highlighting (default 64).
     * @param enableIndentGuides Enable indent guide tracking (default true).
     * @param enableBracketPairs Enable bracket pair tracking (default true).
     */
    public constructor(tabSize: number = 4, maxLineBytes: number = 16384, regexRetryLimit: number = 100000,
                       approximateLookback: number = 64, enableIndentGuides: boolean = true,
                       enableBracketPairs: boolean = true) {
      this.tabSize = tabSize;
      this.maxLineBytes = maxLineBytes;
      this.regexRetryLimit = regexRetryLimit;
      this.approximateLookback = approximateLookback;
      this.enableIndentGuides = enableIndentGuides;
      this.enableBracketPairs = enableBracketPairs;
    }
  }

  /**
   * Static visual style definition (ARGB colors and font attribute bit flags).
   */
  export class Style {
    /**
     * Bold font bit flag for Style.flags.
     */
    public static readonly FLAG_BOLD: number = 1;
    /**
     * Italic font bit flag for Style.flags.
     */
    public static readonly FLAG_ITALIC: number = 1 << 1;
    /**
     * Strikethrough font bit flag for Style.flags.
     */
    public static readonly FLAG_STRIKETHROUGH: number = 1 << 2;

    /**
     * Foreground color in 0xAARRGGBB format (0 means unspecified).
     */
    public foreground: number = 0;
    /**
     * Background color in 0xAARRGGBB format (0 means unspecified).
     */
    public background: number = 0;
    /**
     * Bitmask of FLAG_BOLD, FLAG_ITALIC, and FLAG_STRIKETHROUGH.
     */
    public flags: number = 0;

    /**
     * Construct a style entry.
     * @param foreground Foreground ARGB color.
     * @param background Background ARGB color.
     * @param flags Bitmask of style attribute flags.
     */
    public constructor(foreground: number = 0, background: number = 0, flags: number = 0) {
      this.foreground = foreground;
      this.background = background;
      this.flags = flags;
    }

    /**
     * Check whether the bold flag is set.
     * @returns True if bold is enabled.
     */
    public isBold(): boolean {
      return (this.flags & Style.FLAG_BOLD) !== 0;
    }

    /**
     * Check whether the italic flag is set.
     * @returns True if italic is enabled.
     */
    public isItalic(): boolean {
      return (this.flags & Style.FLAG_ITALIC) !== 0;
    }

    /**
     * Check whether the strikethrough flag is set.
     * @returns True if strikethrough is enabled.
     */
    public isStrikethrough(): boolean {
      return (this.flags & Style.FLAG_STRIKETHROUGH) !== 0;
    }
  }

  /**
   * Static style table attached to a compiled syntax.
   */
  export class StylePalette {
    /**
     * Style names indexed by styleId (index 0 is always "default").
     */
    public names: Array<string> = [];
    /**
     * Inline style definitions indexed by styleId when hasInlineStyles is true.
     */
    public styles: Array<Style> = [];
    /**
     * True if the syntax was compiled with inline styles enabled.
     */
    public hasInlineStyles: boolean = false;

    /**
     * Construct a style palette.
     * @param names Style names indexed by styleId.
     * @param styles Inline style definitions indexed by styleId.
     * @param hasInlineStyles Whether inline styles are populated.
     */
    public constructor(names: Array<string> = [], styles: Array<Style> = [], hasInlineStyles: boolean = false) {
      this.names = names;
      this.styles = styles;
      this.hasInlineStyles = hasInlineStyles;
    }

    /**
     * Look up the registered style name for a style ID.
     * @param styleId Numeric style ID emitted in Token.styleId.
     * @returns Registered style name, or "default" if out of range.
     */
    public styleName(styleId: number): string {
      if (styleId >= 0 && styleId < this.names.length) {
        return this.names[styleId];
      }
      return 'default';
    }

    /**
     * Look up the inline Style definition for a style ID.
     * @param styleId Numeric style ID emitted in Token.styleId.
     * @returns Inline Style definition, or a zero-initialized Style if unavailable.
     */
    public style(styleId: number): Style {
      if (this.hasInlineStyles && styleId >= 0 && styleId < this.styles.length) {
        return this.styles[styleId];
      }
      return new Style();
    }
  }

  /**
   * Compact highlight token span within a single line.
   */
  export class Token {
    /**
     * Starting column offset within the line in the requested ColumnUnit.
     */
    public start: number = 0;
    /**
     * Token length within the line in the requested ColumnUnit.
     */
    public length: number = 0;
    /**
     * Numeric style ID (0 means unstyled; non-zero indexes into StylePalette or host theme).
     */
    public styleId: number = 0;
    /**
     * Reserved token flags.
     */
    public flags: number = 0;

    /**
     * Construct a highlight token.
     * @param start Starting column offset within the line.
     * @param length Token length within the line.
     * @param styleId Numeric style ID.
     * @param flags Reserved bit flags.
     */
    public constructor(start: number = 0, length: number = 0, styleId: number = 0, flags: number = 0) {
      this.start = start;
      this.length = length;
      this.styleId = styleId;
      this.flags = flags;
    }
  }

  /**
   * Per-line index metadata stored inside HighlightResult.
   */
  export class LineEntry {
    /**
     * Bit flag indicating the line exceeded AnalyzerConfig.maxLineBytes and was truncated.
     */
    public static readonly FLAG_TRUNCATED: number = 1;

    /**
     * Starting index into HighlightResult.tokens for this line.
     */
    public tokenOffset: number = 0;
    /**
     * Number of contiguous tokens belonging to this line.
     */
    public tokenCount: number = 0;
    /**
     * Interned lexical state/stack ID at the end of this line.
     */
    public endState: number = 0;
    /**
     * Bitmask of line flags (such as FLAG_TRUNCATED).
     */
    public flags: number = 0;

    /**
     * Construct a per-line entry descriptor.
     * @param tokenOffset Starting index in HighlightResult.tokens.
     * @param tokenCount Number of tokens on this line.
     * @param endState Lexical end-state ID.
     * @param flags Bitmask of line flags.
     */
    public constructor(tokenOffset: number = 0, tokenCount: number = 0, endState: number = 0, flags: number = 0) {
      this.tokenOffset = tokenOffset;
      this.tokenCount = tokenCount;
      this.endState = endState;
      this.flags = flags;
    }

    /**
     * Check whether highlighting on this line was truncated by maxLineBytes.
     * @returns True if truncated.
     */
    public isTruncated(): boolean {
      return (this.flags & LineEntry.FLAG_TRUNCATED) !== 0;
    }
  }

  /**
   * Flat highlight result containing per-line slice descriptors and contiguous tokens.
   */
  export class HighlightResult {
    /**
     * Zero-based starting line index represented by lines[0].
     */
    public startLine: number = 0;
    /**
     * Total line count of the document at query time.
     */
    public totalLineCount: number = 0;
    /**
     * Exact lexical state frontier (exclusive) at query completion.
     */
    public exactFrontierLine: number = 0;
    /**
     * Column encoding used by all tokens in this result.
     */
    public columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS;
    /**
     * Advance status encountered while satisfying this query.
     */
    public status: AdvanceStatus = AdvanceStatus.COMPLETE;
    /**
     * True if tokens were produced via local lookback approximation rather than exact state.
     */
    public isApproximate: boolean = false;
    /**
     * Per-line token slice descriptors covering `[startLine, startLine + lines.length)`.
     */
    public lines: Array<LineEntry> = [];
    /**
     * Contiguous flat array of tokens referenced by LineEntry.tokenOffset and LineEntry.tokenCount.
     */
    public tokens: Array<Token> = [];

    /**
     * Return the total number of tokens across all lines in this result.
     * @returns Total token count.
     */
    public spanCount(): number {
      return this.tokens.length;
    }

    /**
     * Return the tokens belonging to a relative line index within this result.
     * @param relativeLine Zero-based offset into lines (`0 .. lines.length - 1`).
     * @returns Array of tokens for that line.
     */
    public tokensOfLine(relativeLine: number): Array<Token> {
      if (relativeLine < 0 || relativeLine >= this.lines.length) {
        return [];
      }
      const entry = this.lines[relativeLine];
      if (entry.tokenCount <= 0) {
        return [];
      }
      return this.tokens.slice(entry.tokenOffset, entry.tokenOffset + entry.tokenCount);
    }
  }

  /**
   * Result of analyzing a single line with Engine.analyzeLine().
   */
  export class LineAnalyzeResult {
    /**
     * Highlight tokens matched on the analyzed line.
     */
    public tokens: Array<Token> = [];
    /**
     * Lexical state/stack ID at the end of the analyzed line.
     */
    public endState: number = 0;
    /**
     * Bitmask of line flags (such as LineEntry.FLAG_TRUNCATED).
     */
    public flags: number = 0;

    /**
     * Construct a single-line analysis result.
     * @param tokens Matched tokens on the line.
     * @param endState Lexical end-state ID.
     * @param flags Line flags bitmask.
     */
    public constructor(tokens: Array<Token> = [], endState: number = 0, flags: number = 0) {
      this.tokens = tokens;
      this.endState = endState;
      this.flags = flags;
    }

    /**
     * Check whether highlighting on this line was truncated by maxLineBytes.
     * @returns True if truncated.
     */
    public isTruncated(): boolean {
      return (this.flags & LineEntry.FLAG_TRUNCATED) !== 0;
    }
  }

  /**
   * Summary returned from Analyzer.applyEdits() and Analyzer.applyEdit().
   */
  export class EditResult {
    /**
     * True if lexical state converged back into the cached reusable tail or reached EOF.
     */
    public converged: boolean = false;
    /**
     * Zero-based first line whose highlight may have changed.
     */
    public dirtyStartLine: number = 0;
    /**
     * Number of lines whose highlight may have changed.
     */
    public dirtyLineCount: number = 0;
    /**
     * Current exact lexical frontier (exclusive line index).
     */
    public exactFrontierLine: number = 0;

    /**
     * Construct an edit result summary.
     * @param converged Whether lexical states converged.
     * @param dirtyStartLine First potentially dirty line.
     * @param dirtyLineCount Number of potentially dirty lines.
     * @param exactFrontierLine Current exact lexical frontier (exclusive).
     */
    public constructor(converged: boolean = false, dirtyStartLine: number = 0,
                       dirtyLineCount: number = 0, exactFrontierLine: number = 0) {
      this.converged = converged;
      this.dirtyStartLine = dirtyStartLine;
      this.dirtyLineCount = dirtyLineCount;
      this.exactFrontierLine = exactFrontierLine;
    }
  }

  /**
   * Progress summary returned from Analyzer.advanceHighlight() and Analyzer.advanceStructure().
   */
  export class AdvanceResult {
    /**
     * Completion status (COMPLETE, BUDGET_EXCEEDED, or CANCELLED).
     */
    public status: AdvanceStatus = AdvanceStatus.COMPLETE;
    /**
     * Updated exact frontier (exclusive line index).
     */
    public exactFrontierLine: number = 0;
    /**
     * Number of lines processed during this call.
     */
    public processedLines: number = 0;
    /**
     * True if any previously cached line state changed during advancement.
     */
    public hasStateChange: boolean = false;
    /**
     * First line whose cached state changed (valid when hasStateChange is true).
     */
    public changedStartLine: number = 0;
    /**
     * Number of lines in the changed state span (valid when hasStateChange is true).
     */
    public changedLineCount: number = 0;

    /**
     * Construct an advancement progress summary.
     * @param status Completion status.
     * @param exactFrontierLine Updated exact frontier.
     * @param processedLines Number of lines processed.
     * @param hasStateChange Whether any cached line state changed.
     * @param changedStartLine First changed line index.
     * @param changedLineCount Number of changed lines.
     */
    public constructor(status: AdvanceStatus = AdvanceStatus.COMPLETE, exactFrontierLine: number = 0,
                       processedLines: number = 0, hasStateChange: boolean = false,
                       changedStartLine: number = 0, changedLineCount: number = 0) {
      this.status = status;
      this.exactFrontierLine = exactFrontierLine;
      this.processedLines = processedLines;
      this.hasStateChange = hasStateChange;
      this.changedStartLine = changedStartLine;
      this.changedLineCount = changedLineCount;
    }
  }

  /**
   * Per-line scope nesting and indentation metadata.
   */
  export class LineScopeState {
    /**
     * Active scope nesting depth.
     */
    public nestingLevel: number = 0;
    /**
     * Scope transition state of this line.
     */
    public scopeState: ScopeState = ScopeState.CONTENT;
    /**
     * Column where the scope start/end marker occurs (0 for CONTENT lines).
     */
    public scopeColumn: number = 0;
    /**
     * Leading visual indentation level (leading whitespace columns divided by tabSize).
     */
    public indentLevel: number = 0;

    /**
     * Construct a line scope state.
     * @param nestingLevel Active scope nesting depth.
     * @param scopeState Scope transition state.
     * @param scopeColumn Column of the scope marker.
     * @param indentLevel Leading indentation level.
     */
    public constructor(nestingLevel: number = 0, scopeState: ScopeState = ScopeState.CONTENT,
                       scopeColumn: number = 0, indentLevel: number = 0) {
      this.nestingLevel = nestingLevel;
      this.scopeState = scopeState;
      this.scopeColumn = scopeColumn;
      this.indentLevel = indentLevel;
    }
  }

  /**
   * Branch keyword anchor (such as `else`, `elif`, `case`) attached to an indent guide line.
   */
  export class BranchPoint {
    /**
     * Zero-based line index of the branch keyword.
     */
    public line: number = 0;
    /**
     * Zero-based column of the branch keyword.
     */
    public column: number = 0;

    /**
     * Construct a branch point.
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     */
    public constructor(line: number = 0, column: number = 0) {
      this.line = line;
      this.column = column;
    }
  }

  /**
   * Vertical indent guide segment spanning a visible or full line range.
   */
  export class IndentGuideLine {
    /**
     * Guide column offset.
     */
    public column: number = 0;
    /**
     * Inclusive starting line within the queried range.
     */
    public startLine: number = 0;
    /**
     * Inclusive ending line within the queried range.
     */
    public endLine: number = 0;
    /**
     * Nesting level of this guide (0 = outermost).
     */
    public nestingLevel: number = 0;
    /**
     * Matching ScopeRule ID, or -1 for pure-indentation fallback guides.
     */
    public scopeRuleId: number = -1;
    /**
     * True if the scope opened before the queried startLine.
     */
    public continuesBefore: boolean = false;
    /**
     * True if the scope remains open beyond the queried end line.
     */
    public continuesAfter: boolean = false;
    /**
     * Visible branch points belonging to this scope.
     */
    public branches: Array<BranchPoint> = [];

    /**
     * Construct an indent guide segment.
     * @param column Guide column offset.
     * @param startLine Inclusive starting line.
     * @param endLine Inclusive ending line.
     * @param nestingLevel Nesting level.
     * @param scopeRuleId Scope rule identifier (-1 for indentation fallback).
     * @param continuesBefore Whether the scope started before the slice.
     * @param continuesAfter Whether the scope continues after the slice.
     */
    public constructor(column: number = 0, startLine: number = 0, endLine: number = 0, nestingLevel: number = 0,
                       scopeRuleId: number = -1, continuesBefore: boolean = false, continuesAfter: boolean = false) {
      this.column = column;
      this.startLine = startLine;
      this.endLine = endLine;
      this.nestingLevel = nestingLevel;
      this.scopeRuleId = scopeRuleId;
      this.continuesBefore = continuesBefore;
      this.continuesAfter = continuesAfter;
    }
  }

  /**
   * Indent guide analysis output for a document or visible line slice.
   */
  export class IndentGuideResult {
    /**
     * Zero-based starting line of the queried slice.
     */
    public startLine: number = 0;
    /**
     * Total line count of the document at query time.
     */
    public totalLineCount: number = 0;
    /**
     * Vertical indent guide segments intersecting the queried slice.
     */
    public guideLines: Array<IndentGuideLine> = [];
    /**
     * Per-line scope states covering `[startLine, startLine + lineStates.length)`.
     */
    public lineStates: Array<LineScopeState> = [];
  }

  /**
   * Single resolved bracket token with nesting depth and optional partner range.
   */
  export class BracketToken {
    /**
     * Position range of this bracket token.
     */
    public range: TextRange = new TextRange();
    /**
     * Position range of the matching partner bracket, or null when not MATCHED.
     */
    public partnerRange: TextRange | null = null;
    /**
     * Zero-based bracket nesting depth.
     */
    public depth: number = 0;
    /**
     * Opening or closing direction.
     */
    public kind: BracketKind = BracketKind.OPEN;
    /**
     * Match resolution state.
     */
    public state: BracketMatchState = BracketMatchState.UNMATCHED;

    /**
     * Construct a bracket token.
     * @param range Bracket range.
     * @param partnerRange Matching partner range, or null if unmatched/unknown.
     * @param depth Zero-based nesting depth.
     * @param kind Opening or closing kind.
     * @param state Match resolution state.
     */
    public constructor(range: TextRange = new TextRange(), partnerRange: TextRange | null = null,
                       depth: number = 0, kind: BracketKind = BracketKind.OPEN,
                       state: BracketMatchState = BracketMatchState.UNMATCHED) {
      this.range = range;
      this.partnerRange = partnerRange;
      this.depth = depth;
      this.kind = kind;
      this.state = state;
    }
  }

  /**
   * All bracket tokens occurring on a single line.
   */
  export class LineBrackets {
    /**
     * Ordered list of bracket tokens from left to right on this line.
     */
    public tokens: Array<BracketToken> = [];

    /**
     * Construct a per-line bracket list.
     * @param tokens Bracket tokens on this line.
     */
    public constructor(tokens: Array<BracketToken> = []) {
      this.tokens = tokens;
    }
  }

  /**
   * Bracket pair analysis output for a document or visible line slice.
   */
  export class BracketResult {
    /**
     * Zero-based starting line of the queried slice.
     */
    public startLine: number = 0;
    /**
     * Total line count of the document at query time.
     */
    public totalLineCount: number = 0;
    /**
     * Per-line bracket lists covering `[startLine, startLine + lines.length)`.
     */
    public lines: Array<LineBrackets> = [];
  }

  /**
   * Matched bracket pair coordinates returned by findMatchingBracket().
   */
  export class BracketMatch {
    /**
     * Range of the queried bracket.
     */
    public selfRange: TextRange = new TextRange();
    /**
     * Range of the matching partner bracket.
     */
    public partnerRange: TextRange = new TextRange();

    /**
     * Construct a bracket match pair.
     * @param selfRange Range of the bracket at the queried cursor position.
     * @param partnerRange Range of the matching partner bracket.
     */
    public constructor(selfRange: TextRange = new TextRange(), partnerRange: TextRange = new TextRange()) {
      this.selfRange = selfRange;
      this.partnerRange = partnerRange;
    }
  }

  /**
   * External line provider interface implemented by host editors for zero-copy incremental analysis.
   */
  export interface LineSource {
    /**
     * Return the current total number of lines in the document.
     * @returns Total line count.
     */
    lineCount(): number;

    /**
     * Read the text of a single line (excluding trailing `\r` and `\n`).
     * @param line Zero-based line index.
     * @returns Line text, or null if out of range.
     */
    readLine(line: number): string | null;
  }

  /**
   * Error thrown when compiling a JSON syntax definition fails.
   */
  export class SyntaxCompileError extends Error {
    public static readonly ERR_JSON_PROPERTY_MISSED: number = -1;
    public static readonly ERR_JSON_PROPERTY_INVALID: number = -2;
    public static readonly ERR_PATTERN_INVALID: number = -3;
    public static readonly ERR_STATE_INVALID: number = -4;
    public static readonly ERR_JSON_INVALID: number = -5;
    public static readonly ERR_FILE_NOT_EXISTS: number = -6;
    public static readonly ERR_FILE_INVALID: number = -7;
    public static readonly ERR_IMPORT_SYNTAX_NOT_FOUND: number = -8;
    public static readonly ERR_STATE_REFERENCE_NOT_FOUND: number = -9;
    public static readonly ERR_INLINE_STYLE_REFERENCE_NOT_FOUND: number = -10;

    /**
     * Numeric ERR_* error code from the SweetLine compiler.
     */
    public errorCode: number = 0;

    /**
     * Construct a syntax compilation error.
     * @param errorCode Numeric ERR_* error code.
     * @param message Human-readable diagnostic message.
     */
    public constructor(errorCode: number, message: string) {
      super(message);
      this.name = 'SyntaxCompileError';
      this.errorCode = errorCode;
    }
  }

  /**
   * Built-in chunked UTF-8 document supporting O(1) local patches and preserved line endings.
   */
  export class Document {
    private nativeDoc: lib.Document | null = null;

    /**
     * Construct a document with an optional URI/file name and initial text.
     * @param uri Document URI or file name used for syntax routing.
     * @param text Initial document text.
     */
    public constructor(uri: string = '', text: string = '', nativeDoc?: lib.Document) {
      if (nativeDoc !== undefined) {
        this.nativeDoc = nativeDoc;
      } else {
        this.nativeDoc = new lib.Document(uri, text);
      }
    }

    /**
     * Return the document URI or file name.
     * @returns Document URI string.
     */
    public uri(): string {
      return this.nativeDoc !== null ? this.nativeDoc.uri() : '';
    }

    /**
     * Return the total number of lines in the document.
     * @returns Total line count.
     */
    public lineCount(): number {
      return this.nativeDoc !== null ? this.nativeDoc.lineCount() : 0;
    }

    /**
     * Replace the entire document content with new text.
     * @param text New full document text.
     */
    public setText(text: string): void {
      if (this.nativeDoc !== null) {
        this.nativeDoc.setText(text);
      }
    }

    /**
     * Reconstruct the complete document text including preserved line endings.
     * @returns Full document text.
     */
    public getText(): string {
      return this.nativeDoc !== null ? this.nativeDoc.getText() : '';
    }

    /**
     * Return the text of a single line (excluding trailing line endings).
     * @param line Zero-based line index.
     * @returns Line text, or an empty string if out of range.
     */
    public lineText(line: number): string {
      return this.nativeDoc !== null ? this.nativeDoc.lineText(line) : '';
    }

    /**
     * Replace `[range.start, range.end)` with newText and return the resulting LineEdit.
     * @param range Half-open text range to replace.
     * @param newText Replacement text (may contain newlines).
     * @param columnUnit Column encoding of range coordinates (defaults to UTF16_CODE_UNITS).
     * @returns LineEdit describing the affected line topology for Analyzer.applyEdits().
     */
    public patch(range: TextRange, newText: string,
                 columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): LineEdit {
      if (this.nativeDoc === null) {
        return new LineEdit();
      }
      const raw: Int32Array = this.nativeDoc.patch(
        range.start.line, range.start.column, range.end.line, range.end.column, newText, columnUnit);
      if (raw.length < 3) {
        return new LineEdit();
      }
      return new LineEdit(raw[0], raw[1], raw[2]);
    }

    /**
     * Release the underlying native document immediately.
     */
    public close(): void {
      const nativeDoc = this.nativeDoc;
      if (nativeDoc === null) {
        return;
      }
      this.nativeDoc = null;
      nativeDoc.close();
    }

    public __nativeDocument(): lib.Document | null {
      return this.nativeDoc;
    }

    public static __fromNative(nativeDoc: lib.Document): Document {
      return new Document('', '', nativeDoc);
    }
  }

  /**
   * Core incremental document analyzer bound to a compiled syntax and an external LineSource.
   */
  export class Analyzer {
    private nativeAnalyzer: lib.Analyzer | null = null;

    protected constructor(nativeAnalyzer: lib.Analyzer) {
      this.nativeAnalyzer = nativeAnalyzer;
    }

    /**
     * Notify the analyzer of a batch of line edits after the host updates its LineSource.
     * @param edits Array of line edit descriptors.
     * @param localBudget Optional local convergence budget (omitting uses engine default).
     * @returns EditResult containing convergence status, dirty range, and exact frontier.
     */
    public applyEdits(edits: Array<LineEdit>, localBudget?: Budget): EditResult {
      if (this.nativeAnalyzer === null) {
        return new EditResult();
      }
      const packed = new Int32Array(edits.length * 3);
      for (let i = 0; i < edits.length; i++) {
        const edit = edits[i];
        const base = i * 3;
        packed[base] = edit.startLine;
        packed[base + 1] = edit.oldEndLine;
        packed[base + 2] = edit.newEndLine;
      }
      const raw: Int32Array = localBudget !== undefined
        ? this.nativeAnalyzer.applyEdits(packed, localBudget)
        : this.nativeAnalyzer.applyEdits(packed);
      return NativeBufferPack.readEditResult(raw);
    }

    /**
     * Convenience helper for applying a single LineEdit.
     * @param edit Single line edit descriptor.
     * @param localBudget Optional local convergence budget.
     * @returns EditResult containing convergence status, dirty range, and exact frontier.
     */
    public applyEdit(edit: LineEdit, localBudget?: Budget): EditResult {
      return this.applyEdits([edit], localBudget);
    }

    /**
     * Incrementally advance the exact lexical frontier through targetLine within budget.
     * @param targetLine Zero-based inclusive target line index.
     * @param budget Optional time, line, byte, and cancellation budget.
     * @returns AdvanceResult reporting status, updated frontier, and state changes.
     */
    public advanceHighlight(targetLine: number, budget?: Budget): AdvanceResult {
      if (this.nativeAnalyzer === null) {
        return new AdvanceResult();
      }
      const raw: Int32Array = budget !== undefined
        ? this.nativeAnalyzer.advanceHighlight(targetLine, budget)
        : this.nativeAnalyzer.advanceHighlight(targetLine);
      return NativeBufferPack.readAdvanceResult(raw);
    }

    /**
     * Incrementally advance the structural Dyck B-Tree (brackets & scopes) through targetLine.
     * @param targetLine Zero-based inclusive target line index.
     * @param budget Optional time, line, byte, and cancellation budget.
     * @returns AdvanceResult reporting status and updated structural frontier.
     */
    public advanceStructure(targetLine: number, budget?: Budget): AdvanceResult {
      if (this.nativeAnalyzer === null) {
        return new AdvanceResult();
      }
      const raw: Int32Array = budget !== undefined
        ? this.nativeAnalyzer.advanceStructure(targetLine, budget)
        : this.nativeAnalyzer.advanceStructure(targetLine);
      return NativeBufferPack.readAdvanceResult(raw);
    }

    /**
     * Generate highlight tokens for `[startLine, startLine + lineCount)`.
     * @param startLine Zero-based first line of the viewport.
     * @param lineCount Number of lines to highlight.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @param mode Exact or approximate mode when ahead of frontier (defaults to APPROXIMATE).
     * @param budget Optional budget for state advancement.
     * @returns HighlightResult for the requested slice.
     */
    public queryHighlight(startLine: number, lineCount: number,
                          columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
                          mode: HighlightMode = HighlightMode.APPROXIMATE,
                          budget?: Budget): HighlightResult {
      if (this.nativeAnalyzer === null) {
        return new HighlightResult();
      }
      const raw: Int32Array = budget !== undefined
        ? this.nativeAnalyzer.queryHighlight(startLine, lineCount, columnUnit, mode, budget)
        : this.nativeAnalyzer.queryHighlight(startLine, lineCount, columnUnit, mode);
      return NativeBufferPack.readHighlightResult(raw);
    }

    /**
     * Compute visible indent guides for `[startLine, startLine + lineCount)`.
     * @param startLine Zero-based first line of the viewport.
     * @param lineCount Number of lines to inspect.
     * @param budget Optional budget for advancing unsummarized regions.
     * @returns IndentGuideResult for the requested slice.
     */
    public queryIndentGuides(startLine: number, lineCount: number, budget?: Budget): IndentGuideResult {
      if (this.nativeAnalyzer === null) {
        return new IndentGuideResult();
      }
      const raw: Int32Array = budget !== undefined
        ? this.nativeAnalyzer.queryIndentGuides(startLine, lineCount, budget)
        : this.nativeAnalyzer.queryIndentGuides(startLine, lineCount);
      return NativeBufferPack.readIndentGuideResult(raw);
    }

    /**
     * Compute bracket pairs for `[startLine, startLine + lineCount)`.
     * @param startLine Zero-based first line of the viewport.
     * @param lineCount Number of lines to inspect.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @param budget Optional budget limiting forward partner search.
     * @returns BracketResult for the requested slice.
     */
    public queryBracketPairs(startLine: number, lineCount: number,
                             columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
                             budget?: Budget): BracketResult {
      if (this.nativeAnalyzer === null) {
        return new BracketResult();
      }
      const raw: Int32Array = budget !== undefined
        ? this.nativeAnalyzer.queryBracketPairs(startLine, lineCount, columnUnit, budget)
        : this.nativeAnalyzer.queryBracketPairs(startLine, lineCount, columnUnit);
      return NativeBufferPack.readBracketResult(raw);
    }

    /**
     * Find the matching partner for the bracket at `(line, column)`.
     * @param line Zero-based line index.
     * @param column Zero-based column offset in columnUnit.
     * @param columnUnit Column encoding (defaults to UTF16_CODE_UNITS).
     * @param budget Optional budget for unsummarized regions.
     * @returns BracketMatch on success, or null if no matched bracket sits at `(line, column)`.
     */
    public findMatchingBracket(line: number, column: number,
                               columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
                               budget?: Budget): BracketMatch | null {
      if (this.nativeAnalyzer === null) {
        return null;
      }
      const raw: Int32Array | null = budget !== undefined
        ? this.nativeAnalyzer.findMatchingBracket(line, column, columnUnit, budget)
        : this.nativeAnalyzer.findMatchingBracket(line, column, columnUnit);
      return NativeBufferPack.readBracketMatch(raw);
    }

    /**
     * Return the exclusive line index through which exact lexical states are valid.
     * @returns Exclusive highlight frontier line.
     */
    public highlightFrontier(): number {
      return this.nativeAnalyzer !== null ? this.nativeAnalyzer.highlightFrontier() : 0;
    }

    /**
     * Return the exclusive line index through which the structural Dyck B-Tree is valid.
     * @returns Exclusive structural frontier line.
     */
    public structureFrontier(): number {
      return this.nativeAnalyzer !== null ? this.nativeAnalyzer.structureFrontier() : 0;
    }

    /**
     * Release the underlying native analyzer immediately.
     */
    public close(): void {
      const nativeAnalyzer = this.nativeAnalyzer;
      if (nativeAnalyzer === null) {
        return;
      }
      this.nativeAnalyzer = null;
      nativeAnalyzer.close();
    }

    public static __fromNative(nativeAnalyzer: lib.Analyzer): Analyzer {
      return new Analyzer(nativeAnalyzer);
    }
  }

  /**
   * Synchronous high-level facade combining an in-memory Document with an incremental Analyzer.
   */
  export class DocumentAnalyzer {
    private nativeAnalyzer: lib.DocumentAnalyzer | null = null;

    protected constructor(nativeAnalyzer: lib.DocumentAnalyzer) {
      this.nativeAnalyzer = nativeAnalyzer;
    }

    /**
     * Highlight the entire document synchronously.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns HighlightResult covering all document lines.
     */
    public analyze(columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult {
      if (this.nativeAnalyzer === null) {
        return new HighlightResult();
      }
      return NativeBufferPack.readHighlightResult(this.nativeAnalyzer.analyze(columnUnit));
    }

    /**
     * Highlight a specific line range.
     * @param range Line range to highlight.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @param mode Exact or approximate mode (defaults to EXACT).
     * @returns HighlightResult for range.
     */
    public analyzeRange(range: LineRange, columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
                        mode: HighlightMode = HighlightMode.EXACT): HighlightResult {
      if (this.nativeAnalyzer === null) {
        return new HighlightResult();
      }
      return NativeBufferPack.readHighlightResult(
        this.nativeAnalyzer.analyzeRange(range.startLine, range.lineCount, columnUnit, mode));
    }

    /**
     * Patch the underlying Document and return the updated full-document highlight.
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param columnUnit Column encoding for range and emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns Updated HighlightResult covering all lines.
     */
    public patchAndAnalyze(range: TextRange, newText: string,
                           columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult {
      if (this.nativeAnalyzer === null) {
        return new HighlightResult();
      }
      return NativeBufferPack.readHighlightResult(this.nativeAnalyzer.patchAndAnalyze(
        range.start.line, range.start.column, range.end.line, range.end.column, newText, columnUnit));
    }

    /**
     * Patch the underlying Document and return the updated highlight for visibleRange.
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param visibleRange Visible viewport range to highlight after patching.
     * @param columnUnit Column encoding for range and emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns Updated HighlightResult for visibleRange.
     */
    public patchAndAnalyzeRange(range: TextRange, newText: string, visibleRange: LineRange,
                                columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult {
      if (this.nativeAnalyzer === null) {
        return new HighlightResult();
      }
      return NativeBufferPack.readHighlightResult(this.nativeAnalyzer.patchAndAnalyzeRange(
        range.start.line, range.start.column, range.end.line, range.end.column, newText,
        visibleRange.startLine, visibleRange.lineCount, columnUnit));
    }

    /**
     * Compute indent guides for the entire document.
     * @returns IndentGuideResult covering all lines.
     */
    public analyzeIndentGuides(): IndentGuideResult {
      if (this.nativeAnalyzer === null) {
        return new IndentGuideResult();
      }
      return NativeBufferPack.readIndentGuideResult(this.nativeAnalyzer.analyzeIndentGuides());
    }

    /**
     * Compute indent guides for a specific line range.
     * @param range Visible line range to analyze.
     * @returns IndentGuideResult for range.
     */
    public analyzeIndentGuidesRange(range: LineRange): IndentGuideResult {
      if (this.nativeAnalyzer === null) {
        return new IndentGuideResult();
      }
      return NativeBufferPack.readIndentGuideResult(
        this.nativeAnalyzer.analyzeIndentGuidesRange(range.startLine, range.lineCount));
    }

    /**
     * Compute bracket pairs for the entire document.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @returns BracketResult covering all lines.
     */
    public analyzeBracketPairs(columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): BracketResult {
      if (this.nativeAnalyzer === null) {
        return new BracketResult();
      }
      return NativeBufferPack.readBracketResult(this.nativeAnalyzer.analyzeBracketPairs(columnUnit));
    }

    /**
     * Compute bracket pairs for a specific line range.
     * @param range Visible line range to analyze.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @param budget Optional budget limiting forward partner search.
     * @returns BracketResult for range.
     */
    public analyzeBracketPairsRange(range: LineRange, columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS,
                                    budget?: Budget): BracketResult {
      if (this.nativeAnalyzer === null) {
        return new BracketResult();
      }
      const raw: Int32Array = budget !== undefined
        ? this.nativeAnalyzer.analyzeBracketPairsRange(range.startLine, range.lineCount, columnUnit, budget)
        : this.nativeAnalyzer.analyzeBracketPairsRange(range.startLine, range.lineCount, columnUnit);
      return NativeBufferPack.readBracketResult(raw);
    }

    /**
     * Find the matching partner bracket at `(line, column)`.
     * @param line Zero-based line index.
     * @param column Zero-based column offset in columnUnit.
     * @param columnUnit Column encoding (defaults to UTF16_CODE_UNITS).
     * @returns BracketMatch on success, or null if unmatched.
     */
    public findMatchingBracket(line: number, column: number,
                               columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): BracketMatch | null {
      if (this.nativeAnalyzer === null) {
        return null;
      }
      return NativeBufferPack.readBracketMatch(this.nativeAnalyzer.findMatchingBracket(line, column, columnUnit));
    }

    /**
     * Return a handle to the underlying shared Document.
     * @returns Document instance, or null if this analyzer is closed.
     */
    public document(): Document | null {
      if (this.nativeAnalyzer === null) {
        return null;
      }
      const nativeDoc = this.nativeAnalyzer.document();
      return nativeDoc !== null ? Document.__fromNative(nativeDoc) : null;
    }

    /**
     * Return a handle to the underlying incremental Analyzer.
     * @returns Analyzer instance, or null if this analyzer is closed.
     */
    public core(): Analyzer | null {
      if (this.nativeAnalyzer === null) {
        return null;
      }
      const nativeCore = this.nativeAnalyzer.core();
      return nativeCore !== null ? Analyzer.__fromNative(nativeCore) : null;
    }

    /**
     * Release the underlying native document analyzer immediately.
     */
    public close(): void {
      const nativeAnalyzer = this.nativeAnalyzer;
      if (nativeAnalyzer === null) {
        return;
      }
      this.nativeAnalyzer = null;
      nativeAnalyzer.close();
    }

    public static __fromNative(nativeAnalyzer: lib.DocumentAnalyzer): DocumentAnalyzer {
      return new DocumentAnalyzer(nativeAnalyzer);
    }
  }

  /**
   * Grammar compiler, style registry, analyzer factory, and one-shot highlighting facade.
   */
  export class Engine {
    private nativeEngine: lib.Engine | null = null;

    /**
     * Construct a new SweetLine Engine.
     */
    public constructor() {
      this.nativeEngine = new lib.Engine();
    }

    /**
     * Define a compile-time macro evaluated by `#ifdef` directives in `importSyntax` rules.
     * @param name Macro identifier.
     */
    public defineMacro(name: string): void {
      if (this.nativeEngine !== null) {
        this.nativeEngine.defineMacro(name);
      }
    }

    /**
     * Remove a previously defined compile-time macro.
     * @param name Macro identifier.
     */
    public undefineMacro(name: string): void {
      if (this.nativeEngine !== null) {
        this.nativeEngine.undefineMacro(name);
      }
    }

    /**
     * Check whether a compile-time macro is currently defined.
     * @param name Macro identifier.
     * @returns True if defined.
     */
    public isMacroDefined(name: string): boolean {
      return this.nativeEngine !== null ? this.nativeEngine.isMacroDefined(name) : false;
    }

    /**
     * Bind a style name (such as `"keyword"`) to a numeric style ID in the shared style table.
     * @param name Style name referenced in syntax JSON rules.
     * @param styleId Positive numeric ID emitted in Token.styleId.
     */
    public registerStyle(name: string, styleId: number): void {
      if (this.nativeEngine !== null) {
        this.nativeEngine.registerStyle(name, styleId);
      }
    }

    /**
     * Look up the style name registered for styleId.
     * @param styleId Numeric style ID.
     * @returns Registered style name, or `"default"` if unregistered.
     */
    public styleName(styleId: number): string {
      return this.nativeEngine !== null ? this.nativeEngine.styleName(styleId) : 'default';
    }

    /**
     * Compile and register a syntax definition from JSON text.
     * @param json JSON content of the syntax definition.
     * @param inlineStyle True to compile embedded `styles[]` into the syntax StylePalette (default false).
     * @returns Compiled syntax name.
     * @throws SyntaxCompileError on JSON, schema, regex, state, or style validation error.
     */
    public compileJson(json: string, inlineStyle: boolean = false): string {
      if (this.nativeEngine === null) {
        return '';
      }
      const engine = this.nativeEngine;
      return withSyntaxCompileError(() => engine.compileJson(json, inlineStyle));
    }

    /**
     * Compile and register a syntax definition from a JSON file on disk.
     * @param path File system path to the JSON syntax file.
     * @param inlineStyle True to compile embedded `styles[]` into the syntax StylePalette (default false).
     * @returns Compiled syntax name.
     * @throws SyntaxCompileError on file I/O or compilation error.
     */
    public compileFile(path: string, inlineStyle: boolean = false): string {
      if (this.nativeEngine === null) {
        return '';
      }
      const engine = this.nativeEngine;
      return withSyntaxCompileError(() => engine.compileFile(path, inlineStyle));
    }

    /**
     * Retrieve the compiled StylePalette for a registered syntax name.
     * @param syntaxName Compiled syntax name (such as `"java"`).
     * @returns StylePalette, or null if the syntax is not found.
     */
    public getPalette(syntaxName: string): StylePalette | null {
      if (this.nativeEngine === null) {
        return null;
      }
      const raw: lib.NativeStylePalette | null = this.nativeEngine.getPalette(syntaxName);
      if (raw === null) {
        return null;
      }
      const styles: Array<Style> = [];
      const styleCount = Math.floor(raw.styles.length / 3);
      for (let i = 0; i < styleCount; i++) {
        const base = i * 3;
        styles.push(new Style(raw.styles[base], raw.styles[base + 1], raw.styles[base + 2]));
      }
      return new StylePalette(raw.names.slice(), styles, raw.hasInlineStyles);
    }

    /**
     * Highlight raw text in a single call.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text to highlight.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns HighlightResult covering all lines.
     */
    public highlightText(syntaxOrFile: string, text: string,
                         columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult {
      if (this.nativeEngine === null) {
        return new HighlightResult();
      }
      return NativeBufferPack.readHighlightResult(this.nativeEngine.highlightText(syntaxOrFile, text, columnUnit));
    }

    /**
     * Analyze a single line starting from startState.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param lineText Single line content (excluding line endings).
     * @param startState Entry lexical state ID (default 0).
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns LineAnalyzeResult containing matched tokens, endState, and flags.
     */
    public analyzeLine(syntaxOrFile: string, lineText: string, startState: number = 0,
                       columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): LineAnalyzeResult {
      if (this.nativeEngine === null) {
        return new LineAnalyzeResult();
      }
      return NativeBufferPack.readLineAnalyzeResult(
        this.nativeEngine.analyzeLine(syntaxOrFile, lineText, startState, columnUnit));
    }

    /**
     * Compute indent guides for raw text in a single call.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param tabSize Visual tab width in columns (default 4).
     * @returns IndentGuideResult covering all lines.
     */
    public analyzeIndentGuides(syntaxOrFile: string, text: string, tabSize: number = 4): IndentGuideResult {
      if (this.nativeEngine === null) {
        return new IndentGuideResult();
      }
      return NativeBufferPack.readIndentGuideResult(
        this.nativeEngine.analyzeIndentGuides(syntaxOrFile, text, tabSize));
    }

    /**
     * Compute bracket pairs for raw text in a single call.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @returns BracketResult covering all lines.
     */
    public analyzeBracketPairs(syntaxOrFile: string, text: string,
                               columnUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): BracketResult {
      if (this.nativeEngine === null) {
        return new BracketResult();
      }
      return NativeBufferPack.readBracketResult(
        this.nativeEngine.analyzeBracketPairs(syntaxOrFile, text, columnUnit));
    }

    /**
     * Create a core incremental Analyzer by routing fileName to a compiled syntax.
     * @param fileName File path or base name (such as `"Main.ets"`).
     * @param lineSource External LineSource providing document lines.
     * @param config Optional analyzer configuration.
     * @returns Analyzer instance, or null if no matching syntax was found.
     */
    public createAnalyzer(fileName: string, lineSource: LineSource, config?: AnalyzerConfig): Analyzer | null {
      if (this.nativeEngine === null) {
        return null;
      }
      const nativeAnalyzer = config !== undefined
        ? this.nativeEngine.createAnalyzer(fileName, lineSource, config)
        : this.nativeEngine.createAnalyzer(fileName, lineSource);
      return nativeAnalyzer !== null ? Analyzer.__fromNative(nativeAnalyzer) : null;
    }

    /**
     * Create a core incremental Analyzer using an explicit syntax name.
     * @param syntaxName Compiled syntax name (such as `"cpp"`).
     * @param lineSource External LineSource providing document lines.
     * @param config Optional analyzer configuration.
     * @returns Analyzer instance, or null if the syntax was not found.
     */
    public createAnalyzerBySyntax(syntaxName: string, lineSource: LineSource,
                                  config?: AnalyzerConfig): Analyzer | null {
      if (this.nativeEngine === null) {
        return null;
      }
      const nativeAnalyzer = config !== undefined
        ? this.nativeEngine.createAnalyzerBySyntax(syntaxName, lineSource, config)
        : this.nativeEngine.createAnalyzerBySyntax(syntaxName, lineSource);
      return nativeAnalyzer !== null ? Analyzer.__fromNative(nativeAnalyzer) : null;
    }

    /**
     * Create a DocumentAnalyzer facade for a managed Document.
     * @param document Managed Document instance.
     * @param syntaxOrFile Optional explicit syntax name or file name (omitting routes via document.uri()).
     * @param config Optional analyzer configuration.
     * @returns DocumentAnalyzer instance, or null if no matching syntax was found.
     */
    public createDocumentAnalyzer(document: Document, syntaxOrFile?: string,
                                  config?: AnalyzerConfig): DocumentAnalyzer | null {
      if (this.nativeEngine === null) {
        return null;
      }
      const nativeDoc = document.__nativeDocument();
      if (nativeDoc === null) {
        return null;
      }
      const route = syntaxOrFile !== undefined ? syntaxOrFile : null;
      const nativeAnalyzer = config !== undefined
        ? this.nativeEngine.createDocumentAnalyzer(nativeDoc, route, config)
        : this.nativeEngine.createDocumentAnalyzer(nativeDoc, route);
      return nativeAnalyzer !== null ? DocumentAnalyzer.__fromNative(nativeAnalyzer) : null;
    }

    /**
     * Release the underlying native engine immediately.
     */
    public close(): void {
      const nativeEngine = this.nativeEngine;
      if (nativeEngine === null) {
        return;
      }
      this.nativeEngine = null;
      nativeEngine.close();
    }
  }

  /**
   * Decoders for packed Int32Array buffers returned by libsweetline.so.
   */
  class NativeBufferPack {
    static readHighlightResult(buffer: Int32Array): HighlightResult {
      const result = new HighlightResult();
      if (!buffer || buffer.length < 8) {
        return result;
      }
      result.startLine = buffer[0];
      result.totalLineCount = buffer[1];
      result.exactFrontierLine = buffer[2];
      result.columnUnit = buffer[3] as ColumnUnit;
      result.status = buffer[4] as AdvanceStatus;
      result.isApproximate = buffer[5] !== 0;
      const lineCount = Math.max(buffer[6], 0);
      const tokenCount = Math.max(buffer[7], 0);

      const expectedLength = 8 + lineCount * 4 + tokenCount * 4;
      if (buffer.length < expectedLength) {
        return result;
      }

      let idx = 8;
      for (let i = 0; i < lineCount; i++) {
        const tokenOffset = buffer[idx++];
        const count = buffer[idx++];
        const endState = buffer[idx++];
        const flags = buffer[idx++];
        result.lines.push(new LineEntry(tokenOffset, count, endState, flags));
      }
      for (let i = 0; i < tokenCount; i++) {
        const start = buffer[idx++];
        const length = buffer[idx++];
        const styleId = buffer[idx++];
        const flags = buffer[idx++];
        result.tokens.push(new Token(start, length, styleId, flags));
      }
      return result;
    }

    static readLineAnalyzeResult(buffer: Int32Array): LineAnalyzeResult {
      const result = new LineAnalyzeResult();
      if (!buffer || buffer.length < 3) {
        return result;
      }
      result.endState = buffer[0];
      result.flags = buffer[1];
      const tokenCount = Math.max(buffer[2], 0);
      let idx = 3;
      for (let i = 0; i < tokenCount && idx + 4 <= buffer.length; i++) {
        const start = buffer[idx++];
        const length = buffer[idx++];
        const styleId = buffer[idx++];
        const flags = buffer[idx++];
        result.tokens.push(new Token(start, length, styleId, flags));
      }
      return result;
    }

    static readEditResult(buffer: Int32Array): EditResult {
      if (!buffer || buffer.length < 4) {
        return new EditResult();
      }
      return new EditResult(buffer[0] !== 0, buffer[1], buffer[2], buffer[3]);
    }

    static readAdvanceResult(buffer: Int32Array): AdvanceResult {
      if (!buffer || buffer.length < 6) {
        return new AdvanceResult();
      }
      return new AdvanceResult(
        buffer[0] as AdvanceStatus, buffer[1], buffer[2], buffer[3] !== 0, buffer[4], buffer[5]);
    }

    static readIndentGuideResult(buffer: Int32Array): IndentGuideResult {
      const result = new IndentGuideResult();
      if (!buffer || buffer.length < 4) {
        return result;
      }
      const guideCount = Math.max(buffer[0], 0);
      const lineStateCount = Math.max(buffer[1], 0);
      result.startLine = buffer[2];
      result.totalLineCount = buffer[3];

      let idx = 4;
      for (let i = 0; i < guideCount && idx + 8 <= buffer.length; i++) {
        const column = buffer[idx++];
        const startLine = buffer[idx++];
        const endLine = buffer[idx++];
        const nestingLevel = buffer[idx++];
        const scopeRuleId = buffer[idx++];
        const continuesBefore = buffer[idx++] !== 0;
        const continuesAfter = buffer[idx++] !== 0;
        const branchCount = Math.max(buffer[idx++], 0);
        const guide = new IndentGuideLine(
          column, startLine, endLine, nestingLevel, scopeRuleId, continuesBefore, continuesAfter);
        for (let b = 0; b < branchCount && idx + 2 <= buffer.length; b++) {
          const bpLine = buffer[idx++];
          const bpCol = buffer[idx++];
          guide.branches.push(new BranchPoint(bpLine, bpCol));
        }
        result.guideLines.push(guide);
      }
      for (let i = 0; i < lineStateCount && idx + 4 <= buffer.length; i++) {
        const nestingLevel = buffer[idx++];
        const scopeState = buffer[idx++] as ScopeState;
        const scopeColumn = buffer[idx++];
        const indentLevel = buffer[idx++];
        result.lineStates.push(new LineScopeState(nestingLevel, scopeState, scopeColumn, indentLevel));
      }
      return result;
    }

    static readBracketResult(buffer: Int32Array): BracketResult {
      const result = new BracketResult();
      if (!buffer || buffer.length < 4) {
        return result;
      }
      result.startLine = buffer[0];
      result.totalLineCount = buffer[1];
      const visibleLineCount = Math.max(buffer[2], 0);
      const tokenStride = Math.max(buffer[3], 0);
      if (tokenStride < 8) {
        return result;
      }

      let idx = 4;
      for (let i = 0; i < visibleLineCount; i++) {
        const lineBrackets = new LineBrackets();
        result.lines.push(lineBrackets);
        if (idx >= buffer.length) {
          break;
        }
        const tokenCount = Math.max(buffer[idx++], 0);
        const line = result.startLine + i;
        for (let t = 0; t < tokenCount && idx + tokenStride <= buffer.length; t++) {
          const startCol = buffer[idx];
          const endCol = buffer[idx + 1];
          const depth = buffer[idx + 2];
          const kind = buffer[idx + 3] as BracketKind;
          const state = buffer[idx + 4] as BracketMatchState;
          const partnerLine = buffer[idx + 5];
          const partnerStartCol = buffer[idx + 6];
          const partnerEndCol = buffer[idx + 7];
          idx += tokenStride;

          const range = new TextRange(new Position(line, startCol), new Position(line, endCol));
          const partnerRange: TextRange | null = state === BracketMatchState.MATCHED
            ? new TextRange(new Position(partnerLine, partnerStartCol), new Position(partnerLine, partnerEndCol))
            : null;
          lineBrackets.tokens.push(new BracketToken(range, partnerRange, depth, kind, state));
        }
      }
      return result;
    }

    static readBracketMatch(buffer: Int32Array | null): BracketMatch | null {
      if (buffer === null || buffer.length < 8) {
        return null;
      }
      const selfRange = new TextRange(
        new Position(buffer[0], buffer[1]),
        new Position(buffer[2], buffer[3]));
      const partnerRange = new TextRange(
        new Position(buffer[4], buffer[5]),
        new Position(buffer[6], buffer[7]));
      return new BracketMatch(selfRange, partnerRange);
    }
  }
}
