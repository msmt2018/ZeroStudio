/*
 * This file is part of ZeroStudio.
 *
 * ZeroStudio is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * ZeroStudio is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with ZeroStudio. If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.actions.core.context

/**
 * Monotonic revision of an immutable action-context snapshot.
 *
 * Revisions are scoped to their owning context stream; values from different
 * [ActionContextId] instances must not be compared as if they shared a clock.
 * Zero represents the initial snapshot. A revision never wraps on overflow.
 */
@JvmInline
value class ActionRevision private constructor(val value: Long) : Comparable<ActionRevision> {
    /**
     * Returns the immediately following revision.
     *
     * @throws IllegalStateException if the revision space is exhausted.
     */
    fun next(): ActionRevision {
        check(value < Long.MAX_VALUE) { "ActionRevision has reached Long.MAX_VALUE" }
        return ActionRevision(value + 1L)
    }

    override fun compareTo(other: ActionRevision): Int = value.compareTo(other.value)

    override fun toString(): String = value.toString()

    companion object {
        @JvmField
        val ZERO: ActionRevision = ActionRevision(0L)

        /**
         * Creates a revision from a non-negative sequence value.
         *
         * @throws IllegalArgumentException when [value] is negative.
         */
        @JvmStatic
        fun of(value: Long): ActionRevision {
            require(value >= 0L) { "ActionRevision must be non-negative: $value" }
            return if (value == 0L) ZERO else ActionRevision(value)
        }
    }
}
