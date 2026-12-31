package com.qiplat.sweetline;

import android.text.style.CharacterStyle;

/**
 * Factory creating Android {@link CharacterStyle} spans for SweetLine tokens.
 */
public interface SpannableStyleFactory {
    /**
     * Create a character style for a token's numeric style ID.
     *
     * @param styleId Style identifier emitted in {@link Token#styleId}.
     * @return Character style span, or {@code null} to leave the token unstyled.
     */
    CharacterStyle createCharacterStyle(int styleId);

    /**
     * Create a character style from an inline {@link Style} resolved via {@link StylePalette}.
     *
     * @param style Inline style definition.
     * @return Character style span, or {@code null} to leave the token unstyled.
     */
    default CharacterStyle createCharacterStyle(Style style) {
        return null;
    }
}
