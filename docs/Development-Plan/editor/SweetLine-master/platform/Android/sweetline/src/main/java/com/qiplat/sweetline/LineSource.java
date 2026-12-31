package com.qiplat.sweetline;

/**
 * External line provider interface implemented by host editors (such as PieceTree or Rope buffers)
 * for incremental {@link Analyzer} instances without duplicating document storage.
 */
public interface LineSource {
    /**
     * Return the total number of lines currently in the document.
     *
     * @return Total line count.
     */
    int lineCount();

    /**
     * Read the content of a single line, excluding trailing line endings ({@code \r}, {@code \n}).
     *
     * @param line Zero-based line index.
     * @return Line text without trailing newline characters, or {@code null} if {@code line} is out of range.
     */
    String readLine(int line);
}
