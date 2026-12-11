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

import com.zerostudio.idea.actions.core.identity.ActionIdentifierRules

/**
 * Stable identity of an execution context such as a project, editor session,
 * window, or another independently scoped host.
 *
 * The identifier is deliberately opaque to the Action Core. Context kind and
 * hierarchy belong to the context snapshot, not to parsing conventions in this
 * value type. Callers must use the same ID for the lifetime of one logical
 * context and allocate a different ID for a distinct concurrent context.
 */
@JvmInline
value class ActionContextId private constructor(val value: String) {
    override fun toString(): String = value

    companion object {
        /**
         * Creates a canonical context identity.
         *
         * @throws IllegalArgumentException when [value] is not a valid canonical ID.
         */
        @JvmStatic
        fun of(value: String): ActionContextId {
            ActionIdentifierRules.validate("ActionContextId", value)
            return ActionContextId(value)
        }
    }
}
