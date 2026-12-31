package com.qiplat.sweetline;

/**
 * Lightweight line-topology edit descriptor notified to {@link Analyzer#applyEdit} after the host
 * updates its text buffer.
 */
public final class LineEdit {
    /** Inclusive zero-based index of the first affected line. */
    public final int startLine;
    /** Inclusive zero-based index of the last affected line before the edit. */
    public final int oldEndLine;
    /** Inclusive zero-based index of the last affected line after the edit. */
    public final int newEndLine;

    /**
     * Construct a line edit descriptor.
     *
     * @param startLine Inclusive zero-based first affected line.
     * @param oldEndLine Inclusive zero-based last affected line before the edit.
     * @param newEndLine Inclusive zero-based last affected line after the edit.
     */
    public LineEdit(int startLine, int oldEndLine, int newEndLine) {
        this.startLine = startLine;
        this.oldEndLine = oldEndLine;
        this.newEndLine = newEndLine;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof LineEdit)) {
            return false;
        }
        LineEdit other = (LineEdit) obj;
        return startLine == other.startLine
                && oldEndLine == other.oldEndLine
                && newEndLine == other.newEndLine;
    }

    @Override
    public int hashCode() {
        int result = startLine;
        result = 31 * result + oldEndLine;
        result = 31 * result + newEndLine;
        return result;
    }

    @Override
    public String toString() {
        return "LineEdit(startLine=" + startLine + ", oldEndLine=" + oldEndLine + ", newEndLine=" + newEndLine + ")";
    }
}
