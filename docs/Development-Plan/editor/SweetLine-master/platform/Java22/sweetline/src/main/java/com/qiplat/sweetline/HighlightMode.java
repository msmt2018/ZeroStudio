package com.qiplat.sweetline;

/**
 * Highlight accuracy mode when querying a viewport ahead of the exact lexical frontier.
 */
public enum HighlightMode {
    /** Strictly advance the exact lexical frontier through the viewport end (subject to budget). */
    EXACT(0),
    /** Immediately approximate via local lookback if the exact frontier is behind. */
    APPROXIMATE(1);

    private final int value;

    HighlightMode(int value) {
        this.value = value;
    }

    /**
     * Returns the native C enum value for this mode.
     */
    public int value() {
        return value;
    }

    /**
     * Converts a native C enum value to a {@link HighlightMode}.
     */
    public static HighlightMode fromValue(int value) {
        return value == 0 ? EXACT : APPROXIMATE;
    }
}
