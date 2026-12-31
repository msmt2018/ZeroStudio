package com.qiplat.sweetline;

/**
 * Static visual style definition (ARGB colors and font style flags) resolved from a {@link StylePalette}.
 */
public final class Style {
    /** Bold font flag bit in {@link #flags}. */
    public static final int STYLE_BOLD = 1;
    /** Italic font flag bit in {@link #flags}. */
    public static final int STYLE_ITALIC = 1 << 1;
    /** Strikethrough font flag bit in {@link #flags}. */
    public static final int STYLE_STRIKETHROUGH = 1 << 2;
    /** Empty style instance with unspecified colors and no font flags. */
    public static final Style EMPTY = new Style(0, 0, 0);

    /** Foreground color in {@code 0xAARRGGBB} format (0 means unspecified). */
    public final int foreground;
    /** Background color in {@code 0xAARRGGBB} format (0 means unspecified). */
    public final int background;
    /** Bitmask of {@link #STYLE_BOLD}, {@link #STYLE_ITALIC}, and {@link #STYLE_STRIKETHROUGH}. */
    public final int flags;

    /**
     * Construct a style definition.
     *
     * @param foreground Foreground ARGB color (0 if unspecified).
     * @param background Background ARGB color (0 if unspecified).
     * @param flags Bitmask of font style flags.
     */
    public Style(int foreground, int background, int flags) {
        this.foreground = foreground;
        this.background = background;
        this.flags = flags;
    }

    /**
     * @return {@code true} if the bold font flag is set.
     */
    public boolean isBold() {
        return (flags & STYLE_BOLD) != 0;
    }

    /**
     * @return {@code true} if the italic font flag is set.
     */
    public boolean isItalic() {
        return (flags & STYLE_ITALIC) != 0;
    }

    /**
     * @return {@code true} if the strikethrough font flag is set.
     */
    public boolean isStrikethrough() {
        return (flags & STYLE_STRIKETHROUGH) != 0;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Style)) {
            return false;
        }
        Style other = (Style) obj;
        return foreground == other.foreground && background == other.background && flags == other.flags;
    }

    @Override
    public int hashCode() {
        int result = foreground;
        result = 31 * result + background;
        result = 31 * result + flags;
        return result;
    }

    @Override
    public String toString() {
        return "Style(foreground=0x" + Integer.toHexString(foreground)
                + ", background=0x" + Integer.toHexString(background)
                + ", flags=" + flags + ")";
    }
}
