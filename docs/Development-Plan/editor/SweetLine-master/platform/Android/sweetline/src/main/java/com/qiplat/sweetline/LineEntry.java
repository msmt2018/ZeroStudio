package com.qiplat.sweetline;

/**
 * Per-line slice metadata indexing into {@link HighlightResult#tokens}.
 */
public final class LineEntry {
    /** Flag bit indicating the line exceeded {@link AnalyzerConfig#maxLineBytes} and was truncated. */
    public static final int FLAG_TRUNCATED = 1;

    /** Starting index into {@link HighlightResult#tokens} for this line. */
    public final int tokenOffset;
    /** Number of contiguous tokens belonging to this line. */
    public final int tokenCount;
    /** Interned lexical state ID at the end of this line. */
    public final int endState;
    /** Bitmask of line flags (such as {@link #FLAG_TRUNCATED}). */
    public final int flags;

    /**
     * Construct a per-line entry descriptor.
     *
     * @param tokenOffset Starting token index in {@link HighlightResult#tokens}.
     * @param tokenCount Number of tokens on this line.
     * @param endState Lexical state ID at line end.
     * @param flags Line flags bitmask.
     */
    public LineEntry(int tokenOffset, int tokenCount, int endState, int flags) {
        this.tokenOffset = tokenOffset;
        this.tokenCount = tokenCount;
        this.endState = endState;
        this.flags = flags;
    }

    /**
     * @return {@code true} if highlighting on this line was truncated by {@link AnalyzerConfig#maxLineBytes}.
     */
    public boolean isTruncated() {
        return (flags & FLAG_TRUNCATED) != 0;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof LineEntry)) {
            return false;
        }
        LineEntry other = (LineEntry) obj;
        return tokenOffset == other.tokenOffset && tokenCount == other.tokenCount
                && endState == other.endState && flags == other.flags;
    }

    @Override
    public int hashCode() {
        int result = tokenOffset;
        result = 31 * result + tokenCount;
        result = 31 * result + endState;
        result = 31 * result + flags;
        return result;
    }

    @Override
    public String toString() {
        return "LineEntry(tokenOffset=" + tokenOffset + ", tokenCount=" + tokenCount
                + ", endState=" + endState + ", flags=" + flags + ")";
    }
}
