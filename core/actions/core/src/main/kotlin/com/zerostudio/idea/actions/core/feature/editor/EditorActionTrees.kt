package com.zerostudio.idea.actions.core.feature.editor

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionNode
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.GroupNode
import com.zerostudio.idea.actions.core.tree.SeparatorNode

/**
 * Stable identities for the built-in Editor actions.
 *
 * Action IDs are public domain contracts: editor hosts, menus, shortcuts and command-palette
 * entries must reference these values rather than duplicating string literals.
 */
object EditorActionIds {
  val COPY = ActionId("ide.editor.code.text.copy")
  val CUT = ActionId("ide.editor.code.text.cut")
  val PASTE = ActionId("ide.editor.code.text.paste")
  val SELECT_ALL = ActionId("ide.editor.selection.select-all")
  val CLEAR_SELECTION = ActionId("ide.editor.selection.clear")
  val UNDO = ActionId("ide.editor.history.undo")
  val REDO = ActionId("ide.editor.history.redo")
}

/**
 * Canonical immutable action trees for the built-in Editor feature.
 *
 * These definitions contain no Android or Compose types. A host resolves the selected tree against
 * the current ActionRuntime and ActionContext, then renders its immutable snapshot on the desired
 * surface. Each surface has its own tree so actions are not accidentally exposed in a surface for
 * which their ActionDefinition does not declare support.
 */
object EditorActionTrees {
  val contextMenu: ActionTreeDefinition = ActionTreeDefinition(
    id = ActionTreeId("ide.editor.context-menu"),
    children = listOf(
      GroupNode(
        id = ActionNodeId("editor.context.history"),
        title = "History",
        order = 5,
        children = listOf(
          ActionNode(ActionNodeId("editor.context.undo"), EditorActionIds.UNDO, 10),
          ActionNode(ActionNodeId("editor.context.redo"), EditorActionIds.REDO, 20),
        ),
      ),
      GroupNode(
        id = ActionNodeId("editor.context.selection"),
        title = "Selection",
        order = 10,
        children = listOf(
          ActionNode(ActionNodeId("editor.context.select-all"), EditorActionIds.SELECT_ALL, 10),
          ActionNode(ActionNodeId("editor.context.clear-selection"), EditorActionIds.CLEAR_SELECTION, 20),
        ),
      ),
      SeparatorNode(ActionNodeId("editor.context.separator"), order = 20),
      GroupNode(
        id = ActionNodeId("editor.context.clipboard"),
        title = "Clipboard",
        order = 30,
        children = listOf(
          ActionNode(ActionNodeId("editor.context.copy"), EditorActionIds.COPY, 10),
          ActionNode(ActionNodeId("editor.context.cut"), EditorActionIds.CUT, 20),
          ActionNode(ActionNodeId("editor.context.paste"), EditorActionIds.PASTE, 30),
        ),
      ),
    ),
  )

  val selectionToolbar: ActionTreeDefinition = ActionTreeDefinition(
    id = ActionTreeId("ide.editor.selection-toolbar"),
    children = listOf(
      ActionNode(ActionNodeId("editor.selection-toolbar.copy"), EditorActionIds.COPY, 10),
      ActionNode(ActionNodeId("editor.selection-toolbar.cut"), EditorActionIds.CUT, 20),
      ActionNode(ActionNodeId("editor.selection-toolbar.paste"), EditorActionIds.PASTE, 30),
    ),
  )

  val commandPalette: ActionTreeDefinition = ActionTreeDefinition(
    id = ActionTreeId("ide.editor.command-palette"),
    children = listOf(
      GroupNode(
        id = ActionNodeId("editor.palette.history"),
        title = "History",
        order = 5,
        children = listOf(
          ActionNode(ActionNodeId("editor.palette.undo"), EditorActionIds.UNDO, 10),
          ActionNode(ActionNodeId("editor.palette.redo"), EditorActionIds.REDO, 20),
        ),
      ),
      GroupNode(
        id = ActionNodeId("editor.palette.selection"),
        title = "Selection",
        order = 10,
        children = listOf(
          ActionNode(ActionNodeId("editor.palette.select-all"), EditorActionIds.SELECT_ALL, 10),
          ActionNode(ActionNodeId("editor.palette.clear-selection"), EditorActionIds.CLEAR_SELECTION, 20),
        ),
      ),
      GroupNode(
        id = ActionNodeId("editor.palette.clipboard"),
        title = "Clipboard",
        order = 20,
        children = listOf(
          ActionNode(ActionNodeId("editor.palette.copy"), EditorActionIds.COPY, 10),
          ActionNode(ActionNodeId("editor.palette.cut"), EditorActionIds.CUT, 20),
          ActionNode(ActionNodeId("editor.palette.paste"), EditorActionIds.PASTE, 30),
        ),
      ),
    ),
  )

}
