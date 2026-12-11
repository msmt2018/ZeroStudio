/*
 * Copyright (C) 2026 ZeroStudio
 *
 * This file is part of ZeroStudio.
 *
 * ZeroStudio is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, version 3 only.
 *
 * ZeroStudio is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with ZeroStudio. If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.actions.core.context

/**
 * Monotonic revision for one independently versioned action-context domain.
 *
 * Use separate instances for context, project, document, selection, or capability
 * revisions. A revision is meaningful only within its domain; values from different
 * domains must not be compared to each other.
 */
@JvmInline
value class ActionRevision private constructor(val value: Long) : Comparable<ActionRevision> {
    init {
        require(value >= 0L) { "ActionRevision cannot be negative" }
    }

    override fun compareTo(other: ActionRevision): Int = value.compareTo(other.value)

    /** Returns the next revision and fails rather than silently overflowing. */
    fun next(): ActionRevision {
        check(value < Long.MAX_VALUE) { "ActionRevision overflow" }
        return ActionRevision(value + 1L)
    }

    fun isNewerThan(other: ActionRevision): Boolean = value > other.value

    override fun toString(): String = value.toString()

    companion object {
        val ZERO: ActionRevision = ActionRevision(0L)

        fun of(value: Long): ActionRevision = ActionRevision(value)
    }
}
