package com.qiplat.sweetline;

import java.util.Objects;

/**
 * Per-line scope nesting and indentation metadata from indent guide analysis.
 *
 * @param nestingLevel active scope nesting depth
 * @param scopeState   scope transition state of this line
 * @param scopeColumn  column where the scope start/end marker occurs (0 for content lines)
 * @param indentLevel  leading visual indentation level
 */
public record LineScopeState(int nestingLevel, ScopeState scopeState, int scopeColumn, int indentLevel) {

    public LineScopeState {
        Objects.requireNonNull(scopeState, "scopeState must not be null");
    }
}
