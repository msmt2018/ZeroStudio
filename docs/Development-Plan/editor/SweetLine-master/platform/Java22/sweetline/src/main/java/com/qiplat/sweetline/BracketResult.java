package com.qiplat.sweetline;

import java.util.List;

/**
 * Bracket pair analysis output for a document or visible line slice.
 *
 * @param startLine      zero-based starting line of the queried slice
 * @param totalLineCount total line count of the document at query time
 * @param lines          per-line bracket token lists covering {@code [startLine, startLine + lines.size())}
 */
public record BracketResult(int startLine, int totalLineCount, List<LineBrackets> lines) {

    public BracketResult {
        lines = lines == null ? List.of() : List.copyOf(lines);
    }

    /**
     * Returns an empty {@link BracketResult}.
     */
    public static BracketResult empty() {
        return new BracketResult(0, 0, List.of());
    }
}
