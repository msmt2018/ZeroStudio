package com.qiplat.sweetline;

/**
 * Match resolution state of a {@link BracketToken}.
 */
public enum BracketMatchState {
    /** Matching partner bracket was located and {@link BracketToken#partnerRange} is valid. */
    MATCHED(0),
    /** No matching partner exists anywhere in the document. */
    UNMATCHED(1),
    /** Search stopped before EOF due to budget or cancellation. */
    UNKNOWN(2);

    /** Numeric value matching native {@code sweetline::BracketMatchState}. */
    public final int value;

    BracketMatchState(int value) {
        this.value = value;
    }

    /**
     * Resolve a {@link BracketMatchState} from its native integer code.
     *
     * @param value Native enum value.
     * @return Corresponding {@link BracketMatchState}, defaulting to {@link #UNMATCHED}.
     */
    public static BracketMatchState fromValue(int value) {
        switch (value) {
            case 0:
                return MATCHED;
            case 2:
                return UNKNOWN;
            case 1:
            default:
                return UNMATCHED;
        }
    }
}
