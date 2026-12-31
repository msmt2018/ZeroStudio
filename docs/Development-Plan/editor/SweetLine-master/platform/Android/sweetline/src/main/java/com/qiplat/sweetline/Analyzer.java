package com.qiplat.sweetline;

import com.qiplat.sweetline.util.NativeBufferPack;

import java.util.Collections;
import java.util.List;

/**
 * Core incremental document analyzer bound to an immutable compiled syntax and a {@link LineSource}.
 * Caches only compact lexical end-states and a structural Dyck B-Tree, generating tokens on demand
 * with budgeted advancement and cooperative cancellation.
 */
public class Analyzer implements AutoCloseable {
    protected volatile long nativeHandle;
    private final boolean ownsHandle;

    Analyzer(long nativeHandle, boolean ownsHandle) {
        this.nativeHandle = nativeHandle;
        this.ownsHandle = ownsHandle;
    }

    /**
     * Notify the analyzer of a single line edit using the default local convergence budget
     * ({@link Budget#DEFAULT_LOCAL}).
     *
     * @param edit Line edit descriptor applied to the host buffer.
     * @return {@link EditResult} containing convergence status, dirty range, and updated frontier.
     */
    public EditResult applyEdit(LineEdit edit) {
        return applyEdit(edit, Budget.DEFAULT_LOCAL);
    }

    /**
     * Notify the analyzer of a single line edit with an explicit local convergence budget.
     *
     * @param edit Line edit descriptor applied to the host buffer.
     * @param localBudget Budget for immediate local convergence ({@code null} defers all advancement).
     * @return {@link EditResult} containing convergence status, dirty range, and updated frontier.
     */
    public EditResult applyEdit(LineEdit edit, Budget localBudget) {
        if (edit == null) {
            return new EditResult(true, 0, 0, highlightFrontier());
        }
        return applyEdits(Collections.singletonList(edit), localBudget);
    }

    /**
     * Notify the analyzer of a batch of line edits using the default local convergence budget
     * ({@link Budget#DEFAULT_LOCAL}).
     *
     * @param edits Ordered list of line edits applied to the host buffer.
     * @return {@link EditResult} containing convergence status, dirty range, and updated frontier.
     */
    public EditResult applyEdits(List<LineEdit> edits) {
        return applyEdits(edits, Budget.DEFAULT_LOCAL);
    }

    /**
     * Notify the analyzer of a batch of line edits with an explicit local convergence budget.
     *
     * @param edits Ordered list of line edits applied to the host buffer.
     * @param localBudget Budget for immediate local convergence ({@code null} defers all advancement).
     * @return {@link EditResult} containing convergence status, dirty range, and updated frontier.
     */
    public EditResult applyEdits(List<LineEdit> edits, Budget localBudget) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return new EditResult(true, 0, 0, 0);
        }
        int[] packedEdits = NativeBufferPack.packLineEdits(edits);
        Budget b = localBudget != null ? localBudget : Budget.UNLIMITED;
        int[] raw = nativeApplyEdits(handle, packedEdits, b.maxLines, b.maxBytes, b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readEditResult(raw);
    }

    /**
     * Incrementally advance the exact lexical frontier through {@code targetLine} (inclusive) with no budget limit.
     *
     * @param targetLine Zero-based inclusive target line index.
     * @return {@link AdvanceResult} reporting completion status, new frontier, and any state changes.
     */
    public AdvanceResult advanceHighlight(int targetLine) {
        return advanceHighlight(targetLine, Budget.UNLIMITED);
    }

    /**
     * Incrementally advance the exact lexical frontier through {@code targetLine} (inclusive) within {@code budget}.
     *
     * @param targetLine Zero-based inclusive target line index.
     * @param budget Time, line, byte, and cancellation budget ({@code null} means unlimited).
     * @return {@link AdvanceResult} reporting completion status, new frontier, and any state changes.
     */
    public AdvanceResult advanceHighlight(int targetLine, Budget budget) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return new AdvanceResult(AdvanceStatus.COMPLETE, 0, 0, false, 0, 0);
        }
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] raw = nativeAdvanceHighlight(handle, targetLine, b.maxLines, b.maxBytes,
                b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readAdvanceResult(raw);
    }

    /**
     * Incrementally advance the structural Dyck B-Tree through {@code targetLine} (inclusive) with no budget limit.
     *
     * @param targetLine Zero-based inclusive target line index.
     * @return {@link AdvanceResult} reporting completion status and new structural frontier.
     */
    public AdvanceResult advanceStructure(int targetLine) {
        return advanceStructure(targetLine, Budget.UNLIMITED);
    }

    /**
     * Incrementally advance the structural Dyck B-Tree through {@code targetLine} (inclusive) within {@code budget}.
     *
     * @param targetLine Zero-based inclusive target line index.
     * @param budget Time, line, byte, and cancellation budget ({@code null} means unlimited).
     * @return {@link AdvanceResult} reporting completion status and new structural frontier.
     */
    public AdvanceResult advanceStructure(int targetLine, Budget budget) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return new AdvanceResult(AdvanceStatus.COMPLETE, 0, 0, false, 0, 0);
        }
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] raw = nativeAdvanceStructure(handle, targetLine, b.maxLines, b.maxBytes,
                b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readAdvanceResult(raw);
    }

    /**
     * Query highlight tokens for {@code [startLine, startLine + lineCount)} using
     * {@link ColumnUnit#UTF16_CODE_UNITS} and {@link HighlightMode#APPROXIMATE}.
     *
     * @param startLine Zero-based starting line of the viewport.
     * @param lineCount Number of lines to highlight.
     * @return {@link HighlightResult} containing line descriptors and flat tokens.
     */
    public HighlightResult queryHighlight(int startLine, int lineCount) {
        return queryHighlight(startLine, lineCount, ColumnUnit.UTF16_CODE_UNITS,
                HighlightMode.APPROXIMATE, Budget.UNLIMITED);
    }

    /**
     * Query highlight tokens for {@code [startLine, startLine + lineCount)}.
     *
     * @param startLine Zero-based starting line of the viewport.
     * @param lineCount Number of lines to highlight.
     * @param columnUnit Column encoding for emitted tokens.
     * @param mode Exact vs. approximate fallback behavior when ahead of the frontier.
     * @param budget Advancement budget ({@code null} means unlimited).
     * @return {@link HighlightResult} containing line descriptors and flat tokens.
     */
    public HighlightResult queryHighlight(int startLine, int lineCount, ColumnUnit columnUnit,
                                          HighlightMode mode, Budget budget) {
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        long handle = nativeHandle;
        if (handle == 0L) {
            return HighlightResult.empty(unit);
        }
        HighlightMode m = mode != null ? mode : HighlightMode.APPROXIMATE;
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] buffer = nativeQueryHighlight(handle, startLine, lineCount, unit.value, m.value,
                b.maxLines, b.maxBytes, b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readHighlightResult(buffer);
    }

    /**
     * Compute visible indent guides for {@code [startLine, startLine + lineCount)} with no budget limit.
     *
     * @param startLine Zero-based starting line.
     * @param lineCount Number of lines in the slice.
     * @return {@link IndentGuideResult}.
     */
    public IndentGuideResult queryIndentGuides(int startLine, int lineCount) {
        return queryIndentGuides(startLine, lineCount, Budget.UNLIMITED);
    }

    /**
     * Compute visible indent guides for {@code [startLine, startLine + lineCount)}.
     *
     * @param startLine Zero-based starting line.
     * @param lineCount Number of lines in the slice.
     * @param budget Advancement budget ({@code null} means unlimited).
     * @return {@link IndentGuideResult}.
     */
    public IndentGuideResult queryIndentGuides(int startLine, int lineCount, Budget budget) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return IndentGuideResult.empty();
        }
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] buffer = nativeQueryIndentGuides(handle, startLine, lineCount,
                b.maxLines, b.maxBytes, b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readIndentGuideResult(buffer);
    }

    /**
     * Compute bracket pairs for {@code [startLine, startLine + lineCount)} using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param startLine Zero-based starting line.
     * @param lineCount Number of lines in the slice.
     * @return {@link BracketResult}.
     */
    public BracketResult queryBracketPairs(int startLine, int lineCount) {
        return queryBracketPairs(startLine, lineCount, ColumnUnit.UTF16_CODE_UNITS, Budget.UNLIMITED);
    }

    /**
     * Compute bracket pairs for {@code [startLine, startLine + lineCount)}.
     *
     * @param startLine Zero-based starting line.
     * @param lineCount Number of lines in the slice.
     * @param columnUnit Column encoding for bracket ranges and partner ranges.
     * @param budget Advancement budget ({@code null} means unlimited).
     * @return {@link BracketResult}.
     */
    public BracketResult queryBracketPairs(int startLine, int lineCount, ColumnUnit columnUnit, Budget budget) {
        long handle = nativeHandle;
        if (handle == 0L) {
            return BracketResult.empty();
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] buffer = nativeQueryBracketPairs(handle, startLine, lineCount, unit.value,
                b.maxLines, b.maxBytes, b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readBracketResult(buffer);
    }

    /**
     * Find the matching partner for the bracket at {@code (line, column)} using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     * @return {@link BracketMatch}, or {@code null} if no matched bracket exists at that position.
     */
    public BracketMatch findMatchingBracket(int line, int column) {
        return findMatchingBracket(line, column, ColumnUnit.UTF16_CODE_UNITS, Budget.UNLIMITED);
    }

    /**
     * Find the matching partner for the bracket at {@code (line, column)} in O(log N).
     *
     * @param line Zero-based line index.
     * @param column Zero-based column offset in {@code columnUnit}.
     * @param columnUnit Column encoding of {@code column} and returned coordinates.
     * @param budget Optional advancement budget ({@code null} means unlimited).
     * @return {@link BracketMatch}, or {@code null} if no matched bracket exists at that position.
     */
    public BracketMatch findMatchingBracket(int line, int column, ColumnUnit columnUnit, Budget budget) {
        long handle = nativeHandle;
        if (handle == 0L || line < 0 || column < 0) {
            return null;
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        Budget b = budget != null ? budget : Budget.UNLIMITED;
        int[] raw = nativeFindMatchingBracket(handle, line, column, unit.value,
                b.maxLines, b.maxBytes, b.maxMicroseconds, b.cancelHandle());
        return NativeBufferPack.readBracketMatch(raw);
    }

    /**
     * @return Exclusive line index through which exact lexical states are valid.
     */
    public int highlightFrontier() {
        long handle = nativeHandle;
        return handle != 0L ? nativeHighlightFrontier(handle) : 0;
    }

    /**
     * @return Exclusive line index through which the structural Dyck B-Tree is valid.
     */
    public int structureFrontier() {
        long handle = nativeHandle;
        return handle != 0L ? nativeStructureFrontier(handle) : 0;
    }

    /**
     * @return {@link StylePalette} of the syntax bound to this analyzer, or {@code null} if closed.
     */
    public StylePalette palette() {
        long handle = nativeHandle;
        if (handle == 0L) {
            return null;
        }
        int[] packed = nativeGetPalette(handle);
        if (packed == null) {
            return null;
        }
        String[] names = nativeGetPaletteNames(handle);
        return NativeBufferPack.readStylePalette(packed, names);
    }

    synchronized void destroyInternal() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeHandle = 0L;
            nativeDestroy(handle);
        }
    }

    /**
     * Release the native analyzer handle. Safe to call more than once.
     * Has no effect on borrowed views returned by {@link DocumentAnalyzer#core()}.
     */
    @Override
    public synchronized void close() {
        if (!ownsHandle) {
            return;
        }
        destroyInternal();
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

    private static native int[] nativeApplyEdits(long handle, int[] edits, int maxLines, int maxBytes,
                                                 long maxMicroseconds, long cancelHandle);

    private static native int[] nativeAdvanceHighlight(long handle, int targetLine, int maxLines, int maxBytes,
                                                       long maxMicroseconds, long cancelHandle);

    private static native int[] nativeAdvanceStructure(long handle, int targetLine, int maxLines, int maxBytes,
                                                       long maxMicroseconds, long cancelHandle);

    private static native int[] nativeQueryHighlight(long handle, int startLine, int lineCount,
                                                     int columnUnit, int mode, int maxLines, int maxBytes,
                                                     long maxMicroseconds, long cancelHandle);

    private static native int[] nativeQueryIndentGuides(long handle, int startLine, int lineCount,
                                                        int maxLines, int maxBytes,
                                                        long maxMicroseconds, long cancelHandle);

    private static native int[] nativeQueryBracketPairs(long handle, int startLine, int lineCount,
                                                        int columnUnit, int maxLines, int maxBytes,
                                                        long maxMicroseconds, long cancelHandle);

    private static native int[] nativeFindMatchingBracket(long handle, int line, int col, int columnUnit,
                                                          int maxLines, int maxBytes,
                                                          long maxMicroseconds, long cancelHandle);

    private static native int nativeHighlightFrontier(long handle);

    private static native int nativeStructureFrontier(long handle);

    private static native int[] nativeGetPalette(long handle);

    private static native String[] nativeGetPaletteNames(long handle);
}
