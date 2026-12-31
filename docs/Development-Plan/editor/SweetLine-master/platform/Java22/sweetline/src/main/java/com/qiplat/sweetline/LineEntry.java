package com.qiplat.sweetline;

/**
 * Per-line slice descriptor indexing into {@link HighlightResult#tokens()}.
 *
 * @param tokenOffset start index in {@link HighlightResult#tokens()}
 * @param tokenCount  number of tokens belonging to this line
 * @param endState    interned lexical state ID at the end of this line
 * @param flags       bitmask of line flags (such as {@link #FLAG_TRUNCATED})
 */
public record LineEntry(int tokenOffset, int tokenCount, int endState, int flags) {

    /** Bit flag indicating the line exceeded {@code maxLineBytes} and was truncated. */
    public static final int FLAG_TRUNCATED = 1;

    /**
     * Returns {@code true} if highlighting on this line was truncated by {@code maxLineBytes}.
     */
    public boolean isTruncated() {
        return (flags & FLAG_TRUNCATED) != 0;
    }
}
