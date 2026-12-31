package com.qiplat.sweetline;

/**
 * Matched bracket pair coordinates returned by {@link Analyzer#findMatchingBracket} and
 * {@link DocumentAnalyzer#findMatchingBracket}.
 */
public final class BracketMatch {
    /** Zero-based line of the queried bracket. */
    public final int selfLine;
    /** Zero-based starting column of the queried bracket. */
    public final int selfColumn;
    /** Length of the queried bracket in the requested {@link ColumnUnit}. */
    public final int selfLength;
    /** Zero-based line of the matching partner bracket. */
    public final int partnerLine;
    /** Zero-based starting column of the matching partner bracket. */
    public final int partnerColumn;
    /** Length of the matching partner bracket in the requested {@link ColumnUnit}. */
    public final int partnerLength;

    /**
     * Construct a bracket match result.
     *
     * @param selfLine Line of the queried bracket.
     * @param selfColumn Starting column of the queried bracket.
     * @param selfLength Length of the queried bracket.
     * @param partnerLine Line of the matching partner bracket.
     * @param partnerColumn Starting column of the matching partner bracket.
     * @param partnerLength Length of the matching partner bracket.
     */
    public BracketMatch(int selfLine, int selfColumn, int selfLength,
                        int partnerLine, int partnerColumn, int partnerLength) {
        this.selfLine = selfLine;
        this.selfColumn = selfColumn;
        this.selfLength = selfLength;
        this.partnerLine = partnerLine;
        this.partnerColumn = partnerColumn;
        this.partnerLength = partnerLength;
    }

    /**
     * @return Position {@link Range} covering the queried bracket.
     */
    public Range selfRange() {
        return new Range(selfLine, selfColumn, selfLine, selfColumn + selfLength);
    }

    /**
     * @return Position {@link Range} covering the matching partner bracket.
     */
    public Range partnerRange() {
        return new Range(partnerLine, partnerColumn, partnerLine, partnerColumn + partnerLength);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BracketMatch)) {
            return false;
        }
        BracketMatch other = (BracketMatch) obj;
        return selfLine == other.selfLine && selfColumn == other.selfColumn && selfLength == other.selfLength
                && partnerLine == other.partnerLine && partnerColumn == other.partnerColumn
                && partnerLength == other.partnerLength;
    }

    @Override
    public int hashCode() {
        int result = selfLine;
        result = 31 * result + selfColumn;
        result = 31 * result + selfLength;
        result = 31 * result + partnerLine;
        result = 31 * result + partnerColumn;
        result = 31 * result + partnerLength;
        return result;
    }

    @Override
    public String toString() {
        return "BracketMatch(self=" + selfLine + ":" + selfColumn + "+" + selfLength
                + ", partner=" + partnerLine + ":" + partnerColumn + "+" + partnerLength + ")";
    }
}
