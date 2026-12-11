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

/** Stable identity of an action group or a node group in an action tree. */
@JvmInline
value class ActionGroupId private constructor(val value: String) : Comparable<ActionGroupId> {
    init {
        require(isValidActionIdentifier(value)) { "Invalid ActionGroupId: '$value'" }
    }

    override fun compareTo(other: ActionGroupId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        fun of(value: String): ActionGroupId = ActionGroupId(value)

        fun parse(value: String): ActionGroupId? =
            value.takeIf(::isValidActionIdentifier)?.let(::ActionGroupId)
    }
}
