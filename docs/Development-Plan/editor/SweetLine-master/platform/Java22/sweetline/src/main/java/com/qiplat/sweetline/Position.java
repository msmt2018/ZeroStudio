package com.qiplat.sweetline;

/**
 * Zero-based (line, column) position within a document.
 *
 * @param line   zero-based line index
 * @param column zero-based column offset in the active {@link ColumnUnit}
 */
public record Position(int line, int column) implements Comparable<Position> {

    @Override
    public int compareTo(Position other) {
        int lineCmp = Integer.compare(this.line, other.line);
        return lineCmp != 0 ? lineCmp : Integer.compare(this.column, other.column);
    }
}
