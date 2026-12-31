package com.qiplat.sweetline;

/**
 * Compact highlight token span within a single line.
 *
 * @param start   starting column offset in the requested {@link ColumnUnit}
 * @param length  token length in the requested {@link ColumnUnit}
 * @param styleId numeric style ID (0 means unstyled)
 * @param flags   reserved bit flags
 */
public record Token(int start, int length, int styleId, int flags) {

    /**
     * Returns the exclusive ending column ({@code start + length}).
     */
    public int end() {
        return start + length;
    }
}
