package com.qiplat.sweetline;

/**
 * Summary output from {@link Analyzer#applyEdit} and {@link Analyzer#applyEdits}.
 *
 * @param converged         {@code true} if lexical states converged into the cached tail or reached EOF
 * @param dirtyStartLine    zero-based first line whose highlight may have changed
 * @param dirtyLineCount    number of lines whose highlight may have changed
 * @param exactFrontierLine current exact lexical frontier (exclusive line index)
 */
public record EditResult(boolean converged, int dirtyStartLine, int dirtyLineCount, int exactFrontierLine) {
}
