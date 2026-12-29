package com.zerostudio.idea.actions.compose.menubar.model

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.input.pointer.PointerEvent

@JvmInline
value class ActionMenuBarMenuId(val value: String) {
    init {
        require(value.isNotBlank()) { "Menu ID cannot be blank" }
    }

    override fun toString(): String = value
}

/**
 * A feature-owned menu contribution. The menu bar owns visibility and presentation;
 * the feature owns the body slot and delegates business execution to Action Runtime/Host.
 */
@Immutable
class ActionMenuBarMenuDefinition(
    val id: ActionMenuBarMenuId,
    val label: String,
    val order: Int = 0,
    val enabled: Boolean = true,
    val accessibilityLabel: String = label,
    val onClick: (() -> Unit)? = null,
    val onLongClick: (() -> Unit)? = null,
    val onDoubleClick: (() -> Unit)? = null,
    val onPointerEvent: ((PointerEvent) -> Unit)? = null,
    val onHover: (() -> Unit)? = null,
    val content: @Composable ColumnScope.() -> Unit,
) {
    init {
        require(label.isNotBlank()) { "Menu label cannot be blank" }
        require(accessibilityLabel.isNotBlank()) { "Accessibility label cannot be blank" }
    }

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is ActionMenuBarMenuDefinition &&
                id == other.id &&
                label == other.label &&
                order == other.order &&
                enabled == other.enabled &&
                accessibilityLabel == other.accessibilityLabel
            )

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + order
        result = 31 * result + enabled.hashCode()
        result = 31 * result + accessibilityLabel.hashCode()
        return result
    }
}
