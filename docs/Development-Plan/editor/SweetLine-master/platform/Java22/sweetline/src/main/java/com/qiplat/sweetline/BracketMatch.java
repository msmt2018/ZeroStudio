package com.qiplat.sweetline;

import java.util.Objects;

/**
 * Matched bracket pair coordinates returned by {@link Analyzer#findMatchingBracket}
 * and {@link DocumentAnalyzer#findMatchingBracket}.
 *
 * @param self    range of the queried bracket
 * @param partner range of the matching partner bracket
 */
public record BracketMatch(Range self, Range partner) {

    public BracketMatch {
        Objects.requireNonNull(self, "self must not be null");
        Objects.requireNonNull(partner, "partner must not be null");
    }
}
