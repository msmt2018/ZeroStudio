package com.qiplat.sweetline;

/**
 * Cooperative line, byte, and wall-clock time budget with an optional {@link CancelToken}.
 * A value of {@code 0} for any numeric limit means unlimited.
 *
 * @param maxLines        maximum number of lines to process (0 = unlimited)
 * @param maxBytes        maximum number of UTF-8 bytes to process (0 = unlimited)
 * @param maxMicroseconds maximum wall-clock duration in microseconds (0 = unlimited)
 * @param cancelToken     optional cooperative cancellation token (may be {@code null})
 */
public record Budget(int maxLines, int maxBytes, long maxMicroseconds, CancelToken cancelToken) {

    /** Unlimited, uncancellable budget. */
    public static final Budget UNLIMITED = new Budget(0, 0, 0L, null);

    public Budget {
        if (maxLines < 0 || maxBytes < 0 || maxMicroseconds < 0) {
            throw new IllegalArgumentException("Budget limits must be non-negative");
        }
    }

    /**
     * Creates a budget without a cancellation token.
     */
    public Budget(int maxLines, int maxBytes, long maxMicroseconds) {
        this(maxLines, maxBytes, maxMicroseconds, null);
    }

    /**
     * Returns an unlimited, uncancellable budget.
     */
    public static Budget unlimited() {
        return UNLIMITED;
    }

    /**
     * Creates a budget limited only by line count.
     */
    public static Budget ofLines(int maxLines) {
        return new Budget(maxLines, 0, 0L, null);
    }

    /**
     * Creates a budget limited only by wall-clock microseconds.
     */
    public static Budget ofMicroseconds(long maxMicroseconds) {
        return new Budget(0, 0, maxMicroseconds, null);
    }

    /**
     * Creates an unlimited budget bound to a {@link CancelToken}.
     */
    public static Budget ofCancelToken(CancelToken cancelToken) {
        return new Budget(0, 0, 0L, cancelToken);
    }

    /**
     * Returns a copy of this budget with the specified cancellation token.
     */
    public Budget withCancelToken(CancelToken cancelToken) {
        return new Budget(maxLines, maxBytes, maxMicroseconds, cancelToken);
    }
}
