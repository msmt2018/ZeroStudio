package com.qiplat.sweetline;

import java.util.AbstractList;
import java.util.Collections;
import java.util.List;
import java.util.RandomAccess;

/**
 * Flat highlight output covering a document or viewport slice, storing contiguous {@link LineEntry}
 * descriptors and a flat {@link Token} array for minimal allocations.
 */
public final class HighlightResult {
    private static final LineEntry[] EMPTY_LINES = new LineEntry[0];
    private static final Token[] EMPTY_TOKENS = new Token[0];

    /** Zero-based starting line index represented by {@code lines[0]}. */
    public final int startLine;
    /** Total line count of the document at query time. */
    public final int totalLineCount;
    /** Exact lexical state frontier (exclusive line index) at query completion. */
    public final int exactFrontierLine;
    /** Column encoding used by all tokens in this result. */
    public final ColumnUnit columnUnit;
    /** Completion status encountered while satisfying this query. */
    public final AdvanceStatus status;
    /** Whether tokens were produced via local lookback approximation rather than exact state. */
    public final boolean isApproximate;
    /** Per-line token slice descriptors covering {@code [startLine, startLine + lines.length)}. */
    public final LineEntry[] lines;
    /** Contiguous flat array of tokens referenced by {@link LineEntry#tokenOffset} and {@link LineEntry#tokenCount}. */
    public final Token[] tokens;

    /**
     * Construct a highlight result.
     *
     * @param startLine Zero-based starting line index.
     * @param totalLineCount Total document line count.
     * @param exactFrontierLine Exact lexical frontier (exclusive).
     * @param columnUnit Column encoding of emitted tokens.
     * @param status Advance status of the query.
     * @param isApproximate Whether lookback approximation was used.
     * @param lines Per-line slice descriptors.
     * @param tokens Flat token array.
     */
    public HighlightResult(int startLine, int totalLineCount, int exactFrontierLine, ColumnUnit columnUnit,
                           AdvanceStatus status, boolean isApproximate, LineEntry[] lines, Token[] tokens) {
        this.startLine = startLine;
        this.totalLineCount = totalLineCount;
        this.exactFrontierLine = exactFrontierLine;
        this.columnUnit = columnUnit != null ? columnUnit : ColumnUnit.UTF8_BYTES;
        this.status = status != null ? status : AdvanceStatus.COMPLETE;
        this.isApproximate = isApproximate;
        this.lines = lines != null ? lines : EMPTY_LINES;
        this.tokens = tokens != null ? tokens : EMPTY_TOKENS;
    }

    /**
     * Create an empty {@link HighlightResult}.
     *
     * @param columnUnit Column encoding to tag on the empty result.
     * @return Empty highlight result.
     */
    public static HighlightResult empty(ColumnUnit columnUnit) {
        return new HighlightResult(0, 0, 0, columnUnit, AdvanceStatus.COMPLETE, false, EMPTY_LINES, EMPTY_TOKENS);
    }

    /**
     * @return Number of lines included in this result slice.
     */
    public int lineCount() {
        return lines.length;
    }

    /**
     * @return Total number of tokens across all lines in this result.
     */
    public int spanCount() {
        return tokens.length;
    }

    /**
     * Return a zero-copy unmodifiable {@link List} view over the tokens of a relative line.
     *
     * @param relativeLine Zero-based offset into {@link #lines} ({@code 0 .. lines.length - 1}).
     * @return Contiguous token list view for that line.
     */
    public List<Token> tokensOfLine(int relativeLine) {
        if (relativeLine < 0 || relativeLine >= lines.length) {
            return Collections.emptyList();
        }
        LineEntry entry = lines[relativeLine];
        if (entry == null || entry.tokenCount <= 0) {
            return Collections.emptyList();
        }
        final int offset = entry.tokenOffset;
        final int count = Math.min(entry.tokenCount, Math.max(0, tokens.length - offset));
        if (offset < 0 || count <= 0) {
            return Collections.emptyList();
        }
        return new TokenSliceList(tokens, offset, count);
    }

    private static final class TokenSliceList extends AbstractList<Token> implements RandomAccess {
        private final Token[] array;
        private final int offset;
        private final int count;

        TokenSliceList(Token[] array, int offset, int count) {
            this.array = array;
            this.offset = offset;
            this.count = count;
        }

        @Override
        public Token get(int index) {
            if (index < 0 || index >= count) {
                throw new IndexOutOfBoundsException("Index: " + index + ", Size: " + count);
            }
            return array[offset + index];
        }

        @Override
        public int size() {
            return count;
        }
    }
}
