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
 * Non-negative, monotonically increasing revision within one versioning domain.
 *
 * A revision domain must be chosen by the owner (for example context, document,
 * project, or selection). Values from different domains are not comparable even
 * when their numeric values happen to match. Owners must increment a revision whenever
 * data represented by that domain changes.
 */
@JvmInline
value class ActionRevision private constructor(val value: Long) : Comparable<ActionRevision> {

    init {
        require(value >= 0L) { "ActionRevision must not be negative: $value" }
    }

    override fun compareTo(other: ActionRevision): Int = value.compareTo(other.value)

    /**
     * Returns the next revision.
     *
     * Fails explicitly at [Long.MAX_VALUE]; wrapping to a negative number would break
     * cache invalidation and stale-result detection.
     */
    fun next(): ActionRevision {
        check(value < Long.MAX_VALUE) { "ActionRevision overflow" }
        return ActionRevision(value + 1L)
    }

    fun isNewerThan(other: ActionRevision): Boolean = value > other.value

    fun isOlderThan(other: ActionRevision): Boolean = value < other.value

    override fun toString(): String = value.toString()

    companion object {
        val ZERO: ActionRevision = ActionRevision(0L)

        fun of(value: Long): ActionRevision = ActionRevision(value)
    }
}
