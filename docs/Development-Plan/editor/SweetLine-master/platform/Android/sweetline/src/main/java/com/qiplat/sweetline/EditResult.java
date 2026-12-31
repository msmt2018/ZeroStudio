package com.qiplat.sweetline;

/**
 * Summary returned by {@link Analyzer#applyEdit} and {@link Analyzer#applyEdits}.
 */
public final class EditResult {
    /** Whether lexical state converged back into the cached reusable tail or reached EOF. */
    public final boolean converged;
    /** Zero-based first line whose highlight may have changed. */
    public final int dirtyStartLine;
    /** Number of lines whose highlight may have changed. */
    public final int dirtyLineCount;
    /** Updated exact lexical frontier (exclusive line index). */
    public final int exactFrontierLine;

    /**
     * Construct an edit result summary.
     *
     * @param converged True if state converged into the reusable tail or reached EOF.
     * @param dirtyStartLine First potentially affected line.
     * @param dirtyLineCount Count of potentially affected lines.
     * @param exactFrontierLine Current exact lexical frontier (exclusive).
     */
    public EditResult(boolean converged, int dirtyStartLine, int dirtyLineCount, int exactFrontierLine) {
        this.converged = converged;
        this.dirtyStartLine = dirtyStartLine;
        this.dirtyLineCount = dirtyLineCount;
        this.exactFrontierLine = exactFrontierLine;
    }

    @Override
    public String toString() {
        return "EditResult(converged=" + converged + ", dirtyStartLine=" + dirtyStartLine
                + ", dirtyLineCount=" + dirtyLineCount + ", exactFrontierLine=" + exactFrontierLine + ")";
    }
}
