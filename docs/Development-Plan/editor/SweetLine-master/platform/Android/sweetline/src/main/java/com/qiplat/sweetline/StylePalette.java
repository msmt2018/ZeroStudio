package com.qiplat.sweetline;

import java.util.Collections;
import java.util.List;

/**
 * Static style table attached to a compiled syntax, mapping numeric {@link Token#styleId} values
 * to style names and optional inline {@link Style} definitions.
 */
public final class StylePalette {
    /** Registered style names indexed by style ID (index 0 is always {@code "default"}). */
    public final List<String> names;
    /** Inline style definitions indexed by style ID when {@link #hasInlineStyles} is {@code true}. */
    public final List<Style> styles;
    /** Whether the syntax was compiled with inline styles enabled. */
    public final boolean hasInlineStyles;

    /**
     * Construct an immutable style palette.
     *
     * @param names Style names indexed by style ID.
     * @param styles Inline style definitions indexed by style ID.
     * @param hasInlineStyles Whether inline styles are populated.
     */
    public StylePalette(List<String> names, List<Style> styles, boolean hasInlineStyles) {
        this.names = names != null ? Collections.unmodifiableList(names) : Collections.<String>emptyList();
        this.styles = styles != null ? Collections.unmodifiableList(styles) : Collections.<Style>emptyList();
        this.hasInlineStyles = hasInlineStyles;
    }

    /**
     * Look up the style name for a given style ID.
     *
     * @param styleId Style identifier emitted in {@link Token#styleId}.
     * @return Style name, or {@code "default"} if out of range.
     */
    public String styleName(int styleId) {
        if (styleId >= 0 && styleId < names.size()) {
            return names.get(styleId);
        }
        return "default";
    }

    /**
     * Look up the inline {@link Style} for a given style ID.
     *
     * @param styleId Style identifier emitted in {@link Token#styleId}.
     * @return Inline {@link Style}, or {@link Style#EMPTY} if unavailable or out of range.
     */
    public Style style(int styleId) {
        if (hasInlineStyles && styleId >= 0 && styleId < styles.size()) {
            return styles.get(styleId);
        }
        return Style.EMPTY;
    }

    /**
     * @return Number of entries in this palette.
     */
    public int size() {
        return hasInlineStyles ? styles.size() : names.size();
    }
}
