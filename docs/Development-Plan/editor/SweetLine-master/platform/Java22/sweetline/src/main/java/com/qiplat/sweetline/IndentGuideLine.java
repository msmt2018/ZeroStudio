package com.qiplat.sweetline;

import java.util.List;

/**
 * Vertical indent guide segment spanning a visible or full line range.
 *
 * @param column          visual column of the guide line
 * @param startLine       inclusive starting line within the queried range
 * @param endLine         inclusive ending line within the queried range
 * @param nestingLevel    nesting level of this guide (0 = outermost)
 * @param scopeRuleId     matching scope rule ID, or -1 for pure-indentation fallback guides
 * @param continuesBefore {@code true} if the scope opened before the queried start line
 * @param continuesAfter  {@code true} if the scope remains open beyond the queried end line
 * @param branches        visible branch points belonging to this scope
 */
public record IndentGuideLine(int column, int startLine, int endLine, int nestingLevel, int scopeRuleId,
                              boolean continuesBefore, boolean continuesAfter, List<BranchPoint> branches) {

    public IndentGuideLine {
        branches = branches == null ? List.of() : List.copyOf(branches);
    }
}
