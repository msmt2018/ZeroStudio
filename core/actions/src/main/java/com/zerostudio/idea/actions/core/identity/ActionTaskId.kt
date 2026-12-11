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

import java.util.UUID

/**
 * Identifies one execution attempt independently of its action and owner.
 *
 * A task ID is an opaque correlation key. It is not an ordering token, a security
 * credential, or a substitute for an action ID. Generated IDs use random UUIDs;
 * [of] also permits validated IDs supplied by durable task stores or tracing systems.
 */
@JvmInline
value class ActionTaskId private constructor(val value: String) : Comparable<ActionTaskId> {
    init {
        require(isValidActionIdentifier(value)) { "Invalid ActionTaskId: '$value'" }
    }

    override fun compareTo(other: ActionTaskId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        /** Creates a task ID from an already persisted or externally assigned identifier. */
        fun of(value: String): ActionTaskId = ActionTaskId(value)

        /** Returns null for malformed identifiers without throwing. */
        fun parse(value: String): ActionTaskId? =
            value.takeIf(::isValidActionIdentifier)?.let(::ActionTaskId)

        /**
         * Generates a collision-resistant identifier for a new execution attempt.
         *
         * UUID generation is deliberately independent of wall-clock time and does not
         * expose task ordering or rely on process-local counters.
         */
        fun generate(): ActionTaskId = ActionTaskId(UUID.randomUUID().toString())
    }
}
