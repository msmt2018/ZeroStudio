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

private const val MAX_ID_LENGTH = 256
private val ID_PATTERN = Regex("[A-Za-z0-9]+(?:[._:-][A-Za-z0-9]+)*")

internal fun isValidActionIdentifier(value: String): Boolean =
    value.length in 1..MAX_ID_LENGTH && ID_PATTERN.matches(value)

/**
 * Stable, globally unique identity of an executable action.
 *
 * IDs are case-sensitive and are never silently trimmed, normalized, or derived from
 * hash codes. The grammar permits ASCII alphanumeric segments separated by '.', '_',
 * ':', or '-'. Empty segments, whitespace, control characters, and unbounded values
 * are rejected at the boundary where an ID is created.
 */
@JvmInline
value class ActionId private constructor(val value: String) : Comparable<ActionId> {
    init {
        require(isValidActionIdentifier(value)) { "Invalid ActionId: '$value'" }
    }

    override fun compareTo(other: ActionId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        /** Creates an ID or throws [IllegalArgumentException] for malformed input. */
        fun of(value: String): ActionId = ActionId(value)

        /** Parses an ID without throwing; malformed values return null. */
        fun parse(value: String): ActionId? =
            value.takeIf(::isValidActionIdentifier)?.let(::ActionId)

    }
}
