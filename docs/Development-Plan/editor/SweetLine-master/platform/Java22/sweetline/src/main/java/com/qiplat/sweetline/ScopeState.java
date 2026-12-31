package com.qiplat.sweetline;

/**
 * Structural scope transition state of a line for indent guide analysis.
 */
public enum ScopeState {
    /** Line opens a scope block. */
    START(0),
    /** Line closes a scope block. */
    END(1),
    /** Regular content line inside the current scope depth. */
    CONTENT(2);

    private final int value;

    ScopeState(int value) {
        this.value = value;
    }

    /**
     * Returns the native integer value for this scope state.
     */
    public int value() {
        return value;
    }

    /**
     * Converts a native integer value to a {@link ScopeState}.
     */
    public static ScopeState fromValue(int value) {
        return switch (value) {
            case 0 -> START;
            case 1 -> END;
            default -> CONTENT;
        };
    }
}
