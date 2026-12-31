package com.qiplat.sweetline;

import java.util.Collections;
import java.util.List;

/**
 * Bracket pair analysis output for a document or visible line slice.
 */
public final class BracketResult {
    /** Zero-based starting line of the queried slice. */
    public final int startLine;
    /** Total line count of the document at query time. */
    public final int totalLineCount;
    /** Per-line bracket lists covering {@code [startLine, startLine + lines.size())}. */
    public final List<LineBrackets> lines;

    /**
     * Construct a bracket pair analysis result.
     *
     * @param startLine Zero-based starting line of the slice.
     * @param totalLineCount Total document line count.
     * @param lines Per-line bracket token lists.
     */
    public BracketResult(int startLine, int totalLineCount, List<LineBrackets> lines) {
        this.startLine = startLine;
        this.totalLineCount = totalLineCount;
        this.lines = lines != null ? Collections.unmodifiableList(lines) : Collections.<LineBrackets>emptyList();
    }

    /**
     * @return Empty bracket pair result.
     */
    public static BracketResult empty() {
        return new BracketResult(0, 0, Collections.<LineBrackets>emptyList());
    }
}
