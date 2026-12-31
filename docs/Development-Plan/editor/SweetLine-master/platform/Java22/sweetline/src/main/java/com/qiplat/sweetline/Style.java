package com.qiplat.sweetline;

/**
 * Static visual style definition (ARGB colors and font attribute flags).
 *
 * @param foreground foreground color in {@code 0xAARRGGBB} format (0 if unspecified)
 * @param background background color in {@code 0xAARRGGBB} format (0 if unspecified)
 * @param flags      bitmask of {@link #FLAG_BOLD}, {@link #FLAG_ITALIC}, and {@link #FLAG_STRIKETHROUGH}
 */
public record Style(int foreground, int background, int flags) {

    /** Bold font attribute bit. */
    public static final int FLAG_BOLD = 1;
    /** Italic font attribute bit. */
    public static final int FLAG_ITALIC = 2;
    /** Strikethrough font attribute bit. */
    public static final int FLAG_STRIKETHROUGH = 4;

    /** Empty style with unspecified colors and no font attributes. */
    public static final Style EMPTY = new Style(0, 0, 0);

    /** Returns {@code true} if the bold attribute is set. */
    public boolean isBold() {
        return (flags & FLAG_BOLD) != 0;
    }

    /** Returns {@code true} if the italic attribute is set. */
    public boolean isItalic() {
        return (flags & FLAG_ITALIC) != 0;
    }

    /** Returns {@code true} if the strikethrough attribute is set. */
    public boolean isStrikethrough() {
        return (flags & FLAG_STRIKETHROUGH) != 0;
    }
}
