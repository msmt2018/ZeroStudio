export namespace SweetLineBindings {
    /**
     * Wrapper object returned by Emscripten Embind for bound C++ enum values.
     *
     * @typeParam T - Underlying numeric discriminant of the enum member.
     */
    export interface EmbindEnumValue<T extends number = number> {
        /**
         * Numeric enum discriminant matching the underlying C++ enum value.
         */
        readonly value: T;
    }

    /**
     * Base interface for native-backed Embind class instances allocated in WASM memory.
     *
     * @remarks
     * Unlike plain value objects, native-backed Embind objects are not automatically freed
     * by JavaScript garbage collection. Call {@link delete} deterministically (typically
     * inside a `try ... finally` block) to avoid WASM heap leaks.
     */
    export interface EmbindObject {
        /**
         * Destroy the underlying C++ / WASM object and release its native memory.
         */
        delete(): void;

        /**
         * Check whether this native handle has already been deleted.
         *
         * @returns `true` if {@link delete} has already been called; otherwise `false`.
         */
        isDeleted(): boolean;
    }

    // =========================================================================
    // Constants
    // =========================================================================

    /**
     * Bold font bit flag for {@link Style.flags} (`1 << 0`).
     */
    export const STYLE_BOLD: number;

    /**
     * Italic font bit flag for {@link Style.flags} (`1 << 1`).
     */
    export const STYLE_ITALIC: number;

    /**
     * Strikethrough font bit flag for {@link Style.flags} (`1 << 2`).
     */
    export const STYLE_STRIKETHROUGH: number;

    /**
     * Bit flag in {@link LineEntry.flags} indicating the line exceeded
     * {@link AnalyzerConfig.maxLineBytes} and was truncated at a valid UTF-8 boundary (`1 << 0`).
     */
    export const LINE_FLAG_TRUNCATED: number;

    /**
     * {@link SyntaxCompileError.errorCode}: A required JSON property is missing (`-1`).
     */
    export const ERR_JSON_PROPERTY_MISSED: number;

    /**
     * {@link SyntaxCompileError.errorCode}: A JSON property value has an invalid type or value (`-2`).
     */
    export const ERR_JSON_PROPERTY_INVALID: number;

    /**
     * {@link SyntaxCompileError.errorCode}: A rule regular expression pattern failed to compile (`-3`).
     */
    export const ERR_PATTERN_INVALID: number;

    /**
     * {@link SyntaxCompileError.errorCode}: A state definition or fragment include graph is invalid (`-4`).
     */
    export const ERR_STATE_INVALID: number;

    /**
     * {@link SyntaxCompileError.errorCode}: The input syntax text is not valid JSON (`-5`).
     */
    export const ERR_JSON_INVALID: number;

    /**
     * {@link SyntaxCompileError.errorCode}: The syntax file passed to {@link Engine.compileFile} does not exist (`-6`).
     */
    export const ERR_FILE_NOT_EXISTS: number;

    /**
     * {@link SyntaxCompileError.errorCode}: The syntax file could not be read or is empty (`-7`).
     */
    export const ERR_FILE_INVALID: number;

    /**
     * {@link SyntaxCompileError.errorCode}: A syntax referenced by `importSyntax` has not been compiled yet (`-8`).
     */
    export const ERR_IMPORT_SYNTAX_NOT_FOUND: number;

    /**
     * {@link SyntaxCompileError.errorCode}: A referenced `state`, `subState`, or `onLineEndState` does not exist (`-9`).
     */
    export const ERR_STATE_REFERENCE_NOT_FOUND: number;

    /**
     * {@link SyntaxCompileError.errorCode}: An inline-style syntax references a style name not declared in `styles` (`-10`).
     */
    export const ERR_INLINE_STYLE_REFERENCE_NOT_FOUND: number;

    // =========================================================================
    // Enums
    // =========================================================================

    /**
     * Embind enum value type for {@link ColumnUnit}.
     */
    export type ColumnUnitValue = EmbindEnumValue<0 | 1 | 2>;

    /**
     * Accepted input for column unit parameters: either a {@link ColumnUnit} enum member
     * or its raw integer discriminant (`0`, `1`, or `2`).
     */
    export type ColumnUnitInput = ColumnUnitValue | 0 | 1 | 2;

    /**
     * Column coordinate encoding used for tokens, bracket ranges, and document edits.
     *
     * @remarks
     * Unlike the C++ core (which defaults to UTF-8 bytes/code points), the WebAssembly
     * bindings default to {@link ColumnUnit.UTF16_CODE_UNITS} so offsets match JavaScript
     * `String.prototype.slice` and DOM selection indices directly.
     */
    export const ColumnUnit: {
        /**
         * UTF-8 byte offset within the line (zero-cost O(1) conversion). Value: `0`.
         */
        readonly UTF8_BYTES: EmbindEnumValue<0>;
        /**
         * Unicode scalar value (UTF-8 code point) offset within the line. Value: `1`.
         */
        readonly UTF8_CODEPOINTS: EmbindEnumValue<1>;
        /**
         * UTF-16 code unit offset within the line (BMP chars = 1, supplementary/Emoji = 2). Value: `2`.
         */
        readonly UTF16_CODE_UNITS: EmbindEnumValue<2>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, ColumnUnitValue>;
    };

    /**
     * Embind enum value type for {@link LineEnding}.
     */
    export type LineEndingValue = EmbindEnumValue<0 | 1 | 2 | 3>;

    /**
     * Line ending style preserved per line by {@link Document}.
     */
    export const LineEnding: {
        /**
         * No line ending (typically the final line of a document). Value: `0`.
         */
        readonly NONE: EmbindEnumValue<0>;
        /**
         * Unix line feed (`\n`). Value: `1`.
         */
        readonly LF: EmbindEnumValue<1>;
        /**
         * Windows carriage return + line feed (`\r\n`). Value: `2`.
         */
        readonly CRLF: EmbindEnumValue<2>;
        /**
         * Legacy Mac carriage return (`\r`). Value: `3`.
         */
        readonly CR: EmbindEnumValue<3>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, LineEndingValue>;
    };

    /**
     * Embind enum value type for {@link AdvanceStatus}.
     */
    export type AdvanceStatusValue = EmbindEnumValue<0 | 1 | 2>;

    /**
     * Completion status of a budgeted incremental analysis operation.
     */
    export const AdvanceStatus: {
        /**
         * Requested target line or viewport was completely analyzed. Value: `0`.
         */
        readonly COMPLETE: EmbindEnumValue<0>;
        /**
         * Analysis paused early because the configured line, byte, or time budget was exhausted. Value: `1`.
         */
        readonly BUDGET_EXCEEDED: EmbindEnumValue<1>;
        /**
         * Analysis stopped early because a cooperative cancellation flag was set. Value: `2`.
         */
        readonly CANCELLED: EmbindEnumValue<2>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, AdvanceStatusValue>;
    };

    /**
     * Embind enum value type for {@link HighlightMode}.
     */
    export type HighlightModeValue = EmbindEnumValue<0 | 1>;

    /**
     * Accepted input for highlight mode parameters: either a {@link HighlightMode} enum member
     * or its raw integer discriminant (`0` or `1`).
     */
    export type HighlightModeInput = HighlightModeValue | 0 | 1;

    /**
     * Accuracy mode when querying highlight tokens for a viewport ahead of the exact lexical frontier.
     */
    export const HighlightMode: {
        /**
         * Strictly advance the exact lexical frontier through the viewport end (subject to budget). Value: `0`.
         */
        readonly EXACT: EmbindEnumValue<0>;
        /**
         * Immediately approximate via local lookback ({@link AnalyzerConfig.approximateLookback} lines)
         * if the exact lexical frontier has not yet reached the viewport. Value: `1`.
         */
        readonly APPROXIMATE: EmbindEnumValue<1>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, HighlightModeValue>;
    };

    /**
     * Embind enum value type for {@link ScopeState}.
     */
    export type ScopeStateValue = EmbindEnumValue<0 | 1 | 2>;

    /**
     * Structural scope transition state of a line in indent guide analysis.
     */
    export const ScopeState: {
        /**
         * The line opens a new scope block. Value: `0`.
         */
        readonly START: EmbindEnumValue<0>;
        /**
         * The line closes an open scope block. Value: `1`.
         */
        readonly END: EmbindEnumValue<1>;
        /**
         * Regular content line inside the current scope depth. Value: `2`.
         */
        readonly CONTENT: EmbindEnumValue<2>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, ScopeStateValue>;
    };

    /**
     * Embind enum value type for {@link BracketKind}.
     */
    export type BracketKindValue = EmbindEnumValue<0 | 1>;

    /**
     * Direction of a bracket token.
     */
    export const BracketKind: {
        /**
         * Opening bracket delimiter (e.g. `(`, `[`, `{`). Value: `0`.
         */
        readonly OPEN: EmbindEnumValue<0>;
        /**
         * Closing bracket delimiter (e.g. `)`, `]`, `}`). Value: `1`.
         */
        readonly CLOSE: EmbindEnumValue<1>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, BracketKindValue>;
    };

    /**
     * Embind enum value type for {@link BracketMatchState}.
     */
    export type BracketMatchStateValue = EmbindEnumValue<0 | 1 | 2>;

    /**
     * Partner resolution state of a {@link BracketToken}.
     */
    export const BracketMatchState: {
        /**
         * Matching partner bracket was located; {@link BracketToken.partnerRange} is valid. Value: `0`.
         */
        readonly MATCHED: EmbindEnumValue<0>;
        /**
         * No matching partner exists anywhere in the document. Value: `1`.
         */
        readonly UNMATCHED: EmbindEnumValue<1>;
        /**
         * Forward search stopped before EOF due to budget exhaustion. Value: `2`.
         */
        readonly UNKNOWN: EmbindEnumValue<2>;
        /**
         * Reverse lookup table mapping numeric discriminants to enum member objects.
         */
        readonly values: Record<number, BracketMatchStateValue>;
    };

    // =========================================================================
    // Error & Value Objects (Plain JS objects; automatically garbage-collected)
    // =========================================================================

    /**
     * JavaScript `Error` thrown by {@link Engine.compileJson} and {@link Engine.compileFile}
     * when a syntax definition fails validation or compilation.
     */
    export interface SyntaxCompileError extends Error {
        /**
         * Fixed error name `"SyntaxCompileError"`.
         */
        name: "SyntaxCompileError";

        /**
         * Machine-readable error code matching one of the `ERR_*` module constants.
         */
        errorCode: number;
    }

    /**
     * Zero-based `(line, column)` position within a document.
     */
    export interface Position {
        /**
         * Zero-based line index.
         */
        line: number;

        /**
         * Zero-based column offset within the line (in the active {@link ColumnUnit}).
         */
        column: number;
    }

    /**
     * Half-open text range `[start, end)` within a document.
     */
    export interface Range {
        /**
         * Inclusive start position.
         */
        start: Position;

        /**
         * Exclusive end position.
         */
        end: Position;
    }

    /**
     * Contiguous slice of lines `[startLine, startLine + lineCount)`.
     */
    export interface LineRange {
        /**
         * Zero-based index of the first line in the slice.
         */
        startLine: number;

        /**
         * Number of lines covered by the slice.
         */
        lineCount: number;
    }

    /**
     * Lightweight line-topology edit descriptor passed to {@link Analyzer.applyEdit}
     * after the host mutates its external {@link LineSource} storage.
     */
    export interface LineEdit {
        /**
         * Inclusive zero-based index of the first affected line.
         */
        startLine: number;

        /**
         * Inclusive zero-based index of the last affected line before the edit.
         */
        oldEndLine: number;

        /**
         * Inclusive zero-based index of the last affected line after the edit.
         */
        newEndLine: number;
    }

    /**
     * Cooperative work budget for incremental frontier advancement and structural queries.
     *
     * @remarks
     * A field set to `0` means no limit for that dimension.
     */
    export interface Budget {
        /**
         * Maximum number of lines to process (`0` = unlimited).
         */
        maxLines: number;

        /**
         * Maximum number of UTF-8 bytes to process (`0` = unlimited).
         */
        maxBytes: number;

        /**
         * Maximum wall-clock duration in microseconds (`0` = unlimited).
         */
        maxMicroseconds: number;
    }

    /**
     * Partial {@link Budget} accepted by Embind methods; omitted fields default to `0` (unlimited).
     */
    export type BudgetInput = Partial<Budget>;

    /**
     * Runtime configuration for {@link Analyzer}, {@link DocumentAnalyzer}, and one-shot {@link Engine} queries.
     */
    export interface AnalyzerConfig {
        /**
         * Visual tab width in columns used for indent guide calculations. Default: `4`.
         */
        tabSize: number;

        /**
         * Per-line safety truncation threshold in UTF-8 bytes (`0` disables truncation). Default: `16384`.
         */
        maxLineBytes: number;

        /**
         * Oniguruma per-match backtracking retry cap (`0` uses library default). Default: `100000`.
         */
        regexRetryLimit: number;

        /**
         * Number of preceding lines scanned when approximating unreached viewports in
         * {@link HighlightMode.APPROXIMATE} mode. Default: `64`.
         */
        approximateLookback: number;

        /**
         * Whether structural indent guide analysis is enabled. Default: `true`.
         */
        enableIndentGuides: boolean;

        /**
         * Whether structural bracket pair analysis is enabled. Default: `true`.
         */
        enableBracketPairs: boolean;
    }

    /**
     * Partial {@link AnalyzerConfig} accepted by Embind methods; omitted fields use {@link defaultAnalyzerConfig} defaults.
     */
    export type AnalyzerConfigInput = Partial<AnalyzerConfig>;

    /**
     * Full highlight query options object.
     */
    export interface HighlightQueryOptions {
        /**
         * Column encoding for emitted token positions. Default: {@link ColumnUnit.UTF16_CODE_UNITS}.
         */
        columnUnit: ColumnUnitValue;

        /**
         * Exact vs. approximate fallback behavior when querying ahead of the exact frontier.
         * Default: {@link HighlightMode.APPROXIMATE}.
         */
        mode: HighlightModeValue;

        /**
         * Time/line/byte budget constraining state advancement during the query.
         */
        budget: Budget;
    }

    /**
     * Options object passed to {@link Analyzer.queryHighlight} and {@link Analyzer.queryHighlightInto}.
     */
    export interface HighlightQueryOptionsInput {
        /**
         * Column encoding for emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         */
        columnUnit?: ColumnUnitInput;

        /**
         * Exact vs. approximate fallback mode. Defaults to {@link HighlightMode.APPROXIMATE}.
         */
        mode?: HighlightModeInput;

        /**
         * Optional budget limiting frontier advancement during the query. Defaults to unlimited.
         */
        budget?: BudgetInput;
    }

    /**
     * Static visual style definition embedded in an inline-style syntax {@link StylePalette}.
     */
    export interface Style {
        /**
         * Foreground color in `0xAARRGGBB` ARGB format (`0` means unspecified).
         */
        foreground: number;

        /**
         * Background color in `0xAARRGGBB` ARGB format (`0` means unspecified).
         */
        background: number;

        /**
         * Bitmask combining {@link STYLE_BOLD}, {@link STYLE_ITALIC}, and {@link STYLE_STRIKETHROUGH}.
         */
        flags: number;

        /**
         * `true` if the bold flag is set.
         */
        isBold: boolean;

        /**
         * `true` if the italic flag is set.
         */
        isItalic: boolean;

        /**
         * `true` if the strikethrough flag is set.
         */
        isStrikethrough: boolean;
    }

    /**
     * Dense style lookup table attached to a compiled syntax and indexed directly by {@link Token.styleId}.
     */
    export interface StylePalette {
        /**
         * Registered style names indexed by `styleId` (index `0` is always `"default"`).
         */
        names: string[];

        /**
         * Inline {@link Style} definitions indexed by `styleId` when {@link hasInlineStyles} is `true`.
         */
        styles: Style[];

        /**
         * `true` if this syntax was compiled with inline styles enabled (`inlineStyle = true`).
         */
        hasInlineStyles: boolean;
    }

    /**
     * Single highlight token span within a line.
     */
    export interface Token {
        /**
         * Zero-based starting column offset within the line (in the query's {@link ColumnUnit}).
         */
        start: number;

        /**
         * Token length in the query's {@link ColumnUnit}.
         */
        length: number;

        /**
         * Numeric style ID (`0` = unstyled/default; positive values index into the host theme or {@link StylePalette}).
         */
        styleId: number;

        /**
         * Reserved token bit flags.
         */
        flags: number;
    }

    /**
     * Per-line index metadata stored inside a {@link HighlightResult}.
     */
    export interface LineEntry {
        /**
         * Starting element index into {@link HighlightResult.tokens} for this line.
         */
        tokenOffset: number;

        /**
         * Number of contiguous tokens belonging to this line.
         */
        tokenCount: number;

        /**
         * Interned lexical state/stack ID at the end of this line.
         */
        endState: number;

        /**
         * Bitmask of per-line flags (such as {@link LINE_FLAG_TRUNCATED}).
         */
        flags: number;

        /**
         * `true` if highlighting on this line was truncated at {@link AnalyzerConfig.maxLineBytes}.
         */
        isTruncated: boolean;
    }

    /**
     * Convergence and dirty-range summary returned by {@link Analyzer.applyEdit} and {@link Analyzer.applyEdits}.
     */
    export interface EditResult {
        /**
         * `true` if lexical state converged back into the cached reusable tail or reached EOF within the local budget.
         */
        converged: boolean;

        /**
         * Zero-based first line whose highlight may have changed.
         */
        dirtyStartLine: number;

        /**
         * Number of lines whose highlight may have changed.
         */
        dirtyLineCount: number;

        /**
         * Current exact lexical frontier (exclusive line index).
         */
        exactFrontierLine: number;
    }

    /**
     * Progress summary returned by {@link Analyzer.advanceHighlight} and {@link Analyzer.advanceStructure}.
     */
    export interface AdvanceResult {
        /**
         * Completion status ({@link AdvanceStatus.COMPLETE}, {@link AdvanceStatus.BUDGET_EXCEEDED}, or {@link AdvanceStatus.CANCELLED}).
         */
        status: AdvanceStatusValue;

        /**
         * New exact frontier (exclusive line index).
         */
        exactFrontierLine: number;

        /**
         * Number of lines processed during this call.
         */
        processedLines: number;

        /**
         * `true` if any previously cached line state changed during advancement.
         */
        hasStateChange: boolean;

        /**
         * First line whose cached state changed (valid when {@link hasStateChange} is `true`).
         */
        changedStartLine: number;

        /**
         * Number of lines in the changed state span (valid when {@link hasStateChange} is `true`).
         */
        changedLineCount: number;
    }

    /**
     * Per-line structural scope nesting and visual indentation metadata.
     */
    export interface LineScopeState {
        /**
         * Active scope nesting depth on this line.
         */
        nestingLevel: number;

        /**
         * Scope transition state of this line ({@link ScopeState.START}, {@link ScopeState.END}, or {@link ScopeState.CONTENT}).
         */
        scopeState: ScopeStateValue;

        /**
         * Column where the scope start/end marker occurs (`0` for {@link ScopeState.CONTENT} lines).
         */
        scopeColumn: number;

        /**
         * Leading visual indentation level (leading whitespace columns divided by {@link AnalyzerConfig.tabSize}).
         */
        indentLevel: number;
    }

    /**
     * Branch keyword marker (e.g. `else`, `elif`, `case`) attached to an {@link IndentGuideLine}.
     */
    export interface BranchPoint {
        /**
         * Zero-based line index of the branch keyword.
         */
        line: number;

        /**
         * Zero-based column of the branch keyword.
         */
        column: number;
    }

    /**
     * Vertical indent guide segment intersecting the queried line range.
     */
    export interface IndentGuideLine {
        /**
         * Visual column offset of the vertical guide line.
         */
        column: number;

        /**
         * Inclusive zero-based starting line within the queried range.
         */
        startLine: number;

        /**
         * Inclusive zero-based ending line within the queried range.
         */
        endLine: number;

        /**
         * Nesting depth of this guide (`0` = outermost scope).
         */
        nestingLevel: number;

        /**
         * Matching syntax scope rule ID, or `-1` for indentation-based fallback guides.
         */
        scopeRuleId: number;

        /**
         * `true` if the underlying scope opened before the queried `startLine`.
         */
        continuesBefore: boolean;

        /**
         * `true` if the underlying scope remains open past the queried end line.
         */
        continuesAfter: boolean;

        /**
         * Visible branch keyword anchors belonging to this scope.
         */
        branches: BranchPoint[];
    }

    /**
     * Indent guide analysis result for a full document or visible slice.
     * Returned as a plain JS object (no `delete()` required).
     */
    export interface IndentGuideResult {
        /**
         * Zero-based starting line of the queried slice.
         */
        startLine: number;

        /**
         * Total line count of the document at query time.
         */
        totalLineCount: number;

        /**
         * Vertical indent guide segments intersecting the queried slice.
         */
        guideLines: IndentGuideLine[];

        /**
         * Per-line scope states covering `[startLine, startLine + lineStates.length)`.
         */
        lineStates: LineScopeState[];
    }

    /**
     * Single bracket token with nesting depth and partner resolution metadata.
     */
    export interface BracketToken {
        /**
         * Position range of this bracket token (in the requested {@link ColumnUnit}).
         */
        range: Range;

        /**
         * Position range of the matching partner bracket (valid when {@link state} is {@link BracketMatchState.MATCHED}).
         */
        partnerRange: Range;

        /**
         * Zero-based bracket nesting depth (useful for rainbow bracket coloring).
         */
        depth: number;

        /**
         * Opening or closing bracket direction.
         */
        kind: BracketKindValue;

        /**
         * Partner match resolution state.
         */
        state: BracketMatchStateValue;
    }

    /**
     * Ordered bracket tokens occurring on a single line.
     */
    export interface LineBrackets {
        /**
         * Left-to-right list of bracket tokens on this line.
         */
        tokens: BracketToken[];
    }

    /**
     * Bracket pair analysis result for a full document or visible slice.
     * Returned as a plain JS object (no `delete()` required).
     */
    export interface BracketResult {
        /**
         * Zero-based starting line of the queried slice.
         */
        startLine: number;

        /**
         * Total line count of the document at query time.
         */
        totalLineCount: number;

        /**
         * Per-line bracket lists covering `[startLine, startLine + lines.length)`.
         */
        lines: LineBrackets[];
    }

    /**
     * Result returned by `findMatchingBracket(line, column)` on {@link Analyzer} or {@link DocumentAnalyzer}.
     */
    export interface BracketMatch {
        /**
         * `true` if `(line, column)` sits on a matched bracket and {@link selfRange}/{@link partnerRange} are populated.
         */
        matched: boolean;

        /**
         * Range of the bracket at the queried position (valid when {@link matched} is `true`).
         */
        selfRange: Range;

        /**
         * Range of the matching partner bracket (valid when {@link matched} is `true`).
         */
        partnerRange: Range;
    }

    /**
     * Result of stateless single-line highlighting returned by {@link Engine.analyzeLine}.
     */
    export interface LineAnalyzeResult {
        /**
         * Line metadata entry produced for this line.
         */
        entry: LineEntry;

        /**
         * Matched highlight tokens on this line.
         */
        tokens: Token[];

        /**
         * Lexical end state ID to pass as `startState` for the next line.
         */
        endState: number;

        /**
         * `true` if this line was truncated at {@link AnalyzerConfig.maxLineBytes}.
         */
        isTruncated: boolean;
    }

    /**
     * Compiled syntax metadata returned by {@link Engine.compileJson}, {@link Engine.compileFile},
     * {@link Engine.findSyntaxByName}, and {@link Engine.findSyntaxByFileName}.
     */
    export interface SyntaxInfo {
        /**
         * Canonical syntax name declared in the grammar JSON (e.g. `"java"`, `"typescript"`).
         */
        name: string;

        /**
         * Exact base file names routed to this syntax (e.g. `["CMakeLists.txt"]`).
         */
        fileNames: string[];

        /**
         * File name suffixes routed to this syntax (e.g. `[".ts", ".mts"]`).
         */
        fileSuffixes: string[];

        /**
         * Regular expression patterns matched against base file names.
         */
        fileNamePatterns: string[];

        /**
         * `true` if the syntax was compiled with embedded inline styles.
         */
        hasInlineStyles: boolean;

        /**
         * `true` if the syntax uses push/pop stack (PDA) state transitions.
         */
        hasPdaTransitions: boolean;

        /**
         * `true` if the syntax defines a `"default"` initial state.
         */
        hasDefaultState: boolean;

        /**
         * Style name and inline style lookup table for this syntax.
         */
        palette: StylePalette;
    }

    /**
     * External JavaScript line provider bridged into the C++ core `LineSource` interface.
     *
     * @remarks
     * Editors that manage their own text buffer (such as a PieceTree or line array) can pass
     * an object implementing this interface to {@link Engine.createAnalyzer} to avoid duplicating
     * document text inside a {@link Document}.
     */
    export interface LineSource {
        /**
         * Return the total number of lines currently in the document.
         *
         * @returns Current line count (non-negative integer).
         */
        lineCount(): number;

        /**
         * Read the content of a single line (excluding trailing `\r` / `\n`).
         *
         * @param line - Zero-based line index to read.
         * @returns Line text string, or `null` / `undefined` / `false` if `line` is out of range.
         */
        readLine(line: number): string | null | undefined | false;
    }

    // =========================================================================
    // Module Helper Functions
    // =========================================================================

    /**
     * Return a fresh copy of the default {@link AnalyzerConfig}.
     *
     * @returns Default analyzer configuration object.
     */
    export function defaultAnalyzerConfig(): AnalyzerConfig;

    /**
     * Return a fresh copy of the default unlimited {@link Budget} (`{ maxLines: 0, maxBytes: 0, maxMicroseconds: 0 }`).
     *
     * @returns Default budget object.
     */
    export function defaultBudget(): Budget;

    // =========================================================================
    // Native-Backed Embind Classes (Require explicit `delete()`)
    // =========================================================================

    /**
     * Flat reusable highlight output buffer returned by {@link Engine}, {@link Analyzer}, and {@link DocumentAnalyzer}.
     *
     * @remarks
     * Native-backed Embind class: call {@link delete} when finished. For hot viewport rendering
     * loops, allocate one `HighlightResult` and reuse it across frames with {@link Analyzer.queryHighlightInto}
     * to avoid C++ vector reallocations.
     */
    export class HighlightResult implements EmbindObject {
        /**
         * Allocate an empty reusable `HighlightResult` buffer (for use with {@link Analyzer.queryHighlightInto}).
         */
        constructor();

        /**
         * Zero-based document line index represented by relative line `0`.
         */
        readonly startLine: number;

        /**
         * Total line count of the document at query time.
         */
        readonly totalLineCount: number;

        /**
         * Exact lexical state frontier (exclusive line index) at query completion.
         */
        readonly exactFrontierLine: number;

        /**
         * Column coordinate unit used by all tokens in this result.
         */
        readonly columnUnit: ColumnUnitValue;

        /**
         * Advancement status encountered while satisfying this query.
         */
        readonly status: AdvanceStatusValue;

        /**
         * `true` if tokens were produced via local lookback approximation rather than exact lexical state.
         */
        readonly isApproximate: boolean;

        /**
         * All per-line metadata entries materialized as a JS array.
         * For high-frequency rendering, prefer {@link lineEntriesInt32} to avoid per-line JS object allocations.
         */
        readonly lines: LineEntry[];

        /**
         * All tokens across all lines materialized as a JS array.
         * For high-frequency rendering, prefer {@link tokensInt32} or {@link rawTokensView}.
         */
        readonly tokens: Token[];

        /**
         * Return the total number of highlight tokens across all lines in this result.
         *
         * @returns Total token count.
         */
        spanCount(): number;

        /**
         * Return the number of lines contained in this result slice.
         *
         * @returns Line count in this slice.
         */
        lineCount(): number;

        /**
         * Retrieve per-line metadata at a relative line index within this result.
         *
         * @param relativeLine - Zero-based offset into this result slice (`0 .. lineCount() - 1`).
         * @returns Line metadata entry (zero-initialized if `relativeLine` is out of range).
         */
        lineAt(relativeLine: number): LineEntry;

        /**
         * Retrieve a single token by flat index across the entire result.
         *
         * @param index - Zero-based index into the flat token buffer (`0 .. spanCount() - 1`).
         * @returns Token value object (zero-initialized if `index` is out of range).
         */
        tokenAt(index: number): Token;

        /**
         * Materialize all tokens for a single relative line as plain JS {@link Token} objects.
         *
         * @param relativeLine - Zero-based offset into this result slice (`0 .. lineCount() - 1`).
         * @returns Array of tokens on that line (empty array if out of range).
         */
        tokensOfLine(relativeLine: number): Token[];

        /**
         * Copy all tokens into an independent flat `Int32Array` with 4 integers per token:
         * `[start, length, styleId, flags, ...]`.
         *
         * @remarks
         * Because this copies into a standalone JS typed array, the returned buffer remains
         * safe to read even after this `HighlightResult` is deleted or WASM memory grows.
         *
         * @returns Flat `Int32Array` of length `spanCount() * 4`.
         */
        tokensInt32(): Int32Array;

        /**
         * Copy the tokens of a single relative line into an independent flat `Int32Array`
         * with 4 integers per token: `[start, length, styleId, flags, ...]`.
         *
         * @param relativeLine - Zero-based offset into this result slice (`0 .. lineCount() - 1`).
         * @returns Flat `Int32Array` of length `lineAt(relativeLine).tokenCount * 4` (empty if out of range).
         */
        lineTokensInt32(relativeLine: number): Int32Array;

        /**
         * Copy all per-line metadata entries into an independent flat `Int32Array` with 4 integers per line:
         * `[tokenOffset, tokenCount, endState, flags, ...]`.
         *
         * @returns Flat `Int32Array` of length `lineCount() * 4`.
         */
        lineEntriesInt32(): Int32Array;

        /**
         * Return a zero-copy `Uint32Array` view directly over the WASM heap token buffer.
         *
         * @remarks
         * Each 12-byte C++ `Token` is represented as 3 consecutive `uint32` words:
         * - `view[i * 3 + 0]`: `start`
         * - `view[i * 3 + 1]`: `length`
         * - `view[i * 3 + 2]`: `styleId | (flags << 16)` (so `styleId = word & 0xffff`, `flags = word >>> 16`)
         *
         * **Lifetime warning:** This view points directly into linear WASM memory and becomes
         * invalid immediately if this `HighlightResult` is mutated/cleared/deleted or if any
         * allocation causes WASM memory to grow. Consume it synchronously before making further
         * WASM calls.
         *
         * @returns Zero-copy `Uint32Array` view of length `spanCount() * 3`.
         */
        rawTokensView(): Uint32Array;

        /**
         * Clear all lines and tokens while retaining allocated native vector capacity for reuse.
         */
        clear(): void;

        /**
         * Destroy the underlying native `HighlightResult` and release its WASM memory.
         */
        delete(): void;

        /**
         * Check whether this handle has already been deleted.
         */
        isDeleted(): boolean;
    }

    /**
     * Built-in chunked in-memory document with O(1) local patches and preserved per-line endings.
     *
     * @remarks
     * Native-backed Embind class: call {@link delete} when finished. Can be paired with
     * {@link Engine.createDocumentAnalyzer} for synchronous incremental editing and highlighting.
     */
    export class Document implements EmbindObject {
        /**
         * Construct an empty document with an empty URI.
         */
        constructor();

        /**
         * Construct an empty document with the specified URI or file name.
         *
         * @param uri - Document URI or file name used for automatic syntax routing (e.g. `"file:///Main.java"`).
         */
        constructor(uri: string);

        /**
         * Construct a document with a URI and initial UTF-8 text content.
         *
         * @param uri - Document URI or file name used for automatic syntax routing.
         * @param text - Initial document text (LF, CRLF, and CR line endings are preserved per line).
         */
        constructor(uri: string, text: string);

        /**
         * Return the document URI or file name.
         *
         * @returns Document URI string.
         */
        uri(): string;

        /**
         * Return the total number of lines currently in the document.
         *
         * @returns Total line count.
         */
        lineCount(): number;

        /**
         * Replace the entire document content with new text.
         *
         * @param text - New document content.
         */
        setText(text: string): void;

        /**
         * Reconstruct and return the complete document text including all preserved line endings.
         *
         * @returns Full document text.
         */
        getText(): string;

        /**
         * Return the text of a single line excluding its trailing line ending.
         *
         * @param line - Zero-based line index.
         * @returns Line content without `\r` / `\n`, or `""` if out of range.
         */
        lineText(line: number): string;

        /**
         * Return the preserved line ending style of a specific line.
         *
         * @param line - Zero-based line index.
         * @returns {@link LineEnding} value for `line`, or {@link LineEnding.NONE} if out of range.
         */
        lineEnding(line: number): LineEndingValue;

        /**
         * Return the text of a specific line concatenated with its preserved line ending.
         *
         * @param line - Zero-based line index.
         * @returns Line text plus line ending, or `""` if out of range.
         */
        lineTextWithEnding(line: number): string;

        /**
         * Replace the text within `[range.start, range.end)` with `newText`.
         *
         * @param range - Half-open range to replace.
         * @param newText - Replacement text (may contain newlines).
         * @param columnUnit - Column encoding of `range` coordinates. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns {@link LineEdit} describing the affected line topology for {@link Analyzer.applyEdit}.
         */
        patch(range: Range, newText: string, columnUnit?: ColumnUnitInput): LineEdit;

        /**
         * Insert text at `pos`.
         *
         * @param pos - Insertion position.
         * @param text - Text to insert (may contain newlines).
         * @param columnUnit - Column encoding of `pos`. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns {@link LineEdit} describing the affected line topology.
         */
        insert(pos: Position, text: string, columnUnit?: ColumnUnitInput): LineEdit;

        /**
         * Delete the text within `[range.start, range.end)`.
         *
         * @param range - Half-open range to remove.
         * @param columnUnit - Column encoding of `range` coordinates. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns {@link LineEdit} describing the affected line topology.
         */
        remove(range: Range, columnUnit?: ColumnUnitInput): LineEdit;

        /**
         * Append text to the end of the document.
         *
         * @param text - Text to append.
         * @returns {@link LineEdit} describing the affected line topology.
         */
        append(text: string): LineEdit;

        /**
         * Destroy this `Document` handle and release its native reference.
         */
        delete(): void;

        /**
         * Check whether this handle has already been deleted.
         */
        isDeleted(): boolean;
    }

    /**
     * Core incremental document analyzer bound to a compiled syntax and an external {@link LineSource}
     * (or obtained from {@link DocumentAnalyzer.core}).
     *
     * @remarks
     * Stores only compact per-line lexical end-states and a Dyck Monoid B-Tree for structural
     * bracket/scope queries, generating highlight tokens on demand for the visible viewport.
     * Native-backed Embind class: call {@link delete} when finished.
     */
    export class Analyzer implements EmbindObject {
        /**
         * Notify the analyzer of a single line-topology edit after updating the backing {@link LineSource},
         * then run an optional bounded local convergence pass to reuse cached trailing states.
         *
         * @param edit - Line edit descriptor covering the mutated range.
         * @param localBudget - Optional convergence budget. Defaults to `{ maxLines: 16, maxBytes: 0, maxMicroseconds: 150 }`;
         *   pass `{}` (all zeros) to defer advancement entirely.
         * @returns {@link EditResult} with convergence status, dirty line span, and updated frontier.
         */
        applyEdit(edit: LineEdit, localBudget?: BudgetInput): EditResult;

        /**
         * Notify the analyzer of a batch of line-topology edits after updating the backing {@link LineSource}.
         *
         * @param edits - Array of line edit descriptors.
         * @param localBudget - Optional convergence budget. Defaults to `{ maxLines: 16, maxBytes: 0, maxMicroseconds: 150 }`.
         * @returns {@link EditResult} with convergence status, dirty line span, and updated frontier.
         */
        applyEdits(edits: LineEdit[], localBudget?: BudgetInput): EditResult;

        /**
         * Incrementally advance the exact lexical state frontier through `targetLine` (inclusive) within `budget`.
         *
         * @param targetLine - Zero-based inclusive target line index.
         * @param budget - Optional time/line/byte budget (default unlimited).
         * @returns {@link AdvanceResult} reporting completion status, new frontier, and any state changes.
         */
        advanceHighlight(targetLine: number, budget?: BudgetInput): AdvanceResult;

        /**
         * Incrementally advance the structural Dyck B-Tree (brackets and indent guides) through `targetLine`
         * (inclusive) within `budget`.
         *
         * @param targetLine - Zero-based inclusive target line index.
         * @param budget - Optional time/line/byte budget (default unlimited).
         * @returns {@link AdvanceResult} reporting completion status and new structural frontier.
         */
        advanceStructure(targetLine: number, budget?: BudgetInput): AdvanceResult;

        /**
         * Generate highlight tokens for `[startLine, startLine + lineCount)` and return a newly allocated
         * {@link HighlightResult}.
         *
         * @remarks
         * The caller owns the returned {@link HighlightResult} and must call `.delete()` on it.
         * To avoid per-frame allocations, prefer {@link queryHighlightInto} with a reused buffer.
         *
         * @param startLine - Zero-based first line of the queried viewport.
         * @param lineCount - Number of lines to highlight.
         * @param options - Optional column unit (defaults to UTF-16), exact/approximate mode (defaults to `APPROXIMATE`), and budget.
         * @returns Newly allocated {@link HighlightResult} covering the requested slice.
         */
        queryHighlight(startLine: number, lineCount: number, options?: HighlightQueryOptionsInput): HighlightResult;

        /**
         * Generate highlight tokens for `[startLine, startLine + lineCount)` into a caller-owned
         * reusable {@link HighlightResult} buffer.
         *
         * @param startLine - Zero-based first line of the queried viewport.
         * @param lineCount - Number of lines to highlight.
         * @param out - Reusable {@link HighlightResult} buffer cleared and populated in place.
         * @param options - Optional column unit (defaults to UTF-16), exact/approximate mode (defaults to `APPROXIMATE`), and budget.
         */
        queryHighlightInto(
            startLine: number,
            lineCount: number,
            out: HighlightResult,
            options?: HighlightQueryOptionsInput,
        ): void;

        /**
         * Compute visible indent guides for `[startLine, startLine + lineCount)`.
         *
         * @param startLine - Zero-based first line of the queried viewport.
         * @param lineCount - Number of lines to inspect.
         * @param budget - Optional budget limiting advancement of unsummarized regions (default unlimited).
         * @returns Plain JS {@link IndentGuideResult} (no `delete()` required).
         */
        queryIndentGuides(startLine: number, lineCount: number, budget?: BudgetInput): IndentGuideResult;

        /**
         * Compute bracket pairs for `[startLine, startLine + lineCount)` with arbitrary-distance partner resolution.
         *
         * @param startLine - Zero-based first line of the queried viewport.
         * @param lineCount - Number of lines to inspect.
         * @param columnUnit - Column encoding for bracket ranges. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param budget - Optional budget; stopping before EOF marks unresolved opens as {@link BracketMatchState.UNKNOWN}.
         * @returns Plain JS {@link BracketResult} (no `delete()` required).
         */
        queryBracketPairs(
            startLine: number,
            lineCount: number,
            columnUnit?: ColumnUnitInput,
            budget?: BudgetInput,
        ): BracketResult;

        /**
         * Find the matching partner for the bracket at `(line, column)` in O(log N) over arbitrary distances.
         *
         * @param line - Zero-based line index of the cursor or bracket.
         * @param column - Zero-based column offset in `columnUnit`.
         * @param columnUnit - Column encoding of `column` and returned ranges. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param budget - Optional budget for any unsummarized leaves along the search path.
         * @returns Plain JS {@link BracketMatch} indicating whether a matched bracket was found.
         */
        findMatchingBracket(
            line: number,
            column: number,
            columnUnit?: ColumnUnitInput,
            budget?: BudgetInput,
        ): BracketMatch;

        /**
         * Return the exclusive line index through which exact lexical states are currently valid.
         *
         * @returns Exclusive highlight frontier line index.
         */
        highlightFrontier(): number;

        /**
         * Return the exclusive line index through which the structural Dyck B-Tree is currently valid.
         *
         * @returns Exclusive structural frontier line index.
         */
        structureFrontier(): number;

        /**
         * Return a snapshot of the active {@link AnalyzerConfig} bound to this analyzer.
         *
         * @returns Active analyzer configuration.
         */
        config(): AnalyzerConfig;

        /**
         * Return the {@link StylePalette} of the syntax bound to this analyzer.
         *
         * @returns Plain JS {@link StylePalette}, or `null` if unavailable.
         */
        palette(): StylePalette | null;

        /**
         * Destroy this `Analyzer` handle and release its native reference (and retained JS {@link LineSource}).
         */
        delete(): void;

        /**
         * Check whether this handle has already been deleted.
         */
        isDeleted(): boolean;
    }

    /**
     * Synchronous high-level facade combining an in-memory {@link Document} with an incremental {@link Analyzer}.
     *
     * @remarks
     * Ideal for web applications that do not maintain an external PieceTree buffer.
     * Native-backed Embind class: call {@link delete} when finished.
     */
    export class DocumentAnalyzer implements EmbindObject {
        /**
         * Synchronously highlight the entire document.
         *
         * @remarks
         * Caller must call `.delete()` on the returned {@link HighlightResult}.
         *
         * @param columnUnit - Column encoding for emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns Newly allocated {@link HighlightResult} covering all lines.
         */
        analyze(columnUnit?: ColumnUnitInput): HighlightResult;

        /**
         * Highlight a specific visible line range.
         *
         * @remarks
         * Caller must call `.delete()` on the returned {@link HighlightResult}.
         *
         * @param lineRange - Line slice `[startLine, startLine + lineCount)` to highlight.
         * @param columnUnit - Column encoding for emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param mode - Exact vs. approximate mode. Defaults to {@link HighlightMode.EXACT}.
         * @returns Newly allocated {@link HighlightResult} covering `lineRange`.
         */
        analyzeRange(
            lineRange: LineRange,
            columnUnit?: ColumnUnitInput,
            mode?: HighlightModeInput,
        ): HighlightResult;

        /**
         * Patch the underlying {@link Document} and return the updated full-document highlight.
         *
         * @remarks
         * Caller must call `.delete()` on the returned {@link HighlightResult}.
         *
         * @param range - Half-open range to replace.
         * @param newText - Replacement text.
         * @param columnUnit - Column encoding for `range` and emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns Newly allocated {@link HighlightResult} covering all lines.
         */
        patchAndAnalyze(range: Range, newText: string, columnUnit?: ColumnUnitInput): HighlightResult;

        /**
         * Patch the underlying {@link Document} and return the updated highlight for `visibleRange` only.
         *
         * @remarks
         * Caller must call `.delete()` on the returned {@link HighlightResult}.
         *
         * @param range - Half-open range to replace.
         * @param newText - Replacement text.
         * @param visibleRange - Visible viewport line slice to highlight after patching.
         * @param columnUnit - Column encoding for `range` and emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns Newly allocated {@link HighlightResult} covering `visibleRange`.
         */
        patchAndAnalyzeRange(
            range: Range,
            newText: string,
            visibleRange: LineRange,
            columnUnit?: ColumnUnitInput,
        ): HighlightResult;

        /**
         * Compute indent guides for the entire document, or for a specific `lineRange` when provided.
         *
         * @param lineRange - Optional visible line range; omit to analyze the entire document.
         * @returns Plain JS {@link IndentGuideResult} (no `delete()` required).
         */
        analyzeIndentGuides(lineRange?: LineRange): IndentGuideResult;

        /**
         * Compute indent guides for a specific visible line range.
         *
         * @param lineRange - Visible line slice to analyze.
         * @returns Plain JS {@link IndentGuideResult} (no `delete()` required).
         */
        analyzeIndentGuidesRange(lineRange: LineRange): IndentGuideResult;

        /**
         * Compute bracket pairs for the entire document.
         *
         * @param columnUnit - Column encoding for bracket ranges. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns Plain JS {@link BracketResult} (no `delete()` required).
         */
        analyzeBracketPairs(columnUnit?: ColumnUnitInput): BracketResult;

        /**
         * Compute bracket pairs for a specific visible line range.
         *
         * @param lineRange - Visible line slice to analyze.
         * @param columnUnit - Column encoding for bracket ranges. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param budget - Optional budget limiting forward partner search (default unlimited).
         * @returns Plain JS {@link BracketResult} (no `delete()` required).
         */
        analyzeBracketPairsRange(
            lineRange: LineRange,
            columnUnit?: ColumnUnitInput,
            budget?: BudgetInput,
        ): BracketResult;

        /**
         * Find the matching partner bracket at `(line, column)`.
         *
         * @param line - Zero-based line index.
         * @param column - Zero-based column offset in `columnUnit`.
         * @param columnUnit - Column encoding of `column` and output ranges. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @returns Plain JS {@link BracketMatch}.
         */
        findMatchingBracket(line: number, column: number, columnUnit?: ColumnUnitInput): BracketMatch;

        /**
         * Return a shared handle to the underlying {@link Document}.
         *
         * @remarks
         * The returned handle holds its own native smart-pointer reference and must be freed with `.delete()`.
         *
         * @returns Shared {@link Document} handle.
         */
        document(): Document;

        /**
         * Return a shared handle to the underlying incremental {@link Analyzer} core.
         *
         * @remarks
         * Uses an aliasing `shared_ptr` so the owning `DocumentAnalyzer` remains alive until the returned
         * `Analyzer` handle is also freed with `.delete()`.
         *
         * @returns Shared {@link Analyzer} handle.
         */
        core(): Analyzer;

        /**
         * Return the {@link StylePalette} of the syntax bound to this analyzer.
         *
         * @returns Plain JS {@link StylePalette}, or `null` if unavailable.
         */
        palette(): StylePalette | null;

        /**
         * Destroy this `DocumentAnalyzer` handle and release its native reference.
         */
        delete(): void;

        /**
         * Check whether this handle has already been deleted.
         */
        isDeleted(): boolean;
    }

    /**
     * Grammar compiler, style registry, analyzer factory, and one-shot highlighting facade.
     *
     * @remarks
     * Native-backed Embind class: call {@link delete} when finished. Analyzers created from this
     * engine retain shared ownership of their compiled syntax and remain usable even after the
     * engine is deleted.
     */
    export class Engine implements EmbindObject {
        /**
         * Construct a new SweetLine `Engine` with an empty style table and syntax registry.
         */
        constructor();

        /**
         * Define a compile-time macro evaluated by `#ifdef` directives in `importSyntax` rules.
         *
         * @param name - Macro identifier (e.g. `"WEB"`, `"ANDROID"`, `"WINDOWS"`).
         */
        defineMacro(name: string): void;

        /**
         * Remove a previously defined compile-time macro.
         *
         * @param name - Macro identifier to undefine.
         */
        undefineMacro(name: string): void;

        /**
         * Check whether a compile-time macro is currently defined.
         *
         * @param name - Macro identifier to test.
         * @returns `true` if `name` is currently defined; otherwise `false`.
         */
        isMacroDefined(name: string): boolean;

        /**
         * Bind a style name referenced by syntax JSON rules (e.g. `"keyword"`) to a numeric style ID.
         *
         * @param styleName - Style name used in syntax definitions.
         * @param styleId - Positive numeric ID emitted in {@link Token.styleId}.
         */
        registerStyle(styleName: string, styleId: number): void;

        /**
         * Look up the style name registered for `styleId`.
         *
         * @param styleId - Numeric style ID.
         * @returns Registered style name, or `"default"` if unregistered.
         */
        styleName(styleId: number): string;

        /**
         * Compile and register a syntax definition from JSON text.
         *
         * @param json - Syntax definition JSON string.
         * @param inlineStyle - Set `true` to compile embedded `styles[]` into {@link SyntaxInfo.palette}. Defaults to `false`.
         * @returns Compiled {@link SyntaxInfo} metadata.
         * @throws {@link SyntaxCompileError} on invalid JSON, schema, regex, state, import, or inline style reference.
         */
        compileJson(json: string, inlineStyle?: boolean): SyntaxInfo;

        /**
         * Compile and register a syntax definition from a file in the Emscripten virtual filesystem (`FS`).
         *
         * @param path - Virtual filesystem path (e.g. a file written via `sl.FS.writeFile` or mounted via `NODEFS`).
         * @param inlineStyle - Set `true` to compile embedded `styles[]` into {@link SyntaxInfo.palette}. Defaults to `false`.
         * @returns Compiled {@link SyntaxInfo} metadata.
         * @throws {@link SyntaxCompileError} on file I/O or syntax compilation error.
         */
        compileFile(path: string, inlineStyle?: boolean): SyntaxInfo;

        /**
         * Look up a compiled syntax by exact syntax name.
         *
         * @param name - Canonical syntax name (e.g. `"java"`, `"cpp"`).
         * @returns {@link SyntaxInfo} if found, or `null`.
         */
        findSyntaxByName(name: string): SyntaxInfo | null;

        /**
         * Resolve a compiled syntax by file path or base file name.
         *
         * @remarks
         * Routing precedence: exact `fileNames` > longest `fileSuffixes` > highest specificity `fileNamePatterns`.
         *
         * @param fileName - File path, URI, or base file name (e.g. `"src/Main.java"`, `"CMakeLists.txt"`).
         * @returns Matching {@link SyntaxInfo}, or `null` if no syntax matches.
         */
        findSyntaxByFileName(fileName: string): SyntaxInfo | null;

        /**
         * Look up the {@link StylePalette} of a compiled syntax by syntax name (checked first) or file name.
         *
         * @param syntaxNameOrFile - Syntax name or file name.
         * @returns Plain JS {@link StylePalette}, or `null` if not found.
         */
        getPalette(syntaxNameOrFile: string): StylePalette | null;

        /**
         * Highlight raw source text in a single call.
         *
         * @remarks
         * Caller must call `.delete()` on the returned {@link HighlightResult}.
         *
         * @param syntaxOrFile - Syntax name (checked first) or file name for routing.
         * @param text - Full source text to highlight.
         * @param columnUnit - Column encoding for emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Newly allocated {@link HighlightResult} covering all lines (empty if syntax was not found).
         */
        highlightText(
            syntaxOrFile: string,
            text: string,
            columnUnit?: ColumnUnitInput,
            config?: AnalyzerConfigInput,
        ): HighlightResult;

        /**
         * Analyze a single line starting from `startState` without creating a persistent analyzer.
         *
         * @param syntaxOrFile - Syntax name (checked first) or file name for routing.
         * @param lineText - Single line text (excluding line endings).
         * @param startState - Entry lexical state ID (`0` for the default initial state). Defaults to `0`.
         * @param columnUnit - Column encoding for emitted tokens. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Plain JS {@link LineAnalyzeResult} containing matched tokens and `endState` for the next line.
         */
        analyzeLine(
            syntaxOrFile: string,
            lineText: string,
            startState?: number,
            columnUnit?: ColumnUnitInput,
            config?: AnalyzerConfigInput,
        ): LineAnalyzeResult;

        /**
         * Compute indent guides for raw source text in a single call.
         *
         * @param syntaxOrFile - Syntax name (checked first) or file name for routing.
         * @param text - Full source text.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Plain JS {@link IndentGuideResult} (empty if syntax was not found).
         */
        analyzeIndentGuides(
            syntaxOrFile: string,
            text: string,
            config?: AnalyzerConfigInput,
        ): IndentGuideResult;

        /**
         * Compute bracket pairs for raw source text in a single call.
         *
         * @param syntaxOrFile - Syntax name (checked first) or file name for routing.
         * @param text - Full source text.
         * @param columnUnit - Column encoding for bracket ranges. Defaults to {@link ColumnUnit.UTF16_CODE_UNITS}.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Plain JS {@link BracketResult} (empty if syntax was not found).
         */
        analyzeBracketPairs(
            syntaxOrFile: string,
            text: string,
            columnUnit?: ColumnUnitInput,
            config?: AnalyzerConfigInput,
        ): BracketResult;

        /**
         * Create a core incremental {@link Analyzer} bound to an external JS {@link LineSource}.
         * Resolves `fileNameOrSyntax` by file name first, falling back to exact syntax name.
         *
         * @remarks
         * Caller must call `.delete()` on the returned {@link Analyzer} when done.
         *
         * @param fileNameOrSyntax - File name/path (checked first) or syntax name.
         * @param lineSource - JS object implementing `lineCount()` and `readLine(line)`.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Newly created {@link Analyzer}, or `null` if no matching syntax was found.
         * @throws `TypeError` if `lineSource` does not implement `lineCount()` and `readLine(line)`.
         */
        createAnalyzer(
            fileNameOrSyntax: string,
            lineSource: LineSource,
            config?: AnalyzerConfigInput,
        ): Analyzer | null;

        /**
         * Create a core incremental {@link Analyzer} by exact compiled syntax name.
         *
         * @param syntaxName - Exact compiled syntax name.
         * @param lineSource - JS object implementing `lineCount()` and `readLine(line)`.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Newly created {@link Analyzer}, or `null` if the syntax was not found.
         * @throws `TypeError` if `lineSource` does not implement `lineCount()` and `readLine(line)`.
         */
        createAnalyzerByName(
            syntaxName: string,
            lineSource: LineSource,
            config?: AnalyzerConfigInput,
        ): Analyzer | null;

        /**
         * Create a core incremental {@link Analyzer} by routing `fileName` to a compiled syntax.
         *
         * @param fileName - File path or base file name.
         * @param lineSource - JS object implementing `lineCount()` and `readLine(line)`.
         * @param config - Optional runtime {@link AnalyzerConfig}.
         * @returns Newly created {@link Analyzer}, or `null` if no matching syntax was found.
         * @throws `TypeError` if `lineSource` does not implement `lineCount()` and `readLine(line)`.
         */
        createAnalyzerByFileName(
            fileName: string,
            lineSource: LineSource,
            config?: AnalyzerConfigInput,
        ): Analyzer | null;

        /**
         * Create a {@link DocumentAnalyzer} facade by automatically routing `doc.uri()` to a compiled syntax.
         *
         * @param doc - Managed {@link Document} instance.
         * @returns Newly created {@link DocumentAnalyzer}, or `null` if `doc` is invalid or no syntax matches.
         */
        createDocumentAnalyzer(doc: Document): DocumentAnalyzer | null;

        /**
         * Create a {@link DocumentAnalyzer} facade by automatically routing `doc.uri()` with custom configuration.
         *
         * @param doc - Managed {@link Document} instance.
         * @param config - Runtime {@link AnalyzerConfig} overrides.
         * @returns Newly created {@link DocumentAnalyzer}, or `null` if `doc` is invalid or no syntax matches.
         */
        createDocumentAnalyzer(doc: Document, config: AnalyzerConfigInput): DocumentAnalyzer | null;

        /**
         * Create a {@link DocumentAnalyzer} facade with an explicit syntax name or file name override.
         *
         * @param doc - Managed {@link Document} instance.
         * @param syntaxOrFile - Explicit syntax name (checked first) or file name, or `null`/`undefined`/empty string to auto-route via `doc.uri()`.
         * @param config - Optional runtime {@link AnalyzerConfig} overrides.
         * @returns Newly created {@link DocumentAnalyzer}, or `null` if `doc` is invalid or syntax could not be resolved.
         */
        createDocumentAnalyzer(
            doc: Document,
            syntaxOrFile: string | null | undefined,
            config?: AnalyzerConfigInput,
        ): DocumentAnalyzer | null;

        /**
         * Create a {@link DocumentAnalyzer} facade using an exact compiled syntax name.
         *
         * @param syntaxName - Exact compiled syntax name.
         * @param doc - Managed {@link Document} instance.
         * @param config - Optional runtime {@link AnalyzerConfig} overrides.
         * @returns Newly created {@link DocumentAnalyzer}, or `null` if `doc` is invalid or syntax was not found.
         */
        createDocumentAnalyzerByName(
            syntaxName: string,
            doc: Document,
            config?: AnalyzerConfigInput,
        ): DocumentAnalyzer | null;

        /**
         * Destroy this `Engine` handle and release its native reference.
         */
        delete(): void;

        /**
         * Check whether this handle has already been deleted.
         */
        isDeleted(): boolean;
    }
}

/**
 * Filesystem backend descriptor used by Emscripten `FS`.
 * For SweetLine's handwritten typings, only `NODEFS` is modeled explicitly.
 */
export interface SweetLineFSBackend {
    /**
     * Mount callback invoked internally by Emscripten `FS.mount`.
     *
     * @param mount - Mount record created by Emscripten.
     */
    mount(mount: SweetLineFSMount): unknown;
}

/**
 * Mounted filesystem record returned by Emscripten `FS.mount`.
 */
export interface SweetLineFSMount {
    /**
     * Filesystem backend handling this mount.
     */
    type: SweetLineFSBackend;

    /**
     * Virtual filesystem mount point path.
     */
    mountpoint: string;

    /**
     * Backend-specific mount options.
     */
    opts: Record<string, unknown> | null;
}

/**
 * Mount options for Emscripten `NODEFS`.
 */
export interface SweetLineNodeFSOptions {
    /**
     * Host directory path exposed inside the Emscripten virtual filesystem.
     */
    root: string;
}

/**
 * Registered filesystem backends exposed on {@link SweetLineFS.filesystems}.
 */
export interface SweetLineFileSystems {
    /**
     * Node.js-backed filesystem bridge (available only in Node-capable environments).
     */
    NODEFS: SweetLineFSBackend;
}

/**
 * Subset of the Emscripten virtual filesystem (`FS`) API exported on {@link SweetLineModule.FS}.
 */
export interface SweetLineFS {
    /**
     * Registered filesystem backends (including `NODEFS`).
     */
    filesystems: SweetLineFileSystems;

    /**
     * Return the current working directory inside the virtual filesystem.
     */
    cwd(): string;

    /**
     * Change the current working directory inside the virtual filesystem.
     *
     * @param path - Target directory path.
     */
    chdir(path: string): void;

    /**
     * Create a single directory in the virtual filesystem.
     *
     * @param path - Directory path to create.
     */
    mkdir(path: string): void;

    /**
     * Recursively create a directory tree in the virtual filesystem.
     *
     * @param path - Nested directory path to create.
     */
    mkdirTree(path: string): void;

    /**
     * Mount a filesystem backend at `mountpoint`.
     *
     * @param type - Filesystem backend (e.g. `sl.FS.filesystems.NODEFS`).
     * @param opts - Backend mount options (e.g. `{ root: "/path/to/syntaxes" }`).
     * @param mountpoint - Existing directory in the virtual filesystem.
     * @returns Created mount record.
     */
    mount(
        type: SweetLineFSBackend,
        opts: SweetLineNodeFSOptions | Record<string, unknown> | null,
        mountpoint: string,
    ): SweetLineFSMount;

    /**
     * Unmount a previously mounted filesystem.
     *
     * @param mountpoint - Virtual filesystem mount point to unmount.
     */
    unmount(mountpoint: string): void;

    /**
     * Read a file from the virtual filesystem.
     *
     * @param path - File path inside the virtual filesystem.
     * @param options - Optional encoding (`"utf8"` returns a string; `"binary"` returns a `Uint8Array`) and open flags.
     */
    readFile(path: string, options?: { encoding?: "utf8" | "binary"; flags?: string }): string | Uint8Array;

    /**
     * Write data to a file in the virtual filesystem.
     *
     * @param path - File path inside the virtual filesystem.
     * @param data - UTF-8 string or binary buffer to write.
     * @param options - Optional encoding and open flags.
     */
    writeFile(
        path: string,
        data: string | ArrayBufferView | ArrayBuffer,
        options?: { encoding?: "utf8" | "binary"; flags?: string },
    ): void;

    /**
     * Remove a file from the virtual filesystem.
     *
     * @param path - File path to delete.
     */
    unlink(path: string): void;
}

/**
 * Runtime WebAssembly module object resolved by {@link createSweetLine}.
 * Exposes all Embind classes, enums, constants, helper functions, and Emscripten `FS`.
 */
export type SweetLineModule = typeof SweetLineBindings & {
    /**
     * Emscripten virtual filesystem API (usable with {@link SweetLineBindings.Engine.compileFile}).
     */
    FS: SweetLineFS;

    /**
     * Register an asynchronous startup dependency with the Emscripten runtime.
     */
    addRunDependency(id: string): void;

    /**
     * Mark a previously registered startup dependency as complete.
     */
    removeRunDependency(id: string): void;

    /**
     * Indicates whether the Emscripten runtime initialization sequence has completed.
     */
    calledRun: boolean;
};

/**
 * Optional configuration passed to the {@link createSweetLine} Emscripten ES6 module factory.
 */
export interface SweetLineModuleFactoryOptions {
    /**
     * Override URL/path resolution for auxiliary assets such as `sweetline.wasm`.
     *
     * @param path - Requested asset file name (e.g. `"sweetline.wasm"`).
     * @param prefix - Default script directory prefix.
     * @returns Resolved URL or filesystem path.
     */
    locateFile?(path: string, prefix: string): string;

    /**
     * Custom stdout handler for messages printed by the WASM module.
     */
    print?(message?: unknown, ...optionalParams: unknown[]): void;

    /**
     * Custom stderr handler for diagnostic output from the WASM module.
     */
    printErr?(message?: unknown, ...optionalParams: unknown[]): void;

    /**
     * Callback invoked if the WebAssembly runtime aborts unexpectedly.
     */
    onAbort?(reason: unknown): void;

    /**
     * Callback invoked once the WebAssembly runtime is fully initialized.
     */
    onRuntimeInitialized?(): void;

    /**
     * Hooks executed before Emscripten runtime initialization begins.
     */
    preInit?: Array<() => void> | (() => void);

    /**
     * Hooks executed immediately before the runtime starts.
     */
    preRun?: Array<(module: SweetLineModule) => void> | ((module: SweetLineModule) => void);

    /**
     * Hooks executed after the runtime starts.
     */
    postRun?: Array<(module: SweetLineModule) => void> | ((module: SweetLineModule) => void);

    /**
     * Progress callback fired as startup run dependencies change.
     */
    monitorRunDependencies?(left: number): void;

    /**
     * Custom WebAssembly instantiation hook (e.g. streaming or pre-compiled `WebAssembly.Module`).
     */
    instantiateWasm?(
        imports: WebAssembly.Imports,
        successCallback: (instance: WebAssembly.Instance, module?: WebAssembly.Module) => void,
    ): void;

    /**
     * Emscripten asset preload plugins.
     */
    preloadPlugins?: unknown[];

    /**
     * Pre-fetched `sweetline.wasm` binary buffer to instantiate directly without fetching over the network.
     */
    wasmBinary?: ArrayBuffer | Uint8Array;

    /**
     * Command-line arguments forwarded to the Emscripten module.
     */
    arguments?: string[];

    /**
     * Custom program name exposed as `argv[0]`.
     */
    thisProgram?: string;

    /**
     * Disable automatic Emscripten virtual filesystem initialization.
     */
    noFSInit?: boolean;

    /**
     * Keep the runtime alive after `main` exits.
     */
    noExitRuntime?: boolean;

    /**
     * Status text listener invoked during module bootstrap.
     */
    setStatus?(text: string): void;
}

/**
 * Instantiate and initialize the SweetLine WebAssembly module.
 *
 * @param module - Optional Emscripten module factory configuration (such as `locateFile` or `wasmBinary`).
 * @returns Promise resolving to the initialized {@link SweetLineModule}.
 */
declare function createSweetLine(module?: SweetLineModuleFactoryOptions): Promise<SweetLineModule>;

export default createSweetLine;
