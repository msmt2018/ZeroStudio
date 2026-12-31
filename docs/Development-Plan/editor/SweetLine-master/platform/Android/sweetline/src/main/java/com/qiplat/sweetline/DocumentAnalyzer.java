package com.qiplat.sweetline;

import android.text.Spannable;
import android.text.SpannableString;

import com.qiplat.sweetline.util.NativeBufferPack;

/**
 * Synchronous high-level facade combining an in-memory {@link Document} with an incremental {@link Analyzer}.
 * Defaults column coordinates to {@link ColumnUnit#UTF16_CODE_UNITS} to match Android {@link String} and
 * {@link Spannable} UTF-16 offsets.
 */
public class DocumentAnalyzer implements AutoCloseable {
    protected volatile long nativeHandle;
    private Document documentRef;
    private Analyzer coreAnalyzerRef;
    private StylePalette cachedPalette;

    DocumentAnalyzer(long nativeHandle, Document document) {
        this.nativeHandle = nativeHandle;
        this.documentRef = document;
    }

    /**
     * Highlight the entire document synchronously using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @return {@link HighlightResult} covering all lines.
     */
    public HighlightResult analyze() {
        return analyze(ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Highlight the entire document synchronously using the specified {@link ColumnUnit}.
     *
     * @param columnUnit Column encoding for emitted tokens.
     * @return {@link HighlightResult} covering all lines.
     */
    public HighlightResult analyze(ColumnUnit columnUnit) {
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        long handle = nativeHandle;
        if (handle == 0L) {
            return HighlightResult.empty(unit);
        }
        int[] buffer = nativeAnalyze(handle, unit.value);
        return NativeBufferPack.readHighlightResult(buffer);
    }

    /**
     * Highlight a specific line range using {@link ColumnUnit#UTF16_CODE_UNITS} and {@link HighlightMode#EXACT}.
     *
     * @param range Visible line range to highlight.
     * @return {@link HighlightResult} for {@code range}.
     */
    public HighlightResult analyzeRange(LineRange range) {
        return analyzeRange(range, ColumnUnit.UTF16_CODE_UNITS, HighlightMode.EXACT);
    }

    /**
     * Highlight a specific line range.
     *
     * @param range Visible line range to highlight.
     * @param columnUnit Column encoding for emitted tokens.
     * @param mode Exact vs. approximate highlighting mode.
     * @return {@link HighlightResult} for {@code range}.
     */
    public HighlightResult analyzeRange(LineRange range, ColumnUnit columnUnit, HighlightMode mode) {
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        long handle = nativeHandle;
        if (handle == 0L || range == null) {
            return HighlightResult.empty(unit);
        }
        HighlightMode m = mode != null ? mode : HighlightMode.EXACT;
        int[] buffer = nativeAnalyzeRange(handle, range.startLine, range.lineCount, unit.value, m.value);
        return NativeBufferPack.readHighlightResult(buffer);
    }

    /**
     * Patch the underlying document and return the updated full-document highlight using
     * {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @return Updated {@link HighlightResult} covering all lines.
     */
    public HighlightResult patchAndAnalyze(Range range, String newText) {
        return patchAndAnalyze(range, newText, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Patch the underlying document and return the updated full-document highlight.
     *
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param columnUnit Column encoding for {@code range} and emitted tokens.
     * @return Updated {@link HighlightResult} covering all lines.
     */
    public HighlightResult patchAndAnalyze(Range range, String newText, ColumnUnit columnUnit) {
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        long handle = nativeHandle;
        if (handle == 0L || range == null) {
            return HighlightResult.empty(unit);
        }
        int[] buffer = nativePatchAndAnalyze(handle, range.start.line, range.start.column,
                range.end.line, range.end.column, newText != null ? newText : "", unit.value);
        return NativeBufferPack.readHighlightResult(buffer);
    }

    /**
     * Patch the underlying document and return the updated highlight for {@code visibleRange} using
     * {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param visibleRange Visible viewport range to highlight.
     * @return Updated {@link HighlightResult} for {@code visibleRange}.
     */
    public HighlightResult patchAndAnalyzeRange(Range range, String newText, LineRange visibleRange) {
        return patchAndAnalyzeRange(range, newText, visibleRange, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Patch the underlying document and return the updated highlight for {@code visibleRange}.
     *
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param visibleRange Visible viewport range to highlight.
     * @param columnUnit Column encoding for {@code range} and emitted tokens.
     * @return Updated {@link HighlightResult} for {@code visibleRange}.
     */
    public HighlightResult patchAndAnalyzeRange(Range range, String newText, LineRange visibleRange,
                                                ColumnUnit columnUnit) {
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        long handle = nativeHandle;
        if (handle == 0L || range == null || visibleRange == null) {
            return HighlightResult.empty(unit);
        }
        int[] buffer = nativePatchAndAnalyzeRange(handle, range.start.line, range.start.column,
                range.end.line, range.end.column, newText != null ? newText : "",
                visibleRange.startLine, visibleRange.lineCount, unit.value);
        return NativeBufferPack.readHighlightResult(buffer);
    }

    /**
     * Compute indent guides for the entire document.
     *
     * @return {@link IndentGuideResult} covering all lines.
     */
    public IndentGuideResult analyzeIndentGuides() {
        long handle = nativeHandle;
        if (handle == 0L) {
            return IndentGuideResult.empty();
        }
        return NativeBufferPack.readIndentGuideResult(nativeAnalyzeIndentGuides(handle));
    }

    /**
     * Compute indent guides for a specific line range.
     *
     * @param range Visible line range to analyze.
     * @return {@link IndentGuideResult} for {@code range}.
     */
    public IndentGuideResult analyzeIndentGuides(LineRange range) {
        long handle = nativeHandle;
        if (handle == 0L || range == null) {
            return IndentGuideResult.empty();
        }
        return NativeBufferPack.readIndentGuideResult(
                nativeAnalyzeIndentGuidesRange(handle, range.startLine, range.lineCount));
    }

    /**
     * Compute bracket pairs for the entire document using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @return {@link BracketResult} covering all lines.
     */
    public BracketResult analyzeBracketPairs() {
        return analyzeBracketPairs(ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Compute bracket pairs for the entire document.
     *
     * @param columnUnit Column encoding for bracket ranges.
     * @return {@link BracketResult} covering all lines.
     */
    public BracketResult analyzeBracketPairs(ColumnUnit columnUnit) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return BracketResult.empty();
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        return NativeBufferPack.readBracketResult(nativeAnalyzeBracketPairs(handle, unit.value));
    }

    /**
     * Compute bracket pairs for a specific line range using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param range Visible line range to analyze.
     * @return {@link BracketResult} for {@code range}.
     */
    public BracketResult analyzeBracketPairs(LineRange range) {
        return analyzeBracketPairs(range, ColumnUnit.UTF16_CODE_UNITS, Budget.UNLIMITED);
    }

    /**
     * Compute bracket pairs for a specific line range.
     *
     * @param range Visible line range to analyze.
     * @param columnUnit Column encoding for bracket ranges.
     * @param budget Optional budget limiting forward partner search ({@code null} means unlimited).
     * @return {@link BracketResult} for {@code range}.
     */
    public BracketResult analyzeBracketPairs(LineRange range, ColumnUnit columnUnit, Budget budget) {
        long handle = nativeHandle;
        if (handle == 0L || range == null) {
            return BracketResult.empty();
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] buffer = nativeAnalyzeBracketPairsRange(handle, range.startLine, range.lineCount, unit.value,
                b.maxLines, b.maxBytes, b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readBracketResult(buffer);
    }

    /**
     * Find the matching partner bracket at {@code (line, column)} using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     * @return {@link BracketMatch}, or {@code null} if unmatched.
     */
    public BracketMatch findMatchingBracket(int line, int column) {
        return findMatchingBracket(line, column, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Find the matching partner bracket at {@code (line, column)}.
     *
     * @param line Zero-based line index.
     * @param column Zero-based column offset in {@code columnUnit}.
     * @param columnUnit Column encoding of {@code column} and returned coordinates.
     * @return {@link BracketMatch}, or {@code null} if unmatched.
     */
    public BracketMatch findMatchingBracket(int line, int column, ColumnUnit columnUnit) {
        long handle = nativeHandle;
        if (handle == 0L || line < 0 || column < 0) {
            return null;
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        int[] raw = nativeFindMatchingBracket(handle, line, column, unit.value);
        return NativeBufferPack.readBracketMatch(raw);
    }

    /**
     * Highlight the entire document and convert the result directly into an Android {@link Spannable}.
     * Automatically resolves inline styles via {@link #palette()} when the syntax was compiled in inline-style mode.
     *
     * @param styleFactory Factory creating character style spans per style ID or inline {@link Style}.
     * @return Highlighted {@link Spannable}.
     */
    public Spannable analyzeAsSpannable(SpannableStyleFactory styleFactory) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return new SpannableString("");
        }
        HighlightResult result = analyze(ColumnUnit.UTF16_CODE_UNITS);
        String text = document().getText();
        return NativeBufferPack.readSpannable(text, result, palette(), styleFactory);
    }

    /**
     * Patch the document, incrementally re-highlight, and convert the result into an Android {@link Spannable}.
     *
     * @param range Half-open UTF-16 text range to replace.
     * @param newText Replacement text.
     * @param styleFactory Factory creating character style spans per style ID or inline {@link Style}.
     * @return Updated highlighted {@link Spannable}.
     */
    public Spannable patchAndAnalyzeAsSpannable(Range range, String newText, SpannableStyleFactory styleFactory) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return new SpannableString("");
        }
        HighlightResult result = patchAndAnalyze(range, newText, ColumnUnit.UTF16_CODE_UNITS);
        String text = document().getText();
        return NativeBufferPack.readSpannable(text, result, palette(), styleFactory);
    }

    /**
     * @return Static {@link StylePalette} of the syntax bound to this analyzer, or {@code null} if closed.
     */
    public StylePalette palette() {
        StylePalette cached = cachedPalette;
        if (cached != null) {
            return cached;
        }
        long handle = nativeHandle;
        if (handle == 0L) {
            return null;
        }
        int[] packed = nativeGetPalette(handle);
        if (packed == null) {
            return null;
        }
        String[] names = nativeGetPaletteNames(handle);
        cached = NativeBufferPack.readStylePalette(packed, names);
        cachedPalette = cached;
        return cached;
    }

    /**
     * @return The underlying {@link Document} managed by this analyzer.
     */
    public synchronized Document document() {
        if (documentRef == null && nativeHandle != 0L) {
            long docHandle = nativeGetDocument(nativeHandle);
            if (docHandle != 0L) {
                documentRef = new Document(docHandle);
            }
        }
        return documentRef;
    }

    /**
     * Return a borrowed view of the underlying incremental {@link Analyzer}.
     * Its native lifetime is tied to this {@link DocumentAnalyzer}.
     *
     * @return Underlying {@link Analyzer}, or {@code null} if closed.
     */
    public synchronized Analyzer core() {
        if (coreAnalyzerRef == null && nativeHandle != 0L) {
            long coreHandle = nativeGetCoreAnalyzer(nativeHandle);
            if (coreHandle != 0L) {
                coreAnalyzerRef = new Analyzer(coreHandle, false);
            }
        }
        return coreAnalyzerRef;
    }

    /**
     * Release the native analyzer handle and any borrowed {@link #core()} handle. Safe to call more than once.
     */
    @Override
    public synchronized void close() {
        if (coreAnalyzerRef != null) {
            coreAnalyzerRef.destroyInternal();
            coreAnalyzerRef = null;
        }
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeHandle = 0L;
            nativeDestroy(handle);
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            close();
        } finally {
            super.finalize();
        }
    }

    private static native void nativeDestroy(long handle);

    private static native int[] nativeAnalyze(long handle, int columnUnit);

    private static native int[] nativeAnalyzeRange(long handle, int startLine, int lineCount,
                                                   int columnUnit, int mode);

    private static native int[] nativePatchAndAnalyze(long handle, int startLine, int startCol,
                                                      int endLine, int endCol, String newText, int columnUnit);

    private static native int[] nativePatchAndAnalyzeRange(long handle, int startLine, int startCol,
                                                           int endLine, int endCol, String newText,
                                                           int visibleStartLine, int visibleLineCount, int columnUnit);

    private static native int[] nativeAnalyzeIndentGuides(long handle);

    private static native int[] nativeAnalyzeIndentGuidesRange(long handle, int startLine, int lineCount);

    private static native int[] nativeAnalyzeBracketPairs(long handle, int columnUnit);

    private static native int[] nativeAnalyzeBracketPairsRange(long handle, int startLine, int lineCount,
                                                               int columnUnit, int maxLines, int maxBytes,
                                                               long maxMicroseconds, long cancelHandle);

    private static native int[] nativeFindMatchingBracket(long handle, int line, int col, int columnUnit);

    private static native long nativeGetDocument(long handle);

    private static native long nativeGetCoreAnalyzer(long handle);

    private static native int[] nativeGetPalette(long handle);

    private static native String[] nativeGetPaletteNames(long handle);
}
