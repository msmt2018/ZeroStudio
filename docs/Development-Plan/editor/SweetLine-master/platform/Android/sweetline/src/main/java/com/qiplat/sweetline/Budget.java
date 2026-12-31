package com.qiplat.sweetline;

/**
 * Cooperative line, byte, and time budget with an optional {@link CancelToken} for incremental analysis.
 */
public final class Budget {
    /** Unlimited, uncancellable budget. */
    public static final Budget UNLIMITED = new Budget(0, 0, 0L, null);
    /** Default local convergence budget for {@link Analyzer#applyEdit} ({16 lines, 150 us}). */
    public static final Budget DEFAULT_LOCAL = new Budget(16, 0, 150L, null);

    /** Maximum number of lines to process (0 means unlimited). */
    public final int maxLines;
    /** Maximum number of UTF-8 bytes to process (0 means unlimited). */
    public final int maxBytes;
    /** Maximum wall-clock duration in microseconds (0 means unlimited). */
    public final long maxMicroseconds;
    /** Optional cooperative cancellation token polled periodically during native execution. */
    public final CancelToken cancelToken;

    /**
     * Construct a budget with explicit limits and optional cancellation token.
     *
     * @param maxLines Maximum lines to process (0 means unlimited).
     * @param maxBytes Maximum UTF-8 bytes to process (0 means unlimited).
     * @param maxMicroseconds Maximum wall-clock microseconds (0 means unlimited).
     * @param cancelToken Optional {@link CancelToken}, or {@code null}.
     */
    public Budget(int maxLines, int maxBytes, long maxMicroseconds, CancelToken cancelToken) {
        this.maxLines = maxLines;
        this.maxBytes = maxBytes;
        this.maxMicroseconds = maxMicroseconds;
        this.cancelToken = cancelToken;
    }

    /**
     * Construct a budget without a cancellation token.
     *
     * @param maxLines Maximum lines to process (0 means unlimited).
     * @param maxBytes Maximum UTF-8 bytes to process (0 means unlimited).
     * @param maxMicroseconds Maximum wall-clock microseconds (0 means unlimited).
     */
    public Budget(int maxLines, int maxBytes, long maxMicroseconds) {
        this(maxLines, maxBytes, maxMicroseconds, null);
    }

    /**
     * Return an unlimited, uncancellable budget.
     *
     * @return {@link #UNLIMITED}.
     */
    public static Budget unlimited() {
        return UNLIMITED;
    }

    /**
     * Construct a wall-clock time-limited budget with an optional cancellation token.
     *
     * @param maxMicroseconds Time cap in microseconds.
     * @param cancelToken Optional cancellation token.
     * @return Time-limited budget.
     */
    public static Budget withTimeLimit(long maxMicroseconds, CancelToken cancelToken) {
        return new Budget(0, 0, maxMicroseconds, cancelToken);
    }

    /**
     * Construct an unlimited budget guarded only by a {@link CancelToken}.
     *
     * @param cancelToken Cancellation token.
     * @return Cancellable budget.
     */
    public static Budget withCancelToken(CancelToken cancelToken) {
        return new Budget(0, 0, 0L, cancelToken);
    }

    long cancelHandle() {
        return cancelToken != null ? cancelToken.getNativeHandle() : 0L;
    }
}
