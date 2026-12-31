package com.qiplat.sweetline;

/**
 * Zero-based (line, column) position within a document.
 */
public final class Position implements Comparable<Position> {
    /** Zero-based line index. */
    public final int line;
    /** Zero-based column offset within the line in the active {@link ColumnUnit}. */
    public final int column;

    /**
     * Construct a document position.
     *
     * @param line Zero-based line index.
     * @param column Zero-based column offset.
     */
    public Position(int line, int column) {
        this.line = line;
        this.column = column;
    }

    @Override
    public int compareTo(Position other) {
        if (this.line != other.line) {
            return Integer.compare(this.line, other.line);
        }
        return Integer.compare(this.column, other.column);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Position)) {
            return false;
        }
        Position other = (Position) obj;
        return line == other.line && column == other.column;
    }

    @Override
    public int hashCode() {
        return 31 * line + column;
    }

    @Override
    public String toString() {
        return "Position(line=" + line + ", column=" + column + ")";
    }
}
