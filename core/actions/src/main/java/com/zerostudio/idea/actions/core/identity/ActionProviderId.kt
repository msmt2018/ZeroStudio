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

package com.zerostudio.idea.actions.core.identity

/** Stable identity of the feature or extension that owns an action registration. */
@JvmInline
value class ActionProviderId private constructor(val value: String) : Comparable<ActionProviderId> {
    init {
        require(isValidActionIdentifier(value)) { "Invalid ActionProviderId: '$value'" }
    }

    override fun compareTo(other: ActionProviderId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        fun of(value: String): ActionProviderId = ActionProviderId(value)

        fun parse(value: String): ActionProviderId? =
            value.takeIf(::isValidActionIdentifier)?.let(::ActionProviderId)
    }
}
