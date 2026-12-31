package com.qiplat.sweetline;

import java.util.Objects;

/**
 * Half-open text range defined by inclusive {@code start} and exclusive {@code end} positions.
 *
 * @param start inclusive start position
 * @param end   exclusive end position
 */
public record Range(Position start, Position end) {

    public Range {
        Objects.requireNonNull(start, "start must not be null");
        Objects.requireNonNull(end, "end must not be null");
    }

    /**
     * Convenience constructor creating a range from explicit line and column coordinates.
     */
    public Range(int startLine, int startColumn, int endLine, int endColumn) {
        this(new Position(startLine, startColumn), new Position(endLine, endColumn));
    }

    /**
     * Returns {@code true} if {@code pos} lies within {@code [start, end]}.
     */
    public boolean contains(Position pos) {
        Objects.requireNonNull(pos, "pos must not be null");
        return pos.compareTo(start) >= 0 && pos.compareTo(end) <= 0;
    }
}
