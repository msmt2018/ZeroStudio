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
package com.zerostudio.idea.actions.core.identity

import java.util.UUID

/**
 * Identifies one concrete invocation of an action.
 *
 * A task ID is an opaque UUID rather than an action-derived value: repeated and
 * concurrent invocations of the same [ActionId] must never share task identity.
 * The value is safe to retain in diagnostics and task snapshots, but it does not
 * imply that the associated task is persisted or recoverable after process death.
 */
@JvmInline
value class ActionTaskId private constructor(val value: UUID) {
    override fun toString(): String = value.toString()

    companion object {
        /**
         * Allocates a collision-resistant identifier for a new action invocation.
         */
        @JvmStatic
        fun newId(): ActionTaskId = ActionTaskId(UUID.randomUUID())

        /**
         * Parses the canonical lowercase UUID representation.
         *
         * @throws IllegalArgumentException if [value] is not a canonical UUID.
         */
        @JvmStatic
        fun parse(value: String): ActionTaskId {
            require(CANONICAL_UUID.matches(value)) {
                "ActionTaskId must be a canonical lowercase UUID: '$value'"
            }
            val parsed = try {
                UUID.fromString(value)
            } catch (exception: IllegalArgumentException) {
                throw IllegalArgumentException(
                    "ActionTaskId must be a canonical lowercase UUID: '$value'",
                    exception,
                )
            }
            require(parsed.toString() == value) {
                "ActionTaskId must be a canonical lowercase UUID: '$value'"
            }
            return ActionTaskId(parsed)
        }

        private val CANONICAL_UUID =
            Regex("[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
    }
}
