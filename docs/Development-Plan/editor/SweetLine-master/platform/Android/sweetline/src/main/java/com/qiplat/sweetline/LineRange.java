package com.qiplat.sweetline;

/**
 * Zero-based half-open line range {@code [startLine, startLine + lineCount)}.
 */
public final class LineRange {
    /** Zero-based index of the first line. */
    public final int startLine;
    /** Number of lines in the range. */
    public final int lineCount;

    /**
     * Construct a line range.
     *
     * @param startLine Zero-based starting line index.
     * @param lineCount Number of lines.
     */
    public LineRange(int startLine, int lineCount) {
        this.startLine = startLine;
        this.lineCount = lineCount;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof LineRange)) {
            return false;
        }
        LineRange other = (LineRange) obj;
        return startLine == other.startLine && lineCount == other.lineCount;
    }

    @Override
    public int hashCode() {
        return 31 * startLine + lineCount;
    }

    @Override
    public String toString() {
        return "LineRange(startLine=" + startLine + ", lineCount=" + lineCount + ")";
    }
}
