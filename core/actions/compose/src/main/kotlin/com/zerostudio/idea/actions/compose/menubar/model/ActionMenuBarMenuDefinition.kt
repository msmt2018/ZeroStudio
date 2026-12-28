package com.zerostudio.idea.actions.compose.menubar.model

import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition

/**
 * Stable identity for one independently contributed top-level menu.
 *
 * IDs are global within one [com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistry].
 */
@JvmInline
value class ActionMenuBarMenuId(val value: String) {
    init {
        require(value.isNotBlank()) { "Menu ID cannot be blank" }
    }

    override fun toString(): String = value
}

/**
 * Immutable top-level menu contribution.
 *
 * The menu's children are represented by the existing ActionTreeDefinition. Consequently action
 * identity, visibility, enablement, selection state and dispatch remain owned by Actions Core.
 * This definition intentionally contains no Composable, callback, runtime, Activity or lifecycle
 * reference.
 */
class ActionMenuBarMenuDefinition(
    val id: ActionMenuBarMenuId,
    val title: String,
    val tree: ActionTreeDefinition,
    val order: Int = 0,
    val accessibilityLabel: String = title,
) {
    init {
        require(title.isNotBlank()) { "Menu title cannot be blank" }
        require(accessibilityLabel.isNotBlank()) { "Accessibility label cannot be blank" }
    }

    override fun equals(other: Any?): Boolean =
        other is ActionMenuBarMenuDefinition &&
            id == other.id &&
            title == other.title &&
            tree == other.tree &&
            order == other.order &&
            accessibilityLabel == other.accessibilityLabel

    override fun hashCode(): Int =
        listOf(id, title, tree, order, accessibilityLabel).hashCode()

    override fun toString(): String =
        "ActionMenuBarMenuDefinition(id=$id, title=$title, tree=${tree.id}, order=$order)"
}
