package com.qiplat.sweetline;

/**
 * External line provider implemented by host editors for zero-copy incremental analysis.
 * <p>
 * Implementations provide line counts and line text on demand without maintaining a duplicate
 * document buffer inside SweetLine.
 */
public interface LineSource {

    /**
     * Returns the current total number of lines in the host document.
     */
    int lineCount();

    /**
     * Returns the text of the zero-based {@code line} excluding line endings ({@code \r} and {@code \n}),
     * or {@code null} if {@code line} is out of range.
     *
     * @param line zero-based line index
     * @return line text without trailing line endings, or {@code null} when out of range
     */
    String readLine(int line);
}
