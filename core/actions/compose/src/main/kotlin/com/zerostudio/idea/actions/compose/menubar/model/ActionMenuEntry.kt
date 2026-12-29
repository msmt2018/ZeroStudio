package com.zerostudio.idea.actions.compose.menubar.model

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Immutable description of one menu row.
 *
 * Action execution is delegated to the host callback. Presentation-only entries do not
 * participate in Action Runtime dispatch.
 */
@Immutable
sealed interface ActionMenuEntry {
    val id: String
    val enabled: Boolean
    val visible: Boolean
}

@Immutable
data class ActionMenuActionEntry(
    override val id: String,
    val node: ResolvedActionTreeNode.Action,
    val onInvoke: (ResolvedActionTreeNode.Action) -> Unit,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank()) }
}

@Immutable
data class ActionMenuCheckboxEntry(
    override val id: String,
    val label: String,
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank() && label.isNotBlank()) }
}

@Immutable
data class ActionMenuRadioEntry(
    override val id: String,
    val label: String,
    val selected: Boolean,
    val onSelect: () -> Unit,
    val groupId: String,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init {
        require(id.isNotBlank() && label.isNotBlank() && groupId.isNotBlank())
    }
}

@Immutable
data class ActionMenuSwitchEntry(
    override val id: String,
    val label: String,
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank() && label.isNotBlank()) }
}

@Immutable
data class ActionMenuTextEntry(
    override val id: String,
    val text: String,
    val supportingText: String? = null,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank()) }
}

@Immutable
data class ActionMenuTextFieldEntry(
    override val id: String,
    val label: String,
    val value: String,
    val onValueChange: (String) -> Unit,
    val placeholder: String? = null,
    val singleLine: Boolean = true,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank() && label.isNotBlank()) }
}

@Immutable
data class ActionMenuStatusEntry(
    override val id: String,
    val text: String,
    val supportingText: String? = null,
    val busy: Boolean = false,
    override val enabled: Boolean = false,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank()) }
}

@Immutable
data class ActionMenuSeparatorEntry(
    override val id: String,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    override val enabled: Boolean = false
    init { require(id.isNotBlank()) }
}

@Immutable
data class ActionMenuCustomEntry(
    override val id: String,
    val content: @Composable ColumnScope.(Modifier) -> Unit,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init { require(id.isNotBlank()) }
}

@Immutable
data class ActionMenuSubmenuEntry(
    override val id: String,
    val label: String,
    val children: List<ActionMenuEntry>,
    override val enabled: Boolean = true,
    override val visible: Boolean = true,
) : ActionMenuEntry {
    init {
        require(id.isNotBlank() && label.isNotBlank())
        require(children.map(ActionMenuEntry::id).distinct().size == children.size) {
            "Submenu entry IDs must be unique within the submenu"
        }
    }
}
