package com.zerostudio.idea.actions.compose.menubar.interaction

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.core.model.ActionNodeId

/**
 * Immutable interaction state for a desktop menu bar and its recursively cascading submenus.
 *
 * [submenuPath] contains the currently open submenu node IDs from the root menu downwards.
 * Opening a submenu replaces the active branch below its parent, which makes hover-switching
 * between sibling submenus deterministic without closing the root popup.
 */
data class CascadingMenuState(
    val activeMenuId: ActionMenuBarMenuId? = null,
    val submenuPath: List<ActionNodeId> = emptyList(),
) {
    init {
        require(submenuPath.none { it.value.isBlank() }) {
            "Submenu path cannot contain blank node identities"
        }
        require(activeMenuId != null || submenuPath.isEmpty()) {
            "A submenu path cannot remain open without an active root menu"
        }
    }

    val isOpen: Boolean
        get() = activeMenuId != null

    fun openMenu(menuId: ActionMenuBarMenuId): CascadingMenuState =
        if (activeMenuId == menuId) this else copy(activeMenuId = menuId, submenuPath = emptyList())

    fun toggleMenu(menuId: ActionMenuBarMenuId): CascadingMenuState =
        if (activeMenuId == menuId) closed() else openMenu(menuId)

    /**
     * Opens the submenu at [nodeId] beneath [parentPath].
     *
     * [parentPath] must match the active path prefix. A stale pointer event from a popup that has
     * already been replaced is ignored instead of resurrecting an obsolete branch.
     */
    fun openSubmenu(
        parentPath: List<ActionNodeId>,
        nodeId: ActionNodeId,
    ): CascadingMenuState {
        if (activeMenuId == null || !submenuPath.startsWith(parentPath)) return this
        return copy(submenuPath = parentPath + nodeId)
    }

    /** Closes the submenu and all descendants at [nodeId], preserving its ancestors. */
    fun closeSubmenu(nodeId: ActionNodeId): CascadingMenuState {
        val index = submenuPath.indexOf(nodeId)
        return if (index < 0) this else copy(submenuPath = submenuPath.take(index))
    }

    fun closeDeepestSubmenu(): CascadingMenuState =
        if (submenuPath.isEmpty()) this else copy(submenuPath = submenuPath.dropLast(1))

    fun closeDeepestOrMenu(): CascadingMenuState =
        if (submenuPath.isNotEmpty()) closeDeepestSubmenu() else closed()

    fun closed(): CascadingMenuState = CascadingMenuState()

    fun isSubmenuOpen(path: List<ActionNodeId>): Boolean =
        path.isNotEmpty() && submenuPath.startsWith(path)

    private fun List<ActionNodeId>.startsWith(prefix: List<ActionNodeId>): Boolean =
        size >= prefix.size && subList(0, prefix.size) == prefix
}
