package com.qiplat.sweetline;

/**
 * Column coordinate encoding used for tokens, brackets, and document edits.
 */
public enum ColumnUnit {
    /** UTF-8 byte offsets within a line. */
    UTF8_BYTES(0),
    /** Unicode code point offsets within a line. */
    UTF8_CODEPOINTS(1),
    /** UTF-16 code unit offsets within a line (matches Java {@link String} indices). */
    UTF16_CODE_UNITS(2);

    private final int value;

    ColumnUnit(int value) {
        this.value = value;
    }

    /**
     * Returns the native C enum value for this column unit.
     */
    public int value() {
        return value;
    }

    /**
     * Converts a native C enum value to a {@link ColumnUnit}.
     */
    public static ColumnUnit fromValue(int value) {
        return switch (value) {
            case 1 -> UTF8_CODEPOINTS;
            case 2 -> UTF16_CODE_UNITS;
            default -> UTF8_BYTES;
        };
    }
}
