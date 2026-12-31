export declare namespace sweetline {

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
    public line: number;
    /**
     * Zero-based column offset within the line in the requested ColumnUnit.
     */
    public column: number;

    /**
     * Construct a document position.
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     */
    public constructor(line?: number, column?: number);
  }

  /**
   * Text range defined by start and end positions.
   */
  export class TextRange {
    /**
     * Inclusive start position.
     */
    public start: Position;
    /**
     * End position (exclusive for half-open ranges such as patches and tokens).
     */
    public end: Position;

    /**
     * Construct a text range.
     * @param start Start position.
     * @param end End position.
     */
    public constructor(start?: Position, end?: Position);

    /**
     * Check whether a position falls within [start, end] (inclusive).
     * @param pos Position to test.
     * @returns True if pos lies within this range.
     */
    public contains(pos: Position): boolean;
  }

  /**
   * Zero-based line range `[startLine, startLine + lineCount)`.
   */
  export class LineRange {
    /**
     * Zero-based index of the first line.
     */
    public startLine: number;
    /**
     * Number of lines in the range.
     */
    public lineCount: number;

    /**
     * Construct a line range.
     * @param startLine Zero-based starting line index.
     * @param lineCount Number of lines in the range.
     */
    public constructor(startLine?: number, lineCount?: number);
  }

  /**
   * Lightweight line-topology edit descriptor notified after host buffer mutation.
   */
  export class LineEdit {
    /**
     * Inclusive zero-based index of the first affected line.
     */
    public startLine: number;
    /**
     * Inclusive zero-based index of the last affected line before the edit.
     */
    public oldEndLine: number;
    /**
     * Inclusive zero-based index of the last affected line after the edit.
     */
    public newEndLine: number;

    /**
     * Construct a line edit descriptor.
     * @param startLine First affected line index.
     * @param oldEndLine Last affected line index before the edit.
     * @param newEndLine Last affected line index after the edit.
     */
    public constructor(startLine?: number, oldEndLine?: number, newEndLine?: number);
  }

  /**
   * Cooperative line, byte, and wall-clock time budget for incremental analysis.
   */
  export class Budget {
    /**
     * Maximum number of lines to process (0 means unlimited).
     */
    public maxLines: number;
    /**
     * Maximum number of UTF-8 bytes to process (0 means unlimited).
     */
    public maxBytes: number;
    /**
     * Maximum wall-clock duration in microseconds (0 means unlimited).
     */
    public maxMicroseconds: number;
    /**
     * Cooperative cancellation flag; true stops work immediately.
     */
    public cancelled: boolean;

    /**
     * Construct an incremental analysis budget.
     * @param maxLines Maximum lines to process (0 = unlimited).
     * @param maxBytes Maximum UTF-8 bytes to process (0 = unlimited).
     * @param maxMicroseconds Maximum duration in microseconds (0 = unlimited).
     * @param cancelled Whether execution is already cancelled.
     */
    public constructor(maxLines?: number, maxBytes?: number, maxMicroseconds?: number, cancelled?: boolean);
  }

  /**
   * Runtime configuration for Analyzer and DocumentAnalyzer.
   */
  export class AnalyzerConfig {
    /**
     * Visual tab width in columns for indent guide calculations.
     */
    public tabSize: number;
    /**
     * Per-line safety truncation threshold in UTF-8 bytes (0 disables truncation).
     */
    public maxLineBytes: number;
    /**
     * Oniguruma per-match backtracking retry limit (0 uses library default).
     */
    public regexRetryLimit: number;
    /**
     * Number of preceding lines scanned when approximating unreached viewports.
     */
    public approximateLookback: number;
    /**
     * Enable structural indent guide analysis.
     */
    public enableIndentGuides: boolean;
    /**
     * Enable structural bracket pair analysis.
     */
    public enableBracketPairs: boolean;

    /**
     * Construct an analyzer configuration with default values.
     * @param tabSize Visual tab width in columns (default 4).
     * @param maxLineBytes Per-line byte truncation limit (default 16384).
     * @param regexRetryLimit Oniguruma regex retry cap (default 100000).
     * @param approximateLookback Lookback lines for approximate highlighting (default 64).
     * @param enableIndentGuides Enable indent guide tracking (default true).
     * @param enableBracketPairs Enable bracket pair tracking (default true).
     */
    public constructor(tabSize?: number, maxLineBytes?: number, regexRetryLimit?: number,
                       approximateLookback?: number, enableIndentGuides?: boolean, enableBracketPairs?: boolean);
  }

  /**
   * Static visual style definition (ARGB colors and font attribute bit flags).
   */
  export class Style {
    /**
     * Bold font bit flag for Style.flags.
     */
    public static readonly FLAG_BOLD: number;
    /**
     * Italic font bit flag for Style.flags.
     */
    public static readonly FLAG_ITALIC: number;
    /**
     * Strikethrough font bit flag for Style.flags.
     */
    public static readonly FLAG_STRIKETHROUGH: number;

    /**
     * Foreground color in 0xAARRGGBB format (0 means unspecified).
     */
    public foreground: number;
    /**
     * Background color in 0xAARRGGBB format (0 means unspecified).
     */
    public background: number;
    /**
     * Bitmask of FLAG_BOLD, FLAG_ITALIC, and FLAG_STRIKETHROUGH.
     */
    public flags: number;

    /**
     * Construct a style entry.
     * @param foreground Foreground ARGB color.
     * @param background Background ARGB color.
     * @param flags Bitmask of style attribute flags.
     */
    public constructor(foreground?: number, background?: number, flags?: number);

    /**
     * Check whether the bold flag is set.
     * @returns True if bold is enabled.
     */
    public isBold(): boolean;

    /**
     * Check whether the italic flag is set.
     * @returns True if italic is enabled.
     */
    public isItalic(): boolean;

    /**
     * Check whether the strikethrough flag is set.
     * @returns True if strikethrough is enabled.
     */
    public isStrikethrough(): boolean;
  }

  /**
   * Static style table attached to a compiled syntax.
   */
  export class StylePalette {
    /**
     * Style names indexed by styleId (index 0 is always "default").
     */
    public names: Array<string>;
    /**
     * Inline style definitions indexed by styleId when hasInlineStyles is true.
     */
    public styles: Array<Style>;
    /**
     * True if the syntax was compiled with inline styles enabled.
     */
    public hasInlineStyles: boolean;

    /**
     * Construct a style palette.
     * @param names Style names indexed by styleId.
     * @param styles Inline style definitions indexed by styleId.
     * @param hasInlineStyles Whether inline styles are populated.
     */
    public constructor(names?: Array<string>, styles?: Array<Style>, hasInlineStyles?: boolean);

    /**
     * Look up the registered style name for a style ID.
     * @param styleId Numeric style ID emitted in Token.styleId.
     * @returns Registered style name, or "default" if out of range.
     */
    public styleName(styleId: number): string;

    /**
     * Look up the inline Style definition for a style ID.
     * @param styleId Numeric style ID emitted in Token.styleId.
     * @returns Inline Style definition, or a zero-initialized Style if unavailable.
     */
    public style(styleId: number): Style;
  }

  /**
   * Compact highlight token span within a single line.
   */
  export class Token {
    /**
     * Starting column offset within the line in the requested ColumnUnit.
     */
    public start: number;
    /**
     * Token length within the line in the requested ColumnUnit.
     */
    public length: number;
    /**
     * Numeric style ID (0 means unstyled; non-zero indexes into StylePalette or host theme).
     */
    public styleId: number;
    /**
     * Reserved token flags.
     */
    public flags: number;

    /**
     * Construct a highlight token.
     * @param start Starting column offset within the line.
     * @param length Token length within the line.
     * @param styleId Numeric style ID.
     * @param flags Reserved bit flags.
     */
    public constructor(start?: number, length?: number, styleId?: number, flags?: number);
  }

  /**
   * Per-line index metadata stored inside HighlightResult.
   */
  export class LineEntry {
    /**
     * Bit flag indicating the line exceeded AnalyzerConfig.maxLineBytes and was truncated.
     */
    public static readonly FLAG_TRUNCATED: number;

    /**
     * Starting index into HighlightResult.tokens for this line.
     */
    public tokenOffset: number;
    /**
     * Number of contiguous tokens belonging to this line.
     */
    public tokenCount: number;
    /**
     * Interned lexical state/stack ID at the end of this line.
     */
    public endState: number;
    /**
     * Bitmask of line flags (such as FLAG_TRUNCATED).
     */
    public flags: number;

    /**
     * Construct a per-line entry descriptor.
     * @param tokenOffset Starting index in HighlightResult.tokens.
     * @param tokenCount Number of tokens on this line.
     * @param endState Lexical end-state ID.
     * @param flags Bitmask of line flags.
     */
    public constructor(tokenOffset?: number, tokenCount?: number, endState?: number, flags?: number);

    /**
     * Check whether highlighting on this line was truncated by maxLineBytes.
     * @returns True if truncated.
     */
    public isTruncated(): boolean;
  }

  /**
   * Flat highlight result containing per-line slice descriptors and contiguous tokens.
   */
  export class HighlightResult {
    /**
     * Zero-based starting line index represented by lines[0].
     */
    public startLine: number;
    /**
     * Total line count of the document at query time.
     */
    public totalLineCount: number;
    /**
     * Exact lexical state frontier (exclusive) at query completion.
     */
    public exactFrontierLine: number;
    /**
     * Column encoding used by all tokens in this result.
     */
    public columnUnit: ColumnUnit;
    /**
     * Advance status encountered while satisfying this query.
     */
    public status: AdvanceStatus;
    /**
     * True if tokens were produced via local lookback approximation rather than exact state.
     */
    public isApproximate: boolean;
    /**
     * Per-line token slice descriptors covering `[startLine, startLine + lines.length)`.
     */
    public lines: Array<LineEntry>;
    /**
     * Contiguous flat array of tokens referenced by LineEntry.tokenOffset and LineEntry.tokenCount.
     */
    public tokens: Array<Token>;

    /**
     * Return the total number of tokens across all lines in this result.
     * @returns Total token count.
     */
    public spanCount(): number;

    /**
     * Return the tokens belonging to a relative line index within this result.
     * @param relativeLine Zero-based offset into lines (`0 .. lines.length - 1`).
     * @returns Array of tokens for that line.
     */
    public tokensOfLine(relativeLine: number): Array<Token>;
  }

  /**
   * Result of analyzing a single line with Engine.analyzeLine().
   */
  export class LineAnalyzeResult {
    /**
     * Highlight tokens matched on the analyzed line.
     */
    public tokens: Array<Token>;
    /**
     * Lexical state/stack ID at the end of the analyzed line.
     */
    public endState: number;
    /**
     * Bitmask of line flags (such as LineEntry.FLAG_TRUNCATED).
     */
    public flags: number;

    /**
     * Construct a single-line analysis result.
     * @param tokens Matched tokens on the line.
     * @param endState Lexical end-state ID.
     * @param flags Line flags bitmask.
     */
    public constructor(tokens?: Array<Token>, endState?: number, flags?: number);

    /**
     * Check whether highlighting on this line was truncated by maxLineBytes.
     * @returns True if truncated.
     */
    public isTruncated(): boolean;
  }

  /**
   * Summary returned from Analyzer.applyEdits() and Analyzer.applyEdit().
   */
  export class EditResult {
    /**
     * True if lexical state converged back into the cached reusable tail or reached EOF.
     */
    public converged: boolean;
    /**
     * Zero-based first line whose highlight may have changed.
     */
    public dirtyStartLine: number;
    /**
     * Number of lines whose highlight may have changed.
     */
    public dirtyLineCount: number;
    /**
     * Current exact lexical frontier (exclusive line index).
     */
    public exactFrontierLine: number;

    /**
     * Construct an edit result summary.
     * @param converged Whether lexical states converged.
     * @param dirtyStartLine First potentially dirty line.
     * @param dirtyLineCount Number of potentially dirty lines.
     * @param exactFrontierLine Current exact lexical frontier (exclusive).
     */
    public constructor(converged?: boolean, dirtyStartLine?: number, dirtyLineCount?: number, exactFrontierLine?: number);
  }

  /**
   * Progress summary returned from Analyzer.advanceHighlight() and Analyzer.advanceStructure().
   */
  export class AdvanceResult {
    /**
     * Completion status (COMPLETE, BUDGET_EXCEEDED, or CANCELLED).
     */
    public status: AdvanceStatus;
    /**
     * Updated exact frontier (exclusive line index).
     */
    public exactFrontierLine: number;
    /**
     * Number of lines processed during this call.
     */
    public processedLines: number;
    /**
     * True if any previously cached line state changed during advancement.
     */
    public hasStateChange: boolean;
    /**
     * First line whose cached state changed (valid when hasStateChange is true).
     */
    public changedStartLine: number;
    /**
     * Number of lines in the changed state span (valid when hasStateChange is true).
     */
    public changedLineCount: number;

    /**
     * Construct an advancement progress summary.
     * @param status Completion status.
     * @param exactFrontierLine Updated exact frontier.
     * @param processedLines Number of lines processed.
     * @param hasStateChange Whether any cached line state changed.
     * @param changedStartLine First changed line index.
     * @param changedLineCount Number of changed lines.
     */
    public constructor(status?: AdvanceStatus, exactFrontierLine?: number, processedLines?: number,
                       hasStateChange?: boolean, changedStartLine?: number, changedLineCount?: number);
  }

  /**
   * Per-line scope nesting and indentation metadata.
   */
  export class LineScopeState {
    /**
     * Active scope nesting depth.
     */
    public nestingLevel: number;
    /**
     * Scope transition state of this line.
     */
    public scopeState: ScopeState;
    /**
     * Column where the scope start/end marker occurs (0 for CONTENT lines).
     */
    public scopeColumn: number;
    /**
     * Leading visual indentation level (leading whitespace columns divided by tabSize).
     */
    public indentLevel: number;

    /**
     * Construct a line scope state.
     * @param nestingLevel Active scope nesting depth.
     * @param scopeState Scope transition state.
     * @param scopeColumn Column of the scope marker.
     * @param indentLevel Leading indentation level.
     */
    public constructor(nestingLevel?: number, scopeState?: ScopeState, scopeColumn?: number, indentLevel?: number);
  }

  /**
   * Branch keyword anchor (such as `else`, `elif`, `case`) attached to an indent guide line.
   */
  export class BranchPoint {
    /**
     * Zero-based line index of the branch keyword.
     */
    public line: number;
    /**
     * Zero-based column of the branch keyword.
     */
    public column: number;

    /**
     * Construct a branch point.
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     */
    public constructor(line?: number, column?: number);
  }

  /**
   * Vertical indent guide segment spanning a visible or full line range.
   */
  export class IndentGuideLine {
    /**
     * Guide column offset.
     */
    public column: number;
    /**
     * Inclusive starting line within the queried range.
     */
    public startLine: number;
    /**
     * Inclusive ending line within the queried range.
     */
    public endLine: number;
    /**
     * Nesting level of this guide (0 = outermost).
     */
    public nestingLevel: number;
    /**
     * Matching ScopeRule ID, or -1 for pure-indentation fallback guides.
     */
    public scopeRuleId: number;
    /**
     * True if the scope opened before the queried startLine.
     */
    public continuesBefore: boolean;
    /**
     * True if the scope remains open beyond the queried end line.
     */
    public continuesAfter: boolean;
    /**
     * Visible branch points belonging to this scope.
     */
    public branches: Array<BranchPoint>;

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
    public constructor(column?: number, startLine?: number, endLine?: number, nestingLevel?: number,
                       scopeRuleId?: number, continuesBefore?: boolean, continuesAfter?: boolean);
  }

  /**
   * Indent guide analysis output for a document or visible line slice.
   */
  export class IndentGuideResult {
    /**
     * Zero-based starting line of the queried slice.
     */
    public startLine: number;
    /**
     * Total line count of the document at query time.
     */
    public totalLineCount: number;
    /**
     * Vertical indent guide segments intersecting the queried slice.
     */
    public guideLines: Array<IndentGuideLine>;
    /**
     * Per-line scope states covering `[startLine, startLine + lineStates.length)`.
     */
    public lineStates: Array<LineScopeState>;
  }

  /**
   * Single resolved bracket token with nesting depth and optional partner range.
   */
  export class BracketToken {
    /**
     * Position range of this bracket token.
     */
    public range: TextRange;
    /**
     * Position range of the matching partner bracket, or null when not MATCHED.
     */
    public partnerRange: TextRange | null;
    /**
     * Zero-based bracket nesting depth.
     */
    public depth: number;
    /**
     * Opening or closing direction.
     */
    public kind: BracketKind;
    /**
     * Match resolution state.
     */
    public state: BracketMatchState;

    /**
     * Construct a bracket token.
     * @param range Bracket range.
     * @param partnerRange Matching partner range, or null if unmatched/unknown.
     * @param depth Zero-based nesting depth.
     * @param kind Opening or closing kind.
     * @param state Match resolution state.
     */
    public constructor(range?: TextRange, partnerRange?: TextRange | null, depth?: number,
                       kind?: BracketKind, state?: BracketMatchState);
  }

  /**
   * All bracket tokens occurring on a single line.
   */
  export class LineBrackets {
    /**
     * Ordered list of bracket tokens from left to right on this line.
     */
    public tokens: Array<BracketToken>;

    /**
     * Construct a per-line bracket list.
     * @param tokens Bracket tokens on this line.
     */
    public constructor(tokens?: Array<BracketToken>);
  }

  /**
   * Bracket pair analysis output for a document or visible line slice.
   */
  export class BracketResult {
    /**
     * Zero-based starting line of the queried slice.
     */
    public startLine: number;
    /**
     * Total line count of the document at query time.
     */
    public totalLineCount: number;
    /**
     * Per-line bracket lists covering `[startLine, startLine + lines.length)`.
     */
    public lines: Array<LineBrackets>;
  }

  /**
   * Matched bracket pair coordinates returned by findMatchingBracket().
   */
  export class BracketMatch {
    /**
     * Range of the queried bracket.
     */
    public selfRange: TextRange;
    /**
     * Range of the matching partner bracket.
     */
    public partnerRange: TextRange;

    /**
     * Construct a bracket match pair.
     * @param selfRange Range of the bracket at the queried cursor position.
     * @param partnerRange Range of the matching partner bracket.
     */
    public constructor(selfRange?: TextRange, partnerRange?: TextRange);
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
    public static readonly ERR_JSON_PROPERTY_MISSED: number;
    public static readonly ERR_JSON_PROPERTY_INVALID: number;
    public static readonly ERR_PATTERN_INVALID: number;
    public static readonly ERR_STATE_INVALID: number;
    public static readonly ERR_JSON_INVALID: number;
    public static readonly ERR_FILE_NOT_EXISTS: number;
    public static readonly ERR_FILE_INVALID: number;
    public static readonly ERR_IMPORT_SYNTAX_NOT_FOUND: number;
    public static readonly ERR_STATE_REFERENCE_NOT_FOUND: number;
    public static readonly ERR_INLINE_STYLE_REFERENCE_NOT_FOUND: number;

    /**
     * Numeric ERR_* error code from the SweetLine compiler.
     */
    public errorCode: number;

    /**
     * Construct a syntax compilation error.
     * @param errorCode Numeric ERR_* error code.
     * @param message Human-readable diagnostic message.
     */
    public constructor(errorCode: number, message: string);
  }

  /**
   * Built-in chunked UTF-8 document supporting O(1) local patches and preserved line endings.
   */
  export class Document {
    /**
     * Construct a document with an optional URI/file name and initial text.
     * @param uri Document URI or file name used for syntax routing.
     * @param text Initial document text.
     */
    public constructor(uri?: string, text?: string);

    /**
     * Return the document URI or file name.
     * @returns Document URI string.
     */
    public uri(): string;

    /**
     * Return the total number of lines in the document.
     * @returns Total line count.
     */
    public lineCount(): number;

    /**
     * Replace the entire document content with new text.
     * @param text New full document text.
     */
    public setText(text: string): void;

    /**
     * Reconstruct the complete document text including preserved line endings.
     * @returns Full document text.
     */
    public getText(): string;

    /**
     * Return the text of a single line (excluding trailing line endings).
     * @param line Zero-based line index.
     * @returns Line text, or an empty string if out of range.
     */
    public lineText(line: number): string;

    /**
     * Replace `[range.start, range.end)` with newText and return the resulting LineEdit.
     * @param range Half-open text range to replace.
     * @param newText Replacement text (may contain newlines).
     * @param columnUnit Column encoding of range coordinates (defaults to UTF16_CODE_UNITS).
     * @returns LineEdit describing the affected line topology for Analyzer.applyEdits().
     */
    public patch(range: TextRange, newText: string, columnUnit?: ColumnUnit): LineEdit;

    /**
     * Release the underlying native document immediately.
     */
    public close(): void;
  }

  /**
   * Core incremental document analyzer bound to a compiled syntax and an external LineSource.
   */
  export class Analyzer {
    /**
     * Notify the analyzer of a batch of line edits after the host updates its LineSource.
     * @param edits Array of line edit descriptors.
     * @param localBudget Optional local convergence budget (omitting uses engine default).
     * @returns EditResult containing convergence status, dirty range, and exact frontier.
     */
    public applyEdits(edits: Array<LineEdit>, localBudget?: Budget): EditResult;

    /**
     * Convenience helper for applying a single LineEdit.
     * @param edit Single line edit descriptor.
     * @param localBudget Optional local convergence budget.
     * @returns EditResult containing convergence status, dirty range, and exact frontier.
     */
    public applyEdit(edit: LineEdit, localBudget?: Budget): EditResult;

    /**
     * Incrementally advance the exact lexical frontier through targetLine within budget.
     * @param targetLine Zero-based inclusive target line index.
     * @param budget Optional time, line, byte, and cancellation budget.
     * @returns AdvanceResult reporting status, updated frontier, and state changes.
     */
    public advanceHighlight(targetLine: number, budget?: Budget): AdvanceResult;

    /**
     * Incrementally advance the structural Dyck B-Tree (brackets & scopes) through targetLine.
     * @param targetLine Zero-based inclusive target line index.
     * @param budget Optional time, line, byte, and cancellation budget.
     * @returns AdvanceResult reporting status and updated structural frontier.
     */
    public advanceStructure(targetLine: number, budget?: Budget): AdvanceResult;

    /**
     * Generate highlight tokens for `[startLine, startLine + lineCount)`.
     * @param startLine Zero-based first line of the viewport.
     * @param lineCount Number of lines to highlight.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @param mode Exact or approximate mode when ahead of frontier (defaults to APPROXIMATE).
     * @param budget Optional budget for state advancement.
     * @returns HighlightResult for the requested slice.
     */
    public queryHighlight(startLine: number, lineCount: number, columnUnit?: ColumnUnit,
                          mode?: HighlightMode, budget?: Budget): HighlightResult;

    /**
     * Compute visible indent guides for `[startLine, startLine + lineCount)`.
     * @param startLine Zero-based first line of the viewport.
     * @param lineCount Number of lines to inspect.
     * @param budget Optional budget for advancing unsummarized regions.
     * @returns IndentGuideResult for the requested slice.
     */
    public queryIndentGuides(startLine: number, lineCount: number, budget?: Budget): IndentGuideResult;

    /**
     * Compute bracket pairs for `[startLine, startLine + lineCount)`.
     * @param startLine Zero-based first line of the viewport.
     * @param lineCount Number of lines to inspect.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @param budget Optional budget limiting forward partner search.
     * @returns BracketResult for the requested slice.
     */
    public queryBracketPairs(startLine: number, lineCount: number, columnUnit?: ColumnUnit,
                             budget?: Budget): BracketResult;

    /**
     * Find the matching partner for the bracket at `(line, column)`.
     * @param line Zero-based line index.
     * @param column Zero-based column offset in columnUnit.
     * @param columnUnit Column encoding (defaults to UTF16_CODE_UNITS).
     * @param budget Optional budget for unsummarized regions.
     * @returns BracketMatch on success, or null if no matched bracket sits at `(line, column)`.
     */
    public findMatchingBracket(line: number, column: number, columnUnit?: ColumnUnit,
                               budget?: Budget): BracketMatch | null;

    /**
     * Return the exclusive line index through which exact lexical states are valid.
     * @returns Exclusive highlight frontier line.
     */
    public highlightFrontier(): number;

    /**
     * Return the exclusive line index through which the structural Dyck B-Tree is valid.
     * @returns Exclusive structural frontier line.
     */
    public structureFrontier(): number;

    /**
     * Release the underlying native analyzer immediately.
     */
    public close(): void;
  }

  /**
   * Synchronous high-level facade combining an in-memory Document with an incremental Analyzer.
   */
  export class DocumentAnalyzer {
    /**
     * Highlight the entire document synchronously.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns HighlightResult covering all document lines.
     */
    public analyze(columnUnit?: ColumnUnit): HighlightResult;

    /**
     * Highlight a specific line range.
     * @param range Line range to highlight.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @param mode Exact or approximate mode (defaults to EXACT).
     * @returns HighlightResult for range.
     */
    public analyzeRange(range: LineRange, columnUnit?: ColumnUnit, mode?: HighlightMode): HighlightResult;

    /**
     * Patch the underlying Document and return the updated full-document highlight.
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param columnUnit Column encoding for range and emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns Updated HighlightResult covering all lines.
     */
    public patchAndAnalyze(range: TextRange, newText: string, columnUnit?: ColumnUnit): HighlightResult;

    /**
     * Patch the underlying Document and return the updated highlight for visibleRange.
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param visibleRange Visible viewport range to highlight after patching.
     * @param columnUnit Column encoding for range and emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns Updated HighlightResult for visibleRange.
     */
    public patchAndAnalyzeRange(range: TextRange, newText: string, visibleRange: LineRange,
                                columnUnit?: ColumnUnit): HighlightResult;

    /**
     * Compute indent guides for the entire document.
     * @returns IndentGuideResult covering all lines.
     */
    public analyzeIndentGuides(): IndentGuideResult;

    /**
     * Compute indent guides for a specific line range.
     * @param range Visible line range to analyze.
     * @returns IndentGuideResult for range.
     */
    public analyzeIndentGuidesRange(range: LineRange): IndentGuideResult;

    /**
     * Compute bracket pairs for the entire document.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @returns BracketResult covering all lines.
     */
    public analyzeBracketPairs(columnUnit?: ColumnUnit): BracketResult;

    /**
     * Compute bracket pairs for a specific line range.
     * @param range Visible line range to analyze.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @param budget Optional budget limiting forward partner search.
     * @returns BracketResult for range.
     */
    public analyzeBracketPairsRange(range: LineRange, columnUnit?: ColumnUnit, budget?: Budget): BracketResult;

    /**
     * Find the matching partner bracket at `(line, column)`.
     * @param line Zero-based line index.
     * @param column Zero-based column offset in columnUnit.
     * @param columnUnit Column encoding (defaults to UTF16_CODE_UNITS).
     * @returns BracketMatch on success, or null if unmatched.
     */
    public findMatchingBracket(line: number, column: number, columnUnit?: ColumnUnit): BracketMatch | null;

    /**
     * Return a handle to the underlying shared Document.
     * @returns Document instance, or null if this analyzer is closed.
     */
    public document(): Document | null;

    /**
     * Return a handle to the underlying incremental Analyzer.
     * @returns Analyzer instance, or null if this analyzer is closed.
     */
    public core(): Analyzer | null;

    /**
     * Release the underlying native document analyzer immediately.
     */
    public close(): void;
  }

  /**
   * Grammar compiler, style registry, analyzer factory, and one-shot highlighting facade.
   */
  export class Engine {
    /**
     * Construct a new SweetLine Engine.
     */
    public constructor();

    /**
     * Define a compile-time macro evaluated by `#ifdef` directives in `importSyntax` rules.
     * @param name Macro identifier.
     */
    public defineMacro(name: string): void;

    /**
     * Remove a previously defined compile-time macro.
     * @param name Macro identifier.
     */
    public undefineMacro(name: string): void;

    /**
     * Check whether a compile-time macro is currently defined.
     * @param name Macro identifier.
     * @returns True if defined.
     */
    public isMacroDefined(name: string): boolean;

    /**
     * Bind a style name (such as `"keyword"`) to a numeric style ID in the shared style table.
     * @param name Style name referenced in syntax JSON rules.
     * @param styleId Positive numeric ID emitted in Token.styleId.
     */
    public registerStyle(name: string, styleId: number): void;

    /**
     * Look up the style name registered for styleId.
     * @param styleId Numeric style ID.
     * @returns Registered style name, or `"default"` if unregistered.
     */
    public styleName(styleId: number): string;

    /**
     * Compile and register a syntax definition from JSON text.
     * @param json JSON content of the syntax definition.
     * @param inlineStyle True to compile embedded `styles[]` into the syntax StylePalette (default false).
     * @returns Compiled syntax name.
     * @throws SyntaxCompileError on JSON, schema, regex, state, or style validation error.
     */
    public compileJson(json: string, inlineStyle?: boolean): string;

    /**
     * Compile and register a syntax definition from a JSON file on disk.
     * @param path File system path to the JSON syntax file.
     * @param inlineStyle True to compile embedded `styles[]` into the syntax StylePalette (default false).
     * @returns Compiled syntax name.
     * @throws SyntaxCompileError on file I/O or compilation error.
     */
    public compileFile(path: string, inlineStyle?: boolean): string;

    /**
     * Retrieve the compiled StylePalette for a registered syntax name.
     * @param syntaxName Compiled syntax name (such as `"java"`).
     * @returns StylePalette, or null if the syntax is not found.
     */
    public getPalette(syntaxName: string): StylePalette | null;

    /**
     * Highlight raw text in a single call.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text to highlight.
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns HighlightResult covering all lines.
     */
    public highlightText(syntaxOrFile: string, text: string, columnUnit?: ColumnUnit): HighlightResult;

    /**
     * Analyze a single line starting from startState.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param lineText Single line content (excluding line endings).
     * @param startState Entry lexical state ID (default 0).
     * @param columnUnit Column encoding for emitted tokens (defaults to UTF16_CODE_UNITS).
     * @returns LineAnalyzeResult containing matched tokens, endState, and flags.
     */
    public analyzeLine(syntaxOrFile: string, lineText: string, startState?: number,
                       columnUnit?: ColumnUnit): LineAnalyzeResult;

    /**
     * Compute indent guides for raw text in a single call.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param tabSize Visual tab width in columns (default 4).
     * @returns IndentGuideResult covering all lines.
     */
    public analyzeIndentGuides(syntaxOrFile: string, text: string, tabSize?: number): IndentGuideResult;

    /**
     * Compute bracket pairs for raw text in a single call.
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param columnUnit Column encoding for bracket ranges (defaults to UTF16_CODE_UNITS).
     * @returns BracketResult covering all lines.
     */
    public analyzeBracketPairs(syntaxOrFile: string, text: string, columnUnit?: ColumnUnit): BracketResult;

    /**
     * Create a core incremental Analyzer by routing fileName to a compiled syntax.
     * @param fileName File path or base name (such as `"Main.ets"`).
     * @param lineSource External LineSource providing document lines.
     * @param config Optional analyzer configuration.
     * @returns Analyzer instance, or null if no matching syntax was found.
     */
    public createAnalyzer(fileName: string, lineSource: LineSource, config?: AnalyzerConfig): Analyzer | null;

    /**
     * Create a core incremental Analyzer using an explicit syntax name.
     * @param syntaxName Compiled syntax name (such as `"cpp"`).
     * @param lineSource External LineSource providing document lines.
     * @param config Optional analyzer configuration.
     * @returns Analyzer instance, or null if the syntax was not found.
     */
    public createAnalyzerBySyntax(syntaxName: string, lineSource: LineSource, config?: AnalyzerConfig): Analyzer | null;

    /**
     * Create a DocumentAnalyzer facade for a managed Document.
     * @param document Managed Document instance.
     * @param syntaxOrFile Optional explicit syntax name or file name (omitting routes via document.uri()).
     * @param config Optional analyzer configuration.
     * @returns DocumentAnalyzer instance, or null if no matching syntax was found.
     */
    public createDocumentAnalyzer(document: Document, syntaxOrFile?: string,
                                  config?: AnalyzerConfig): DocumentAnalyzer | null;

    /**
     * Release the underlying native engine immediately.
     */
    public close(): void;
  }
}
