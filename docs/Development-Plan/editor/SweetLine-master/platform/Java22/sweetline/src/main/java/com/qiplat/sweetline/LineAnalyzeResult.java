package com.qiplat.sweetline;

import java.util.List;

/**
 * Single-line stateless highlight analysis result returned by {@link Engine#analyzeLine}.
 *
 * @param tokens    highlight tokens on the analyzed line
 * @param endState  lexical state ID at the end of the line (pass as {@code startState} for the next line)
 * @param truncated {@code true} if line highlighting was truncated by {@code maxLineBytes}
 */
public record LineAnalyzeResult(List<Token> tokens, int endState, boolean truncated) {

    public LineAnalyzeResult {
        tokens = tokens == null ? List.of() : List.copyOf(tokens);
    }
}
