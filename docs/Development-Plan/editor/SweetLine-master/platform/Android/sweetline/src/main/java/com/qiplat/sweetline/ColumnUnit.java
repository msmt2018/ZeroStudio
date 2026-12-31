package com.qiplat.sweetline;

/**
 * Column coordinate encoding used for tokens, brackets, and document edits.
 */
public enum ColumnUnit {
    /** UTF-8 byte offset within a line. */
    UTF8_BYTES(0),
    /** Unicode scalar value (code point) offset within a line. */
    UTF8_CODEPOINTS(1),
    /** UTF-16 code unit offset matching Java/Android {@link String} char indices. */
    UTF16_CODE_UNITS(2);

    /** Numeric value matching native {@code sweetline::ColumnUnit}. */
    public final int value;

    ColumnUnit(int value) {
        this.value = value;
    }

    /**
     * Resolve a {@link ColumnUnit} from its native integer code.
     *
     * @param value Native enum value.
     * @return Corresponding {@link ColumnUnit}, defaulting to {@link #UTF8_BYTES}.
     */
    public static ColumnUnit fromValue(int value) {
        switch (value) {
            case 1:
                return UTF8_CODEPOINTS;
            case 2:
                return UTF16_CODE_UNITS;
            case 0:
            default:
                return UTF8_BYTES;
        }
    }
}
