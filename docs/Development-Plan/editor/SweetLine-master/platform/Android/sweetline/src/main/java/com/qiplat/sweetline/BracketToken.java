package com.qiplat.sweetline;

/**
 * Single resolved bracket token with nesting depth, direction, and optional matching partner range.
 */
public final class BracketToken {
    /** Position range of this bracket token. */
    public final Range range;
    /** Position range of the matching partner bracket, or {@code null} when not matched. */
    public final Range partnerRange;
    /** Zero-based bracket nesting depth. */
    public final int depth;
    /** Opening or closing bracket direction. */
    public final BracketKind kind;
    /** Match resolution state. */
    public final BracketMatchState state;

    /**
     * Construct a resolved bracket token.
     *
     * @param range Position range of this bracket.
     * @param partnerRange Partner bracket range when {@code state == BracketMatchState.MATCHED}, else {@code null}.
     * @param depth Zero-based nesting depth.
     * @param kind Opening or closing bracket kind.
     * @param state Match resolution state.
     */
    public BracketToken(Range range, Range partnerRange, int depth, BracketKind kind, BracketMatchState state) {
        this.range = range;
        this.partnerRange = partnerRange;
        this.depth = depth;
        this.kind = kind != null ? kind : BracketKind.OPEN;
        this.state = state != null ? state : BracketMatchState.UNMATCHED;
    }
}
