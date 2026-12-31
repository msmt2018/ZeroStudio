package com.qiplat.sweetline;

/**
 * Structural scope transition state of a line for indent guide analysis.
 */
public enum ScopeState {
    /** Line opens a scope block. */
    START(0),
    /** Line closes a scope block. */
    END(1),
    /** Regular content line inside the active scope depth. */
    CONTENT(2);

    /** Numeric value matching native {@code sweetline::ScopeState}. */
    public final int value;

    ScopeState(int value) {
        this.value = value;
    }

    /**
     * Resolve a {@link ScopeState} from its native integer code.
     *
     * @param value Native enum value.
     * @return Corresponding {@link ScopeState}, defaulting to {@link #CONTENT}.
     */
    public static ScopeState fromValue(int value) {
        switch (value) {
            case 0:
                return START;
            case 1:
                return END;
            case 2:
            default:
                return CONTENT;
        }
    }
}
