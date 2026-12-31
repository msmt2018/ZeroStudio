package com.qiplat.sweetline;

/**
 * Direction of a bracket token.
 */
public enum BracketKind {
    /** Opening bracket marker (for example {@code (}, {@code [}, {@code &#123;}). */
    OPEN(0),
    /** Closing bracket marker (for example {@code )}, {@code ]}, {@code &#125;}). */
    CLOSE(1);

    /** Numeric value matching native {@code sweetline::BracketKind}. */
    public final int value;

    BracketKind(int value) {
        this.value = value;
    }

    /**
     * Resolve a {@link BracketKind} from its native integer code.
     *
     * @param value Native enum value.
     * @return Corresponding {@link BracketKind}, defaulting to {@link #OPEN}.
     */
    public static BracketKind fromValue(int value) {
        return value == 1 ? CLOSE : OPEN;
    }
}
