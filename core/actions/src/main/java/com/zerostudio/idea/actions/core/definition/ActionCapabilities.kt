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
package com.zerostudio.idea.actions.core.definition

import java.util.Collections
import java.util.EnumSet

/**
 * Declarative capabilities an action supports independently of its current state.
 *
 * Capabilities describe supported interaction modes, not whether an action is
 * currently enabled or visible. Runtime availability belongs to [ActionState].
 */
enum class ActionCapability {
    /** The handler can operate on more than one selected item. */
    MULTI_SELECTION,

    /** The handler provides a defined batch operation. */
    BATCH_EXECUTION,

    /** The action can be invoked through a registered keyboard shortcut. */
    KEYBOARD_SHORTCUT,

    /** The action is eligible for the recently-used action index. */
    RECENTLY_USED,

    /** The action can be surfaced in the command palette. */
    COMMAND_PALETTE,
}

/**
 * Immutable set of capabilities declared by one action definition.
 *
 * Instances defensively copy their input and expose an unmodifiable set. The
 * empty instance is shared to avoid allocations for the common no-capability case.
 */
class ActionCapabilities private constructor(
    private val values: Set<ActionCapability>,
) {
    val isEmpty: Boolean
        get() = values.isEmpty()

    val size: Int
        get() = values.size

    val all: Set<ActionCapability>
        get() = values

    operator fun contains(capability: ActionCapability): Boolean =
        capability in values

    fun plus(capability: ActionCapability): ActionCapabilities =
        if (capability in values) this else from(values + capability)

    fun minus(capability: ActionCapability): ActionCapabilities =
        if (capability !in values) this else from(values - capability)

    override fun equals(other: Any?): Boolean =
        this === other || (other is ActionCapabilities && values == other.values)

    override fun hashCode(): Int = values.hashCode()

    override fun toString(): String = values.joinToString(
        prefix = "ActionCapabilities(",
        postfix = ")",
        separator = ",",
    )

    companion object {
        @JvmField
        val NONE: ActionCapabilities = ActionCapabilities(emptySet())

        /**
         * Creates a capability set from the supplied values.
         */
        @JvmStatic
        fun of(vararg capabilities: ActionCapability): ActionCapabilities =
            from(capabilities.asList())

        /**
         * Creates a capability set with a defensive copy of [capabilities].
         */
        @JvmStatic
        fun from(capabilities: Iterable<ActionCapability>): ActionCapabilities {
            val copy = EnumSet.noneOf(ActionCapability::class.java)
            capabilities.forEach { capability -> copy.add(capability) }
            if (copy.isEmpty()) return NONE
            return ActionCapabilities(Collections.unmodifiableSet(copy))
        }
    }
}
