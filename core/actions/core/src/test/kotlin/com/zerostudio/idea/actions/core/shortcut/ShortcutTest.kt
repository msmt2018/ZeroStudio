package com.zerostudio.idea.actions.core.shortcut

import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutTest {
    @Test
    fun scopeOverlapFollowsOwnershipHierarchyAndIsolatesSiblings() {
        val app = ShortcutScope.application("zerostudio")
        val projectA = ShortcutScope.project(app, "project-a")
        val projectB = ShortcutScope.project(app, "project-b")
        val editor = ShortcutScope.editor(projectA, "editor-1")
        val component = ShortcutScope.component(editor, "search-field")

        assertTrue(ShortcutScope.GLOBAL.overlaps(component))
        assertTrue(app.overlaps(editor))
        assertTrue(projectA.overlaps(component))
        assertTrue(editor.overlaps(component))
        assertFalse(projectA.overlaps(projectB))
        assertFalse(ShortcutScope.editor(projectA, "editor-2").overlaps(editor))
    }

    @Test
    fun shortcutSequenceIsImmutableAndRejectsInvalidLengths() {
        val modifiers = mutableListOf(ShortcutModifier.SHIFT, ShortcutModifier.CTRL)
        val stroke = ShortcutStroke(ShortcutKey.P, modifiers)
        modifiers.clear()
        val strokes = mutableListOf(stroke)
        val shortcut = Shortcut(strokes, ShortcutScope.application("zerostudio"))
        strokes.clear()

        assertEquals(1, shortcut.strokes.size)
        assertEquals(listOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT), shortcut.strokes.single().modifiers.toList())
        assertThrows(UnsupportedOperationException::class.java) {
            (shortcut.strokes as MutableList).clear()
        }
        assertThrows(IllegalArgumentException::class.java) { Shortcut(emptyList(), ShortcutScope.GLOBAL) }
        assertThrows(IllegalArgumentException::class.java) {
            Shortcut(List(5) { ShortcutStroke(ShortcutKey.A) }, ShortcutScope.GLOBAL)
        }
    }

    @Test
    fun identicalSequencesConflictOnlyWhenTheirScopesOverlap() {
        val app = ShortcutScope.application("zerostudio")
        val project = ShortcutScope.project(app, "project")
        val otherProject = ShortcutScope.project(app, "other")
        val sequence = listOf(ShortcutStroke(ShortcutKey.K, listOf(ShortcutModifier.CTRL)))

        val global = Shortcut(sequence, ShortcutScope.GLOBAL)
        val projectShortcut = Shortcut(sequence, project)
        val siblingShortcut = Shortcut(sequence, otherProject)
        val differentKey = Shortcut(listOf(ShortcutStroke(ShortcutKey.J, listOf(ShortcutModifier.CTRL))), project)

        assertTrue(global.conflictsWith(projectShortcut))
        assertFalse(projectShortcut.conflictsWith(siblingShortcut))
        assertFalse(projectShortcut.conflictsWith(differentKey))
    }

    @Test
    fun actionDefinitionOrdersAlternativesAndEnforcesShortcutCapability() {
        val scope = ShortcutScope.application("zerostudio")
        val low = Shortcut(listOf(ShortcutStroke(ShortcutKey.P)), scope, priority = 1)
        val high = Shortcut(listOf(ShortcutStroke(ShortcutKey.O)), scope, priority = 10)
        val definition = ActionDefinition(
            id = ActionId("editor.open"),
            providerId = ActionProviderId("editor.core"),
            title = "Open",
            shortcuts = listOf(low, high),
        )

        assertEquals(listOf(high, low), definition.shortcuts)
        assertThrows(IllegalArgumentException::class.java) {
            ActionDefinition(
                id = ActionId("editor.disabled"),
                providerId = ActionProviderId("editor.core"),
                title = "Disabled",
                supportsShortcut = false,
                shortcuts = listOf(low),
            )
        }
    }
}
