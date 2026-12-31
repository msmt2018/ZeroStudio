package com.qiplat.sweetline;

/**
 * Completion status of a budgeted or cancellable incremental analysis operation.
 */
public enum AdvanceStatus {
    /** Requested target range was fully analyzed. */
    COMPLETE(0),
    /** Stopped early because line, byte, or time budget was exhausted. */
    BUDGET_EXCEEDED(1),
    /** Stopped early because the cooperative {@link CancelToken} was triggered. */
    CANCELLED(2);

    /** Numeric value matching native {@code sweetline::AdvanceStatus}. */
    public final int value;

    AdvanceStatus(int value) {
        this.value = value;
    }

    /**
     * Resolve an {@link AdvanceStatus} from its native integer code.
     *
     * @param value Native enum value.
     * @return Corresponding {@link AdvanceStatus}, defaulting to {@link #COMPLETE}.
     */
    public static AdvanceStatus fromValue(int value) {
        switch (value) {
            case 1:
                return BUDGET_EXCEEDED;
            case 2:
                return CANCELLED;
            case 0:
            default:
                return COMPLETE;
        }
    }
}
