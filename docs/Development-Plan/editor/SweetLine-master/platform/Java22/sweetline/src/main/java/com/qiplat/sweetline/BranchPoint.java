package com.qiplat.sweetline;

/**
 * Branch keyword anchor (such as {@code else}, {@code elif}, or {@code case}) attached to an indent guide.
 *
 * @param line   zero-based line index of the branch keyword
 * @param column zero-based column offset of the branch keyword
 */
public record BranchPoint(int line, int column) {
}
