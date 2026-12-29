package com.zerostudio.idea.actions.compose.menubar.providers.editor

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.model.actionMenuBarTree
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarMenuProvider
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistration
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistry
import com.zerostudio.idea.actions.core.feature.editor.EditorActionIds
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId

/**
 * Feature-owned Edit menu contribution.
 *
 * The menu references canonical Editor action IDs. Handler implementations and editor state remain
 * owned by the existing EditorActionProviders; this provider only contributes the ActionTree.
 */
object EditorEditMenuProvider : ActionMenuBarMenuProvider {
    private val definition = ActionMenuBarMenuDefinition(
        id = ActionMenuBarMenuId("ide.editor.menu.edit"),
        title = "Edit",
        order = 20,
        accessibilityLabel = "Edit menu",
        tree = actionMenuBarTree(ActionTreeId("ide.editor.menu.edit.tree")) {
            group(
                nodeId = ActionNodeId("ide.editor.menu.edit.history"),
                title = "History",
                order = 10,
            ) {
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.undo"),
                    actionId = EditorActionIds.UNDO,
                    order = 10,
                )
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.redo"),
                    actionId = EditorActionIds.REDO,
                    order = 20,
                )
            }
            separator(
                nodeId = ActionNodeId("ide.editor.menu.edit.separator.selection"),
                order = 20,
            )
            group(
                nodeId = ActionNodeId("ide.editor.menu.edit.selection"),
                title = "Selection",
                order = 30,
            ) {
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.select-all"),
                    actionId = EditorActionIds.SELECT_ALL,
                    order = 10,
                )
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.clear-selection"),
                    actionId = EditorActionIds.CLEAR_SELECTION,
                    order = 20,
                )
            }
            separator(
                nodeId = ActionNodeId("ide.editor.menu.edit.separator.clipboard"),
                order = 40,
            )
            group(
                nodeId = ActionNodeId("ide.editor.menu.edit.clipboard"),
                title = "Clipboard",
                order = 50,
            ) {
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.copy"),
                    actionId = EditorActionIds.COPY,
                    order = 10,
                )
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.cut"),
                    actionId = EditorActionIds.CUT,
                    order = 20,
                )
                action(
                    nodeId = ActionNodeId("ide.editor.menu.edit.paste"),
                    actionId = EditorActionIds.PASTE,
                    order = 30,
                )
            }
        },
    )

    override fun register(registry: ActionMenuBarRegistry): ActionMenuBarRegistration =
        registry.register(definition)
}
