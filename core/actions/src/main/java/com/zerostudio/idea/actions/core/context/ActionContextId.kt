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

import com.zerostudio.idea.actions.core.identity.isValidActionIdentifier

import java.util.UUID

/**
 * Identifies an action evaluation/execution context.
 *
 * A context ID scopes computed action state and prevents state calculated for one
 * editor, project, window, or host instance from being reused for another. It is an
 * opaque identity, not a lifecycle owner and not a reference to an Android object.
 */
@JvmInline
value class ActionContextId private constructor(val value: String) : Comparable<ActionContextId> {
    init {
        require(isValidActionIdentifier(value)) { "Invalid ActionContextId: '$value'" }
    }

    override fun compareTo(other: ActionContextId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        /** Creates a context ID from a stable, validated identifier. */
        fun of(value: String): ActionContextId = ActionContextId(value)

        /** Parses a context ID without throwing. */
        fun parse(value: String): ActionContextId? =
            value.takeIf(::isValidActionIdentifier)?.let(::ActionContextId)

        /**
         * Creates a new opaque identity for a newly established context lifetime.
         * Recreate the ID when the logical context is replaced, not on each state update.
         */
        fun generate(): ActionContextId = ActionContextId(UUID.randomUUID().toString())
    }
}
