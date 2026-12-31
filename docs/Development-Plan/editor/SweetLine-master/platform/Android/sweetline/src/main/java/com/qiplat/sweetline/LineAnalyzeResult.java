package com.qiplat.sweetline;

import java.util.Collections;
import java.util.List;

/**
 * Result of analyzing a single line via {@link Engine#analyzeLine}.
 */
public final class LineAnalyzeResult {
    /** Lexical state ID at the end of the line. */
    public final int endState;
    /** Whether highlighting on this line was truncated by {@link AnalyzerConfig#maxLineBytes}. */
    public final boolean isTruncated;
    /** Unmodifiable list of tokens emitted for the line. */
    public final List<Token> tokens;

    /**
     * Construct a single-line analysis result.
     *
     * @param endState Ending lexical state ID.
     * @param isTruncated Whether the line was truncated.
     * @param tokens Tokens produced for the line.
     */
    public LineAnalyzeResult(int endState, boolean isTruncated, List<Token> tokens) {
        this.endState = endState;
        this.isTruncated = isTruncated;
        this.tokens = tokens != null ? Collections.unmodifiableList(tokens) : Collections.<Token>emptyList();
    }

    /**
     * @return Empty single-line analysis result.
     */
    public static LineAnalyzeResult empty() {
        return new LineAnalyzeResult(0, false, Collections.<Token>emptyList());
    }
}
