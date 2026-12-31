package com.qiplat.sweetline;

import java.util.Collections;
import java.util.List;

/**
 * Ordered list of bracket tokens occurring on a single line.
 */
public final class LineBrackets {
    /** Bracket tokens ordered left-to-right on this line. */
    public final List<BracketToken> tokens;

    /**
     * Construct a line bracket container.
     *
     * @param tokens Ordered bracket tokens on this line.
     */
    public LineBrackets(List<BracketToken> tokens) {
        this.tokens = tokens != null ? Collections.unmodifiableList(tokens) : Collections.<BracketToken>emptyList();
    }
}
