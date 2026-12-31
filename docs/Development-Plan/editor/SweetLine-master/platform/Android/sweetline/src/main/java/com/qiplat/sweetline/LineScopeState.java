package com.qiplat.sweetline;

/**
 * Per-line scope nesting and visual indentation metadata produced by indent guide analysis.
 */
public final class LineScopeState {
    /** Active scope nesting depth. */
    public final int nestingLevel;
    /** Scope transition state of this line. */
    public final ScopeState scopeState;
    /** Column where the scope start/end marker occurs (0 for {@link ScopeState#CONTENT} lines). */
    public final int scopeColumn;
    /** Leading visual indentation level (leading whitespace columns divided by tab size). */
    public final int indentLevel;

    /**
     * Construct a per-line scope state.
     *
     * @param nestingLevel Active scope nesting depth.
     * @param scopeState Scope transition state.
     * @param scopeColumn Column of the scope marker.
     * @param indentLevel Leading indentation level.
     */
    public LineScopeState(int nestingLevel, ScopeState scopeState, int scopeColumn, int indentLevel) {
        this.nestingLevel = nestingLevel;
        this.scopeState = scopeState != null ? scopeState : ScopeState.CONTENT;
        this.scopeColumn = scopeColumn;
        this.indentLevel = indentLevel;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof LineScopeState)) {
            return false;
        }
        LineScopeState other = (LineScopeState) obj;
        return nestingLevel == other.nestingLevel && scopeState == other.scopeState
                && scopeColumn == other.scopeColumn && indentLevel == other.indentLevel;
    }

    @Override
    public int hashCode() {
        int result = nestingLevel;
        result = 31 * result + scopeState.hashCode();
        result = 31 * result + scopeColumn;
        result = 31 * result + indentLevel;
        return result;
    }
}
