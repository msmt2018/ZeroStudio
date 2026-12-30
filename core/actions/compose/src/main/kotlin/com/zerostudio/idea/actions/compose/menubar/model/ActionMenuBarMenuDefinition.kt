package com.zerostudio.idea.actions.compose.menubar.model

import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition

@JvmInline
value class ActionMenuBarMenuId(val value: String) {
    init {
        require(value.isNotBlank()) { "Menu ID cannot be blank" }
    }

    override fun toString(): String = value
}

/**
 * Immutable feature contribution.
 *
 * [style] is a complete replacement profile. [styleOverride] is sparse and inherits every
 * unspecified token from the host profile (or from [style] when both are supplied).
 * Execution remains owned by Actions Core.
 */
data class ActionMenuBarMenuDefinition(
    val id: ActionMenuBarMenuId,
    val title: String,
    val tree: ActionTreeDefinition,
    val order: Int = 0,
    val accessibilityLabel: String? = null,
    val style: ActionMenuBarStyle? = null,
    val styleOverride: ActionMenuBarStyleOverride? = null,
) {
    init {
        require(title.isNotBlank()) { "Menu title cannot be blank" }
        require(accessibilityLabel == null || accessibilityLabel.isNotBlank()) {
            "Accessibility label cannot be blank"
        }
    }

    fun resolveStyle(hostStyle: ActionMenuBarStyle): ActionMenuBarStyle =
        styleOverride?.applyTo(style ?: hostStyle) ?: style ?: hostStyle
}
