package com.qiplat.sweetline;

import java.util.List;

/**
 * Ordered list of bracket tokens occurring on a single line.
 *
 * @param tokens bracket tokens from left to right on this line
 */
public record LineBrackets(List<BracketToken> tokens) {

    public LineBrackets {
        tokens = tokens == null ? List.of() : List.copyOf(tokens);
    }
}
