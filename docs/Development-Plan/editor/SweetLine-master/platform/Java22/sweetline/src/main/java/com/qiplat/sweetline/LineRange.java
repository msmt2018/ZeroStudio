package com.qiplat.sweetline;

/**
 * Zero-based line slice descriptor {@code [startLine, startLine + lineCount)}.
 *
 * @param startLine zero-based index of the first line
 * @param lineCount number of lines in the range
 */
public record LineRange(int startLine, int lineCount) {
}
