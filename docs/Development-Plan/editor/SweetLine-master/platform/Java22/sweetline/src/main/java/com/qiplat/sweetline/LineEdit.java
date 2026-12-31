package com.qiplat.sweetline;

/**
 * Line-topology edit descriptor passed to {@link Analyzer#applyEdit} after host buffer mutation.
 *
 * @param startLine  inclusive zero-based first affected line
 * @param oldEndLine inclusive zero-based last affected line before the edit
 * @param newEndLine inclusive zero-based last affected line after the edit
 */
public record LineEdit(int startLine, int oldEndLine, int newEndLine) {
}
