package com.qiplat.sweetline;

import java.util.List;
import java.util.Objects;

/**
 * Immutable flat highlight output covering a document or viewport line slice.
 *
 * @param startLine         zero-based starting line represented by {@code lines.get(0)}
 * @param totalLineCount    total line count of the document at query time
 * @param exactFrontierLine current exact lexical frontier (exclusive line index)
 * @param columnUnit        column encoding used by all tokens in this result
 * @param status            advance status encountered while fulfilling the query
 * @param isApproximate     {@code true} if tokens were produced using approximate lookback
 * @param lines             per-line token slice descriptors
 * @param tokens            contiguous flat list of tokens referenced by {@link LineEntry}
 */
public record HighlightResult(int startLine, int totalLineCount, int exactFrontierLine, ColumnUnit columnUnit,
                              AdvanceStatus status, boolean isApproximate, List<LineEntry> lines, List<Token> tokens) {

    public HighlightResult {
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        Objects.requireNonNull(status, "status must not be null");
        lines = lines == null ? List.of() : List.copyOf(lines);
        tokens = tokens == null ? List.of() : List.copyOf(tokens);
    }

    /**
     * Returns an unmodifiable view of tokens for a zero-based relative line index in {@code [0, lines.size())}.
     */
    public List<Token> tokensOfLine(int relativeLine) {
        LineEntry entry = lines.get(relativeLine);
        if (entry.tokenCount() == 0) {
            return List.of();
        }
        return tokens.subList(entry.tokenOffset(), entry.tokenOffset() + entry.tokenCount());
    }

    /**
     * Returns the total number of token spans across all lines in this result.
     */
    public int spanCount() {
        return tokens.size();
    }

    /**
     * Returns the number of lines contained in this result slice.
     */
    public int lineCount() {
        return lines.size();
    }

    /**
     * Returns an empty {@link HighlightResult} with the given column unit.
     */
    public static HighlightResult empty(ColumnUnit columnUnit) {
        return new HighlightResult(0, 0, 0, columnUnit, AdvanceStatus.COMPLETE, false, List.of(), List.of());
    }
}
