package com.zerostudio.idea.actions.compose.menubar

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.actions.compose.menubar.interaction.MenuBarInteractionState
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.registry.DefaultActionMenuBarRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActionMenuBarRegistryTest {
    @Test
    fun registrationPublishesStableOrder() {
        val registry = DefaultActionMenuBarRegistry()
        registry.register(definition("third", order = 20))
        registry.register(definition("first", order = 10))
        registry.register(definition("second", order = 10))

        assertEquals(
            listOf("first", "second", "third"),
            registry.menus.value.map { it.id.value },
        )
        registry.close()
    }

    @Test
    fun registrationHandleCannotRemoveReplacementContribution() {
        val registry = DefaultActionMenuBarRegistry()
        val id = ActionMenuBarMenuId("test.menu")
        val oldHandle = registry.register(definition(id.value))
        assertTrue(registry.unregister(id))
        val newDefinition = definition(id.value, label = "Replacement")
        registry.register(newDefinition)

        oldHandle.close()

        assertEquals(newDefinition, registry.find(id))
        registry.close()
    }

    @Test
    fun duplicateIdsAreRejectedAndCloseIsIdempotent() {
        val registry = DefaultActionMenuBarRegistry()
        registry.register(definition("same"))
        assertThrows(IllegalStateException::class.java) {
            registry.register(definition("same", label = "Duplicate"))
        }

        registry.close()
        registry.close()

        assertTrue(registry.menus.value.isEmpty())
        assertNull(registry.find(ActionMenuBarMenuId("same")))
    }

    @Test
    fun interactionStateClosesOneLevelAtATime() {
        val rootId = ActionMenuBarMenuId("ide.file")
        val root = MenuBarInteractionState.Closed.openMenu(rootId, keyboard = true)
        val nested = root.openSubmenu("new").openSubmenu("library")

        assertEquals(2, nested.depth)
        assertEquals(listOf("new", "library"), nested.entryPath)
        assertEquals(listOf("new"), nested.back().entryPath)
        assertEquals(rootId, nested.back().back().activeMenuId)
        assertTrue(nested.back().back().isOpen)
        assertFalse(nested.back().back().back().isOpen)
    }

    @Test
    fun reconcileClosesRemovedMenuAndTruncatesRemovedSubmenuPath() {
        val id = ActionMenuBarMenuId("ide.file")
        val state = MenuBarInteractionState.Closed
            .openMenu(id)
            .openSubmenu("new")
            .openSubmenu("library")

        val reconciled = state.reconcile(
            availableMenuIds = setOf(id),
            validEntryPaths = setOf(emptyList(), listOf("new")),
        )

        assertEquals(listOf("new"), reconciled.entryPath)
        assertEquals(
            MenuBarInteractionState.Closed,
            state.reconcile(emptySet()),
        )
    }

    private fun definition(
        id: String,
        order: Int = 0,
        label: String = id,
    ) = ActionMenuBarMenuDefinition(
        id = ActionMenuBarMenuId(id),
        label = label,
        order = order,
        content = {},
    )
}
