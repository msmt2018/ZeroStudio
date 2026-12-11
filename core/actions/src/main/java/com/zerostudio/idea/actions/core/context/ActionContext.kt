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

import com.zerostudio.idea.actions.core.identity.ActionContextId
import java.net.URI
import kotlin.reflect.KClass

/**
 * Origin from which an action execution was requested.
 *
 * This is semantic input for policy and telemetry, not a UI implementation type.
 */
enum class ActionInvocationSource {
    TOOLBAR,
    OVERFLOW_MENU,
    DROPDOWN_MENU,
    CONTEXT_MENU,
    COMMAND_PALETTE,
    SHORTCUT,
    AUTOMATION,
    PROGRAMMATIC,
    UNKNOWN,
}

/**
 * Half-open range in the document's canonical offset coordinate system: [start, end).
 *
 * The editor adapter is responsible for converting native selection representations
 * into this stable value before creating an action context.
 */
data class ActionTextRange(val start: Int, val end: Int) {
    init {
        require(start >= 0) { "Selection start cannot be negative" }
        require(end >= start) { "Selection end must be greater than or equal to start" }
    }

    val length: Int
        get() = end - start

    val isEmpty: Boolean
        get() = start == end

    operator fun contains(offset: Int): Boolean = offset in start..end
}

/**
 * Immutable, UI-framework-independent snapshot of the state relevant to action evaluation.
 *
 * It contains stable identifiers and value data only. It must never retain Activity,
 * Fragment, View, Drawable, MenuItem, editor widget, Compose state, or other lifecycle-bound
 * objects. Native objects and services are supplied separately through [ActionContext].
 *
 * Revisions are domain-specific. Increment [revision] whenever any field that participates
 * in action evaluation changes; increment the narrower document/selection/project revisions
 * when their corresponding domains change.
 */
data class ActionContextSnapshot(
    val id: ActionContextId,
    val revision: ActionRevision,
    val applicationId: String,
    val projectId: String? = null,
    val editorSessionId: String? = null,
    val windowId: String? = null,
    val currentFile: URI? = null,
    val languageId: String? = null,
    val selection: ActionTextRange? = null,
    val cursorOffset: Int? = null,
    val projectRevision: ActionRevision? = null,
    val documentRevision: ActionRevision? = null,
    val selectionRevision: ActionRevision? = null,
    val source: ActionInvocationSource = ActionInvocationSource.UNKNOWN,
) {
    init {
        require(applicationId.isNotBlank()) { "applicationId must not be blank" }
        require(applicationId.none(Char::isISOControl)) { "applicationId contains control characters" }
        require(projectId == null || projectId.isNotBlank()) { "projectId must not be blank when present" }
        require(editorSessionId == null || editorSessionId.isNotBlank()) {
            "editorSessionId must not be blank when present"
        }
        require(windowId == null || windowId.isNotBlank()) { "windowId must not be blank when present" }
        require(languageId == null || languageId.isNotBlank()) { "languageId must not be blank when present" }
        require(currentFile == null || currentFile.isAbsolute) {
            "currentFile must be an absolute URI when present"
        }
        require(cursorOffset == null || cursorOffset >= 0) { "cursorOffset cannot be negative" }
    }
}

/**
 * Typed key for a host-provided service used by an action handler.
 *
 * Keys are compared by both name and runtime type. This prevents accidental reuse of
 * the same service name for incompatible contracts.
 */
class ActionServiceKey<T : Any> private constructor(
    val name: String,
    internal val type: KClass<T>,
) {
    init {
        require(name.isNotBlank()) { "Action service key name must not be blank" }
        require(name.none(Char::isISOControl)) { "Action service key name contains control characters" }
    }

    override fun equals(other: Any?): Boolean =
        other is ActionServiceKey<*> && name == other.name && type == other.type

    override fun hashCode(): Int = 31 * name.hashCode() + type.hashCode()

    override fun toString(): String = "ActionServiceKey(name=$name, type=${type.qualifiedName})"

    companion object {
        fun <T : Any> of(name: String, type: KClass<T>): ActionServiceKey<T> =
            ActionServiceKey(name, type)
    }
}

/**
 * Resolves application/project/editor-scoped service contracts for an action.
 *
 * Implementations must enforce their own scope and lifecycle rules. They must not return
 * Activity, Fragment, View, Compose objects, or other UI instances as long-lived services.
 */
fun interface ActionServiceResolver {
    fun <T : Any> resolve(key: ActionServiceKey<T>): T?
}

/**
 * Runtime action context: an immutable state snapshot plus explicitly scoped services.
 *
 * The resolver is intentionally not part of [ActionContextSnapshot], so snapshots remain
 * safe to cache, compare, and retain without retaining service instances.
 */
class ActionContext(
    val snapshot: ActionContextSnapshot,
    private val serviceResolver: ActionServiceResolver = EmptyActionServiceResolver,
) {
    fun <T : Any> service(key: ActionServiceKey<T>): T? {
        val resolved = serviceResolver.resolve(key) ?: return null
        require(key.type.isInstance(resolved)) {
            "Service resolver returned an incompatible instance for '${key.name}'"
        }
        @Suppress("UNCHECKED_CAST")
        return resolved as T
    }

    private object EmptyActionServiceResolver : ActionServiceResolver {
        override fun <T : Any> resolve(key: ActionServiceKey<T>): T? = null
    }
}
