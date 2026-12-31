package com.qiplat.sweetline;

import java.util.List;

/**
 * Static inline style palette associated with a compiled syntax.
 *
 * @param styles          inline styles indexed by style ID
 * @param hasInlineStyles {@code true} if the syntax was compiled with inline styles enabled
 */
public record StylePalette(List<Style> styles, boolean hasInlineStyles) {

    public StylePalette {
        styles = styles == null ? List.of() : List.copyOf(styles);
    }

    /**
     * Looks up the inline {@link Style} for {@code styleId}, or returns {@link Style#EMPTY} if unavailable.
     */
    public Style style(int styleId) {
        if (hasInlineStyles && styleId >= 0 && styleId < styles.size()) {
            return styles.get(styleId);
        }
        return Style.EMPTY;
    }
}
