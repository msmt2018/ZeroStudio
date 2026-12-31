package com.qiplat.sweetline;

/**
 * Completion status of a budgeted or cancellable incremental analysis operation.
 */
public enum AdvanceStatus {
    /** The requested target range was completely analyzed. */
    COMPLETE(0),
    /** Analysis stopped early because a line, byte, or time budget was exhausted. */
    BUDGET_EXCEEDED(1),
    /** Analysis stopped early because the associated {@link CancelToken} was cancelled. */
    CANCELLED(2);

    private final int value;

    AdvanceStatus(int value) {
        this.value = value;
    }

    /**
     * Returns the native C enum value for this status.
     */
    public int value() {
        return value;
    }

    /**
     * Converts a native C enum value to an {@link AdvanceStatus}.
     */
    public static AdvanceStatus fromValue(int value) {
        return switch (value) {
            case 1 -> BUDGET_EXCEEDED;
            case 2 -> CANCELLED;
            default -> COMPLETE;
        };
    }
}
