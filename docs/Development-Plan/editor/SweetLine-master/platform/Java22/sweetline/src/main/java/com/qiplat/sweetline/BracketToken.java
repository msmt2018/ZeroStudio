package com.qiplat.sweetline;

import java.util.Objects;

/**
 * Single resolved bracket token with nesting depth and optional partner range.
 *
 * @param range        range of this bracket token
 * @param depth        zero-based bracket nesting depth
 * @param kind         opening or closing bracket kind
 * @param state        match resolution state
 * @param partnerRange range of the matching partner bracket when {@code state == MATCHED}, or {@code null} otherwise
 */
public record BracketToken(Range range, int depth, BracketKind kind, BracketMatchState state, Range partnerRange) {

    public BracketToken {
        Objects.requireNonNull(range, "range must not be null");
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(state, "state must not be null");
    }
}
