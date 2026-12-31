package com.qiplat.sweetline;

/**
 * Match resolution state of a bracket token.
 */
public enum BracketMatchState {
    /** Matching partner bracket was located and {@link BracketToken#partnerRange()} is non-null. */
    MATCHED(0),
    /** No matching partner bracket exists anywhere in the document. */
    UNMATCHED(1),
    /** Search stopped before EOF due to budget exhaustion or cancellation. */
    UNKNOWN(2);

    private final int value;

    BracketMatchState(int value) {
        this.value = value;
    }

    /**
     * Returns the native integer value for this match state.
     */
    public int value() {
        return value;
    }

    /**
     * Converts a native integer value to a {@link BracketMatchState}.
     */
    public static BracketMatchState fromValue(int value) {
        return switch (value) {
            case 0 -> MATCHED;
            case 1 -> UNMATCHED;
            default -> UNKNOWN;
        };
    }
}
