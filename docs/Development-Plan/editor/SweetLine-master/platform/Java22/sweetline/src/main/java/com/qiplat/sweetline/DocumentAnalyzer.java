package com.qiplat.sweetline;

import java.util.Objects;

/**
 * Synchronous high-level facade combining a built-in {@link Document} with an incremental {@link Analyzer}.
 * <p>
 * Column-based operations default to {@link ColumnUnit#UTF16_CODE_UNITS} to match Java {@link String} indices.
 * Closing a {@link DocumentAnalyzer} releases its underlying {@link Analyzer} without closing the {@link Document}.
 */
public final class DocumentAnalyzer implements AutoCloseable {

    private final Document document;
    private final Analyzer core;

    DocumentAnalyzer(Document document, Analyzer core) {
        this.document = Objects.requireNonNull(document, "document must not be null");
        this.core = Objects.requireNonNull(core, "core must not be null");
    }

    /**
     * Highlights the entire document synchronously using UTF-16 code unit columns.
     */
    public HighlightResult analyze() {
        return analyze(ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Highlights the entire document synchronously in the specified {@link ColumnUnit}.
     */
    public HighlightResult analyze(ColumnUnit columnUnit) {
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        return core.queryHighlight(0, document.lineCount(), columnUnit, HighlightMode.EXACT, null);
    }

    /**
     * Highlights a specific line range synchronously using UTF-16 code unit columns in {@link HighlightMode#EXACT} mode.
     */
    public HighlightResult analyzeRange(LineRange range) {
        return analyzeRange(range, ColumnUnit.UTF16_CODE_UNITS, HighlightMode.EXACT);
    }

    /**
     * Highlights a specific line range in the specified {@link ColumnUnit} using {@link HighlightMode#EXACT} mode.
     */
    public HighlightResult analyzeRange(LineRange range, ColumnUnit columnUnit) {
        return analyzeRange(range, columnUnit, HighlightMode.EXACT);
    }

    /**
     * Highlights a specific line range with explicit {@link ColumnUnit} and {@link HighlightMode}.
     */
    public HighlightResult analyzeRange(LineRange range, ColumnUnit columnUnit, HighlightMode mode) {
        Objects.requireNonNull(range, "range must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        Objects.requireNonNull(mode, "mode must not be null");
        return core.queryHighlight(range.startLine(), range.lineCount(), columnUnit, mode, null);
    }

    /**
     * Patches the underlying document and returns the updated full-document highlight using UTF-16 columns.
     */
    public HighlightResult patchAndAnalyze(Range range, String newText) {
        return patchAndAnalyze(range, newText, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Patches the underlying document and returns the updated full-document highlight.
     *
     * @param range      half-open text range to replace
     * @param newText    replacement text
     * @param columnUnit column encoding of {@code range} and emitted tokens
     * @return updated highlight result covering the full document
     */
    public HighlightResult patchAndAnalyze(Range range, String newText, ColumnUnit columnUnit) {
        Objects.requireNonNull(range, "range must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        LineEdit edit = document.patch(range, newText, columnUnit);
        core.applyEdit(edit, Budget.UNLIMITED);
        return analyze(columnUnit);
    }

    /**
     * Patches the underlying document and returns the updated highlight for {@code visibleRange} using UTF-16 columns.
     */
    public HighlightResult patchAndAnalyzeRange(Range range, String newText, LineRange visibleRange) {
        return patchAndAnalyzeRange(range, newText, visibleRange, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Patches the underlying document and returns the updated highlight for {@code visibleRange}.
     *
     * @param range        half-open text range to replace
     * @param newText      replacement text
     * @param visibleRange visible viewport range to highlight after patching
     * @param columnUnit   column encoding of {@code range} and emitted tokens
     * @return updated highlight result for {@code visibleRange}
     */
    public HighlightResult patchAndAnalyzeRange(Range range, String newText, LineRange visibleRange,
                                                ColumnUnit columnUnit) {
        Objects.requireNonNull(range, "range must not be null");
        Objects.requireNonNull(visibleRange, "visibleRange must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        LineEdit edit = document.patch(range, newText, columnUnit);
        core.applyEdit(edit, Budget.UNLIMITED);
        return analyzeRange(visibleRange, columnUnit, HighlightMode.EXACT);
    }

    /**
     * Computes indent guides for the entire document.
     */
    public IndentGuideResult analyzeIndentGuides() {
        return core.queryIndentGuides(0, document.lineCount(), null);
    }

    /**
     * Computes indent guides for a specific line range.
     */
    public IndentGuideResult analyzeIndentGuides(LineRange range) {
        Objects.requireNonNull(range, "range must not be null");
        return core.queryIndentGuides(range.startLine(), range.lineCount(), null);
    }

    /**
     * Computes bracket pairs for the entire document using UTF-16 code unit columns.
     */
    public BracketResult analyzeBracketPairs() {
        return analyzeBracketPairs(ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Computes bracket pairs for the entire document in the specified {@link ColumnUnit}.
     */
    public BracketResult analyzeBracketPairs(ColumnUnit columnUnit) {
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        return core.queryBracketPairs(0, document.lineCount(), columnUnit, null);
    }

    /**
     * Computes bracket pairs for a specific line range using UTF-16 code unit columns.
     */
    public BracketResult analyzeBracketPairs(LineRange range) {
        return analyzeBracketPairs(range, ColumnUnit.UTF16_CODE_UNITS, null);
    }

    /**
     * Computes bracket pairs for a specific line range in the specified {@link ColumnUnit}.
     */
    public BracketResult analyzeBracketPairs(LineRange range, ColumnUnit columnUnit) {
        return analyzeBracketPairs(range, columnUnit, null);
    }

    /**
     * Computes bracket pairs for a specific line range with explicit {@link ColumnUnit} and optional {@link Budget}.
     */
    public BracketResult analyzeBracketPairs(LineRange range, ColumnUnit columnUnit, Budget budget) {
        Objects.requireNonNull(range, "range must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        return core.queryBracketPairs(range.startLine(), range.lineCount(), columnUnit, budget);
    }

    /**
     * Finds the matching partner bracket at {@code (line, column)} using UTF-16 columns, or returns {@code null}.
     */
    public BracketMatch findMatchingBracket(int line, int column) {
        return findMatchingBracket(line, column, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Finds the matching partner bracket at {@code (line, column)} in the specified {@link ColumnUnit}, or returns {@code null}.
     */
    public BracketMatch findMatchingBracket(int line, int column, ColumnUnit columnUnit) {
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        return core.findMatchingBracket(line, column, columnUnit, null);
    }

    /**
     * Returns the underlying {@link Document}.
     */
    public Document document() {
        return document;
    }

    /**
     * Returns the underlying incremental {@link Analyzer}.
     */
    public Analyzer core() {
        return core;
    }

    /**
     * Returns {@code true} if this analyzer has been closed.
     */
    public boolean isClosed() {
        return core.isClosed();
    }

    @Override
    public void close() {
        core.close();
    }
}
