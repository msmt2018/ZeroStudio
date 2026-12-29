package com.zerostudio.idea.actions.compose.menubar.interaction

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CascadingMenuStateTest {
    @Test
    fun openingAnotherRootMenuResetsEntireSubmenuPath() {
        val state = CascadingMenuState()
            .openMenu(ActionMenuBarMenuId("file"))
            .openSubmenu(emptyList(), ActionNodeId("file.export"))

        val switched = state.openMenu(ActionMenuBarMenuId("edit"))

        assertEquals(ActionMenuBarMenuId("edit"), switched.activeMenuId)
        assertTrue(switched.submenuPath.isEmpty())
    }

    @Test
    fun openingSiblingSubmenuReplacesOnlyDescendantBranch() {
        val root = ActionNodeId("file.export")
        val nested = ActionNodeId("file.export.image")
        val sibling = ActionNodeId("file.open-recent")
        val state = CascadingMenuState()
            .openMenu(ActionMenuBarMenuId("file"))
            .openSubmenu(emptyList(), root)
            .openSubmenu(listOf(root), nested)

        val switched = state.openSubmenu(emptyList(), sibling)

        assertEquals(listOf(sibling), switched.submenuPath)
    }

    @Test
    fun staleSubmenuEventCannotReopenClosedBranch() {
        val oldParent = ActionNodeId("file.export")
        val newParent = ActionNodeId("file.open-recent")
        val state = CascadingMenuState()
            .openMenu(ActionMenuBarMenuId("file"))
            .openSubmenu(emptyList(), newParent)

        val unchanged = state.openSubmenu(
            parentPath = listOf(oldParent),
            nodeId = ActionNodeId("file.export.image"),
        )

        assertEquals(state, unchanged)
    }

    @Test
    fun closingSubmenuPreservesAncestorsAndRemovesDescendants() {
        val first = ActionNodeId("file.export")
        val second = ActionNodeId("file.export.image")
        val third = ActionNodeId("file.export.image.options")
        val state = CascadingMenuState(
            activeMenuId = ActionMenuBarMenuId("file"),
            submenuPath = listOf(first, second, third),
        )

        val closed = state.closeSubmenu(second)

        assertEquals(listOf(first), closed.submenuPath)
        assertTrue(closed.isSubmenuOpen(listOf(first)))
        assertFalse(closed.isSubmenuOpen(listOf(first, second)))
    }

    @Test
    fun escapeClosesDeepestSubmenuBeforeRootMenu() {
        val state = CascadingMenuState(
            activeMenuId = ActionMenuBarMenuId("file"),
            submenuPath = listOf(ActionNodeId("file.export"), ActionNodeId("file.export.image")),
        )

        val oneEscape = state.closeDeepestOrMenu()
        val secondEscape = oneEscape.closeDeepestOrMenu()
        val thirdEscape = secondEscape.closeDeepestOrMenu()

        assertEquals(1, oneEscape.submenuPath.size)
        assertTrue(secondEscape.isOpen)
        assertFalse(thirdEscape.isOpen)
    }
}
