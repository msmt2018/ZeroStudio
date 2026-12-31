package com.qiplat.sweetline;

/**
 * Direction of a bracket token.
 */
public enum BracketKind {
    /** Opening bracket marker (for example {@code (}, {@code [}, {@code &#123;}). */
    OPEN(0),
    /** Closing bracket marker (for example {@code )}, {@code ]}, {@code &#125;}). */
    CLOSE(1);

    private final int value;

    BracketKind(int value) {
        this.value = value;
    }

    /**
     * Returns the native integer value for this bracket kind.
     */
    public int value() {
        return value;
    }

    /**
     * Converts a native integer value to a {@link BracketKind}.
     */
    public static BracketKind fromValue(int value) {
        return value == 1 ? CLOSE : OPEN;
    }
}
