package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.model.actionMenuBarTree
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarMenuProvider
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistration
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistry
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId

/** Editor App-owned menu contributions; every leaf resolves to a registered Action Core action. */
object EditorAppMenuBarProvider : ActionMenuBarMenuProvider {
    private val definitions = listOf(
        ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("ide.editor.app.menu.file"),
            title = "File",
            order = 10,
            accessibilityLabel = "File menu",
            tree = actionMenuBarTree(ActionTreeId("ide.editor.app.menu.file.tree")) {
                group(
                    nodeId = ActionNodeId("ide.editor.app.menu.file.document"),
                    title = "Document",
                    order = 10,
                ) {
                    action(
                        nodeId = ActionNodeId("ide.editor.app.menu.file.open"),
                        actionId = EditorAppActionIds.OPEN_FILE,
                        order = 10,
                    )
                    action(
                        nodeId = ActionNodeId("ide.editor.app.menu.file.save"),
                        actionId = EditorAppActionIds.SAVE_FILE,
                        order = 20,
                    )
                }
            },
        ),
        ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("ide.editor.app.menu.view"),
            title = "View",
            order = 30,
            accessibilityLabel = "View menu",
            tree = actionMenuBarTree(ActionTreeId("ide.editor.app.menu.view.tree")) {
                group(
                    nodeId = ActionNodeId("ide.editor.app.menu.view.tool-windows"),
                    title = "Tool Windows",
                    order = 10,
                ) {
                    action(
                        nodeId = ActionNodeId("ide.editor.app.menu.view.project"),
                        actionId = EditorAppActionIds.TOGGLE_PROJECT_TOOL_WINDOW,
                        order = 10,
                    )
                    action(
                        nodeId = ActionNodeId("ide.editor.app.menu.view.ai"),
                        actionId = EditorAppActionIds.TOGGLE_AI_TOOL_WINDOW,
                        order = 20,
                    )
                    action(
                        nodeId = ActionNodeId("ide.editor.app.menu.view.bottom"),
                        actionId = EditorAppActionIds.TOGGLE_BOTTOM_TOOL_WINDOW,
                        order = 30,
                    )
                }
            },
        ),
        ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("ide.editor.app.menu.run"),
            title = "Run",
            order = 50,
            accessibilityLabel = "Run menu",
            tree = actionMenuBarTree(ActionTreeId("ide.editor.app.menu.run.tree")) {
                group(
                    nodeId = ActionNodeId("ide.editor.app.menu.run.validation"),
                    title = "Editor Core Validation",
                    order = 10,
                ) {
                    action(
                        nodeId = ActionNodeId("ide.editor.app.menu.run.piece-tree"),
                        actionId = EditorAppActionIds.RUN_PIECE_TREE_BENCHMARK,
                        order = 10,
                    )
                }
            },
        ),
        ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("ide.editor.app.menu.help"),
            title = "Help",
            order = 90,
            accessibilityLabel = "Help menu",
            tree = actionMenuBarTree(ActionTreeId("ide.editor.app.menu.help.tree")) {
                action(
                    nodeId = ActionNodeId("ide.editor.app.menu.help.runtime"),
                    actionId = EditorAppActionIds.SHOW_ACTION_RUNTIME_STATUS,
                    order = 10,
                )
            },
        ),
    )

    override fun register(registry: ActionMenuBarRegistry): ActionMenuBarRegistration {
        val registrations = definitions.map(registry::register)
        return ActionMenuBarRegistration {
            registrations.asReversed().forEach(ActionMenuBarRegistration::close)
        }
    }
}