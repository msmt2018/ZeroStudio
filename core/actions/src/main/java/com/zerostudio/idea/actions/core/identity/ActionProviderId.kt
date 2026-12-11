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

/**
 * Stable identity of the feature or extension provider that owns an action.
 *
 * Provider identity is independent from action and group identity. It is used
 * for ownership, bulk registration, diagnostics and deterministic teardown.
 */
@JvmInline
value class ActionProviderId private constructor(val value: String) {
    override fun toString(): String = value

    companion object {
        /**
         * Creates a provider identity after validating its canonical representation.
         *
         * @throws IllegalArgumentException when [value] is not a valid canonical ID.
         */
        @JvmStatic
        fun of(value: String): ActionProviderId {
            ActionIdentifierRules.validate("ActionProviderId", value)
            return ActionProviderId(value)
        }
    }
}
