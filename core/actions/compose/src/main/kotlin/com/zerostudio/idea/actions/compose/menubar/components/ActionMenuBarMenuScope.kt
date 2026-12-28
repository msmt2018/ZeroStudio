package com.zerostudio.idea.actions.compose.menubar.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuActionEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuCheckboxEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuCustomEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuRadioEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSeparatorEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuStatusEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSubmenuEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSwitchEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuTextEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuTextFieldEntry
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Type-safe builder for one menu's entries.
 *
 * IDs are unique per menu scope. Nested submenu scopes have their own ID namespace.
 */
class ActionMenuBarMenuScope internal constructor() {
    private val mutableEntries = mutableListOf<ActionMenuEntry>()

    val entries: List<ActionMenuEntry>
        get() = mutableEntries.toList()

    fun action(
        id: String,
        node: ResolvedActionTreeNode.Action,
        enabled: Boolean = true,
        visible: Boolean = true,
        onInvoke: (ResolvedActionTreeNode.Action) -> Unit,
    ) {
        add(ActionMenuActionEntry(id, node, onInvoke, enabled, visible))
    }

    fun checkbox(
        id: String,
        label: String,
        checked: Boolean,
        enabled: Boolean = true,
        visible: Boolean = true,
        onCheckedChange: (Boolean) -> Unit,
    ) {
        add(ActionMenuCheckboxEntry(id, label, checked, onCheckedChange, enabled, visible))
    }

    fun radio(
        id: String,
        groupId: String,
        label: String,
        selected: Boolean,
        enabled: Boolean = true,
        visible: Boolean = true,
        onSelect: () -> Unit,
    ) {
        add(ActionMenuRadioEntry(id, label, selected, onSelect, groupId, enabled, visible))
    }

    fun switch(
        id: String,
        label: String,
        checked: Boolean,
        enabled: Boolean = true,
        visible: Boolean = true,
        onCheckedChange: (Boolean) -> Unit,
    ) {
        add(ActionMenuSwitchEntry(id, label, checked, onCheckedChange, enabled, visible))
    }

    fun text(
        id: String,
        value: String,
        supportingText: String? = null,
        visible: Boolean = true,
    ) {
        add(ActionMenuTextEntry(id, value, supportingText, enabled = false, visible = visible))
    }

    fun textField(
        id: String,
        label: String,
        value: String,
        placeholder: String? = null,
        singleLine: Boolean = true,
        enabled: Boolean = true,
        visible: Boolean = true,
        onValueChange: (String) -> Unit,
    ) {
        add(
            ActionMenuTextFieldEntry(
                id, label, value, onValueChange, placeholder, singleLine, enabled, visible
            )
        )
    }

    fun status(
        id: String,
        text: String,
        supportingText: String? = null,
        busy: Boolean = false,
        visible: Boolean = true,
    ) {
        add(ActionMenuStatusEntry(id, text, supportingText, busy, visible = visible))
    }

    fun separator(id: String, visible: Boolean = true) {
        add(ActionMenuSeparatorEntry(id, visible))
    }

    fun custom(
        id: String,
        enabled: Boolean = true,
        visible: Boolean = true,
        content: @Composable ColumnScope.(Modifier) -> Unit,
    ) {
        add(ActionMenuCustomEntry(id, content, enabled, visible))
    }

    fun submenu(
        id: String,
        label: String,
        enabled: Boolean = true,
        visible: Boolean = true,
        content: ActionMenuBarMenuScope.() -> Unit,
    ) {
        val childScope = ActionMenuBarMenuScope().apply(content)
        add(ActionMenuSubmenuEntry(id, label, childScope.entries, enabled, visible))
    }

    private fun add(entry: ActionMenuEntry) {
        require(mutableEntries.none { it.id == entry.id }) {
            "Duplicate menu entry ID: ${entry.id}"
        }
        mutableEntries += entry
    }
}

/** Builds an immutable entry snapshot for a menu contribution. */
fun actionMenuEntries(
    content: ActionMenuBarMenuScope.() -> Unit,
): List<ActionMenuEntry> = ActionMenuBarMenuScope().apply(content).entries
