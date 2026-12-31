package com.qiplat.sweetline;

/**
 * Highlight accuracy mode when querying a viewport ahead of the exact lexical frontier.
 */
public enum HighlightMode {
    /** Strictly advance the exact lexical frontier through the viewport end (subject to budget). */
    EXACT(0),
    /** Immediately approximate via local lookback if the exact frontier is behind the viewport. */
    APPROXIMATE(1);

    /** Numeric value matching native {@code sweetline::HighlightMode}. */
    public final int value;

    HighlightMode(int value) {
        this.value = value;
    }

    /**
     * Resolve a {@link HighlightMode} from its native integer code.
     *
     * @param value Native enum value.
     * @return Corresponding {@link HighlightMode}, defaulting to {@link #APPROXIMATE}.
     */
    public static HighlightMode fromValue(int value) {
        return value == 0 ? EXACT : APPROXIMATE;
    }
}
