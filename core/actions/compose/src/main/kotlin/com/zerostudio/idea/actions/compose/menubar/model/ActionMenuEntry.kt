package com.zerostudio.idea.actions.compose.menubar.model

import com.zerostudio.idea.actions.core.tree.ActionTreeNode

/**
 * A menu entry is a canonical Actions Core tree node.
 *
 * Keeping this alias prevents the Compose menu layer from introducing a parallel action,
 * grouping, submenu, or dynamic-provider model. Rendering and execution consume the same
 * ActionTreeDefinition used by the Action Runtime.
 */
typealias ActionMenuEntry = ActionTreeNode
