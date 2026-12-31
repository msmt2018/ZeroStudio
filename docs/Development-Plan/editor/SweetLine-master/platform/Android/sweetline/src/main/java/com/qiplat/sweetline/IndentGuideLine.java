package com.qiplat.sweetline;

import java.util.Collections;
import java.util.List;

/**
 * Vertical indent guide segment spanning a visible or full line range.
 */
public final class IndentGuideLine {
    /** Guide column offset in visual indentation columns. */
    public final int column;
    /** Inclusive starting line within the queried range. */
    public final int startLine;
    /** Inclusive ending line within the queried range. */
    public final int endLine;
    /** Nesting level of this guide (0 is outermost). */
    public final int nestingLevel;
    /** Matching ScopeRule ID, or {@code -1} for indentation-based fallback guides. */
    public final int scopeRuleId;
    /** Whether the scope opened before the queried start line. */
    public final boolean continuesBefore;
    /** Whether the scope remains open beyond the queried end line. */
    public final boolean continuesAfter;
    /** Visible branch points belonging to this scope. */
    public final List<BranchPoint> branches;

    /**
     * Construct a vertical indent guide segment.
     *
     * @param column Guide column offset.
     * @param startLine Inclusive starting line.
     * @param endLine Inclusive ending line.
     * @param nestingLevel Guide nesting level.
     * @param scopeRuleId Scope rule ID or {@code -1}.
     * @param continuesBefore True if scope opened before the slice.
     * @param continuesAfter True if scope continues past the slice.
     * @param branches Visible branch points attached to this guide.
     */
    public IndentGuideLine(int column, int startLine, int endLine, int nestingLevel, int scopeRuleId,
                           boolean continuesBefore, boolean continuesAfter, List<BranchPoint> branches) {
        this.column = column;
        this.startLine = startLine;
        this.endLine = endLine;
        this.nestingLevel = nestingLevel;
        this.scopeRuleId = scopeRuleId;
        this.continuesBefore = continuesBefore;
        this.continuesAfter = continuesAfter;
        this.branches = branches != null ? Collections.unmodifiableList(branches) : Collections.<BranchPoint>emptyList();
    }
}
