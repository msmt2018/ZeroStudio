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

import com.zerostudio.idea.actions.core.identity.ActionIdentifierRules
import java.util.Collections
import kotlin.reflect.KClass

/**
 * Typed identity and runtime type contract for one action parameter.
 *
 * Parameter IDs are stable schema keys. Recreating a key with the same ID and
 * type addresses the same value; reusing an ID with a different type is rejected.
 */
class ActionParameterKey<T : Any> private constructor(
    val id: String,
    val type: KClass<T>,
) {
    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ActionParameterKey<*> && id == other.id && type == other.type)

    override fun hashCode(): Int = 31 * id.hashCode() + type.hashCode()

    override fun toString(): String = "ActionParameterKey(id=$id, type=${type.qualifiedName})"

    companion object {
        /**
         * Creates a key using an explicit Kotlin runtime type.
         */
        @JvmStatic
        fun <T : Any> of(id: String, type: KClass<T>): ActionParameterKey<T> {
            ActionIdentifierRules.validate("ActionParameterKey", id)
            return ActionParameterKey(id, type)
        }

        /**
         * Creates a key whose value type is inferred from the call site.
         */
        inline fun <reified T : Any> of(id: String): ActionParameterKey<T> =
            of(id, T::class)
    }
}

/**
 * Immutable, typed parameter values supplied to an action invocation.
 *
 * Values must be immutable snapshots or otherwise safe for the lifetime of the
 * request. Android UI objects, mutable editor instances and lifecycle owners
 * must not be stored here. The builder is mutable and thread-confined; built
 * instances are immutable and safe to share between threads.
 */
class ActionParameters private constructor(
    private val entries: Map<String, Entry>,
) {
    private data class Entry(
        val key: ActionParameterKey<*>,
        val value: Any,
    )

    val size: Int
        get() = entries.size

    val isEmpty: Boolean
        get() = entries.isEmpty()

    /**
     * Returns the value for [key], or null when the key is absent.
     *
     * A same-ID/different-type lookup is a schema error and is not treated as
     * an absent value.
     */
    operator fun <T : Any> get(key: ActionParameterKey<T>): T? {
        val entry = entries[key.id] ?: return null
        require(entry.key.type == key.type) {
            "Parameter '${key.id}' was registered as ${entry.key.type.qualifiedName}, " +
                "but requested as ${key.type.qualifiedName}"
        }
        check(key.type.isInstance(entry.value)) {
            "Stored value for parameter '${key.id}' violates its declared runtime type"
        }
        @Suppress("UNCHECKED_CAST")
        return entry.value as T
    }

    /**
     * Returns the value for [key], throwing when it is absent or type-mismatched.
     */
    fun <T : Any> require(key: ActionParameterKey<T>): T =
        get(key) ?: throw NoSuchElementException("Required action parameter '${key.id}' is missing")

    operator fun contains(key: ActionParameterKey<*>): Boolean {
        val entry = entries[key.id] ?: return false
        require(entry.key.type == key.type) {
            "Parameter '${key.id}' is registered with a different value type"
        }
        return true
    }

    /**
     * Returns the immutable set of keys present in this parameter collection.
     */
    val keys: Set<ActionParameterKey<*>>
        get() = Collections.unmodifiableSet(entries.values.mapTo(LinkedHashSet()) { it.key })

    override fun toString(): String =
        "ActionParameters(keys=${entries.keys.joinToString()})"

    class Builder internal constructor() {
        private val entries = LinkedHashMap<String, Entry>()
        private var built = false

        /**
         * Adds or replaces a value for [key].
         *
         * Replacing a value is permitted only when the key ID and runtime type
         * are identical. A builder cannot be modified after [build].
         */
        fun <T : Any> put(key: ActionParameterKey<T>, value: T): Builder {
            check(!built) { "ActionParameters.Builder has already been built" }
            require(key.type.isInstance(value)) {
                "Value for parameter '${key.id}' is not an instance of ${key.type.qualifiedName}"
            }
            val existing = entries[key.id]
            require(existing == null || existing.key.type == key.type) {
                "Parameter ID '${key.id}' cannot be reused with a different value type"
            }
            entries[key.id] = Entry(key, value)
            return this
        }

        /**
         * Removes [key] if present. A same-ID/different-type key is rejected.
         */
        fun remove(key: ActionParameterKey<*>): Builder {
            check(!built) { "ActionParameters.Builder has already been built" }
            val existing = entries[key.id] ?: return this
            require(existing.key.type == key.type) {
                "Parameter ID '${key.id}' is registered with a different value type"
            }
            entries.remove(key.id)
            return this
        }

        /**
         * Creates an immutable snapshot and permanently closes this builder.
         */
        fun build(): ActionParameters {
            check(!built) { "ActionParameters.Builder has already been built" }
            built = true
            if (entries.isEmpty()) return EMPTY
            return ActionParameters(Collections.unmodifiableMap(LinkedHashMap(entries)))
        }
    }

    companion object {
        @JvmField
        val EMPTY: ActionParameters = ActionParameters(emptyMap())

        @JvmStatic
        fun builder(): Builder = Builder()
    }
}
