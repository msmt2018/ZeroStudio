package com.qiplat.sweetline;

/**
 * Compact highlight token span within a single line.
 */
public final class Token {
    /** Starting column offset within the line in the active {@link ColumnUnit}. */
    public final int start;
    /** Token length within the line in the active {@link ColumnUnit}. */
    public final int length;
    /** Style identifier (0 means unstyled; non-zero indexes into {@link StylePalette} or host theme). */
    public final int styleId;
    /** Reserved token bit flags. */
    public final int flags;

    /**
     * Construct a token span.
     *
     * @param start Starting column offset within the line.
     * @param length Token length within the line.
     * @param styleId Numeric style ID.
     * @param flags Reserved bit flags.
     */
    public Token(int start, int length, int styleId, int flags) {
        this.start = start;
        this.length = length;
        this.styleId = styleId;
        this.flags = flags;
    }

    /**
     * @return Exclusive ending column offset ({@code start + length}).
     */
    public int end() {
        return start + length;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Token)) {
            return false;
        }
        Token other = (Token) obj;
        return start == other.start && length == other.length
                && styleId == other.styleId && flags == other.flags;
    }

    @Override
    public int hashCode() {
        int result = start;
        result = 31 * result + length;
        result = 31 * result + styleId;
        result = 31 * result + flags;
        return result;
    }

    @Override
    public String toString() {
        return "Token(start=" + start + ", length=" + length + ", styleId=" + styleId + ", flags=" + flags + ")";
    }
}
