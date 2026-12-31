package com.qiplat.sweetline;

/**
 * Branch keyword anchor (such as {@code else}, {@code elif}, {@code case}) attached to an {@link IndentGuideLine}.
 */
public final class BranchPoint {
    /** Zero-based line index of the branch keyword. */
    public final int line;
    /** Zero-based column of the branch keyword. */
    public final int column;

    /**
     * Construct a branch point.
     *
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     */
    public BranchPoint(int line, int column) {
        this.line = line;
        this.column = column;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BranchPoint)) {
            return false;
        }
        BranchPoint other = (BranchPoint) obj;
        return line == other.line && column == other.column;
    }

    @Override
    public int hashCode() {
        return 31 * line + column;
    }

    @Override
    public String toString() {
        return "BranchPoint(line=" + line + ", column=" + column + ")";
    }
}
