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

private const val MAX_ID_LENGTH = 256
private val ID_PATTERN = Regex("[A-Za-z0-9]+(?:[._:-][A-Za-z0-9]+)*")

/**
 * Validates the canonical syntax shared by action-system identifiers.
 *
 * Identifiers are case-sensitive, are never silently normalized, and may contain
 * ASCII letters, digits, dots, underscores, colons, and hyphens. Separators must
 * occur between non-empty alphanumeric segments.
 */
private fun requireValidIdentifier(value: String, kind: String) {
    require(value.length in 1..MAX_ID_LENGTH) {
        "$kind must contain between 1 and $MAX_ID_LENGTH characters"
    }
    require(ID_PATTERN.matches(value)) {
        "$kind contains invalid characters or empty identifier segments: '$value'"
    }
}

/** Stable, globally unique identity of an executable action. */
@JvmInline
value class ActionId private constructor(val value: String) : Comparable<ActionId> {
    init {
        requireValidIdentifier(value, "ActionId")
    }

    override fun compareTo(other: ActionId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        /** Creates an ID, rejecting malformed values instead of normalizing them. */
        fun of(value: String): ActionId = ActionId(value)

        /** Returns null when [value] is not a valid action identifier. */
        fun parse(value: String): ActionId? =
            value.takeIf { ID_PATTERN.matches(it) && it.length <= MAX_ID_LENGTH }?.let(::ActionId)
    }
}

/** Stable identity of an action group or tree branch. */
@JvmInline
value class ActionGroupId private constructor(val value: String) : Comparable<ActionGroupId> {
    init {
        requireValidIdentifier(value, "ActionGroupId")
    }

    override fun compareTo(other: ActionGroupId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        fun of(value: String): ActionGroupId = ActionGroupId(value)

        fun parse(value: String): ActionGroupId? =
            value.takeIf { ID_PATTERN.matches(it) && it.length <= MAX_ID_LENGTH }?.let(::ActionGroupId)
    }
}

/** Stable identity of the feature or extension that owns an action registration. */
@JvmInline
value class ActionProviderId private constructor(val value: String) : Comparable<ActionProviderId> {
    init {
        requireValidIdentifier(value, "ActionProviderId")
    }

    override fun compareTo(other: ActionProviderId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        fun of(value: String): ActionProviderId = ActionProviderId(value)

        fun parse(value: String): ActionProviderId? =
            value.takeIf { ID_PATTERN.matches(it) && it.length <= MAX_ID_LENGTH }?.let(::ActionProviderId)
    }
}

/** Stable identity of one action execution instance. */
@JvmInline
value class ActionTaskId private constructor(val value: String) : Comparable<ActionTaskId> {
    init {
        requireValidIdentifier(value, "ActionTaskId")
    }

    override fun compareTo(other: ActionTaskId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        fun of(value: String): ActionTaskId = ActionTaskId(value)

        fun parse(value: String): ActionTaskId? =
            value.takeIf { ID_PATTERN.matches(it) && it.length <= MAX_ID_LENGTH }?.let(::ActionTaskId)

        /** Generates a collision-resistant opaque task identifier. */
        fun generate(): ActionTaskId = ActionTaskId(UUID.randomUUID().toString())
    }
}

/** Identity of a project, editor-session, window, or other action execution context. */
@JvmInline
value class ActionContextId private constructor(val value: String) : Comparable<ActionContextId> {
    init {
        requireValidIdentifier(value, "ActionContextId")
    }

    override fun compareTo(other: ActionContextId): Int = value.compareTo(other.value)

    override fun toString(): String = value

    companion object {
        fun of(value: String): ActionContextId = ActionContextId(value)

        fun parse(value: String): ActionContextId? =
            value.takeIf { ID_PATTERN.matches(it) && it.length <= MAX_ID_LENGTH }?.let(::ActionContextId)

        /** Generates an opaque context identity for a newly created runtime scope. */
        fun generate(): ActionContextId = ActionContextId(UUID.randomUUID().toString())
    }
}
