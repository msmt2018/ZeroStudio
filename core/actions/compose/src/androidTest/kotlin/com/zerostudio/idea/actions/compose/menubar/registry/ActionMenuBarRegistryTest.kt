package com.zerostudio.idea.actions.compose.menubar.registry

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionMenuBarRegistryTest {
    @Test
    fun registrationsAreSortedByOrderThenRegistrationSequence() {
        val registry = DefaultActionMenuBarRegistry()
        val late = definition("late", order = 20)
        val first = definition("first", order = 10)
        val second = definition("second", order = 10)

        registry.register(late)
        registry.register(first)
        registry.register(second)

        assertEquals(
            listOf(first.id, second.id, late.id),
            registry.menus.value.map(ActionMenuBarMenuDefinition::id),
        )
        registry.close()
    }

    @Test
    fun closingRegistrationRemovesOnlyItsContribution() {
        val registry = DefaultActionMenuBarRegistry()
        val file = definition("file")
        val edit = definition("edit")
        val fileRegistration = registry.register(file)
        registry.register(edit)

        fileRegistration.close()
        fileRegistration.close()

        assertNull(registry.find(file.id))
        assertNotNull(registry.find(edit.id))
        assertEquals(listOf(edit.id), registry.menus.value.map(ActionMenuBarMenuDefinition::id))
        registry.close()
    }

    @Test
    fun duplicateIdsAreRejectedWithoutReplacingExistingContribution() {
        val registry = DefaultActionMenuBarRegistry()
        val original = definition("file")
        registry.register(original)

        assertThrows(IllegalStateException::class.java) {
            registry.register(definition("file", title = "Replacement"))
        }

        assertEquals(original, registry.find(original.id))
        registry.close()
    }

    @Test
    fun staleRegistrationHandleCannotRemoveLaterContributionWithSameId() {
        val registry = DefaultActionMenuBarRegistry()
        val originalHandle = registry.register(definition("file", title = "Original"))
        assertTrue(registry.unregister(ActionMenuBarMenuId("file")))

        val replacement = definition("file", title = "Replacement")
        registry.register(replacement)
        originalHandle.close()

        assertEquals(replacement, registry.find(replacement.id))
        registry.close()
    }

    @Test
    fun unregisterReturnsWhetherAnEntryWasRemoved() {
        val registry = DefaultActionMenuBarRegistry()
        val menu = definition("file")
        registry.register(menu)

        assertTrue(registry.unregister(menu.id))
        assertFalse(registry.unregister(menu.id))
        registry.close()
    }

    @Test
    fun closeClearsSnapshotAndRejectsFurtherRegistration() {
        val registry = DefaultActionMenuBarRegistry()
        registry.register(definition("file"))

        registry.close()
        registry.close()

        assertTrue(registry.menus.value.isEmpty())
        assertThrows(IllegalStateException::class.java) {
            registry.register(definition("edit"))
        }
    }

    private fun definition(
        id: String,
        order: Int = 0,
        title: String = id,
    ): ActionMenuBarMenuDefinition {
        val menuId = ActionMenuBarMenuId(id)
        return ActionMenuBarMenuDefinition(
            id = menuId,
            title = title,
            order = order,
            tree = ActionTreeDefinition(
                id = ActionTreeId("menu.tree.$id"),
                children = emptyList(),
            ),
        )
    }
}
