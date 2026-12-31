package com.qiplat.sweetline;

/**
 * Text range defined by start and end {@link Position} coordinates.
 */
public final class Range {
    /** Inclusive start position. */
    public final Position start;
    /** End position (exclusive for half-open ranges such as patches and tokens). */
    public final Position end;

    /**
     * Construct a range from start and end positions.
     *
     * @param start Start position.
     * @param end End position.
     */
    public Range(Position start, Position end) {
        this.start = start;
        this.end = end;
    }

    /**
     * Construct a range from raw zero-based coordinates.
     *
     * @param startLine Inclusive start line.
     * @param startColumn Inclusive start column.
     * @param endLine End line.
     * @param endColumn Exclusive end column.
     */
    public Range(int startLine, int startColumn, int endLine, int endColumn) {
        this(new Position(startLine, startColumn), new Position(endLine, endColumn));
    }

    /**
     * Check whether a position falls within {@code [start, end]}.
     *
     * @param pos Position to test.
     * @return {@code true} if {@code pos} is between {@code start} and {@code end} inclusive.
     */
    public boolean contains(Position pos) {
        return pos != null && pos.compareTo(start) >= 0 && pos.compareTo(end) <= 0;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Range)) {
            return false;
        }
        Range other = (Range) obj;
        return start.equals(other.start) && end.equals(other.end);
    }

    @Override
    public int hashCode() {
        return 31 * start.hashCode() + end.hashCode();
    }

    @Override
    public String toString() {
        return "Range(start=" + start + ", end=" + end + ")";
    }
}
