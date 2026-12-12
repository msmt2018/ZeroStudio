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
    private fun Shortcut.copyShortcut(priority: Int): Shortcut = Shortcut(strokes, scope, priority)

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
    fun shortcutRejectsAmbiguousAltGraphModifierCombination() {
        val scope = ShortcutScope.application("zerostudio")
        assertThrows(IllegalArgumentException::class.java) {
            Shortcut(
                listOf(ShortcutStroke(
                    ShortcutKey.Q,
                    listOf(ShortcutModifier.CTRL, ShortcutModifier.ALT_GRAPH),
                )),
                scope,
            )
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
    fun registryRejectsOverlappingBindingsAndResolvesSiblingScopes() {
        val app = ShortcutScope.application("zerostudio")
        val projectA = ShortcutScope.project(app, "project-a")
        val projectB = ShortcutScope.project(app, "project-b")
        val editorA = ShortcutScope.editor(projectA, "editor-a")
        val editorB = ShortcutScope.editor(projectB, "editor-b")
        val key = listOf(ShortcutStroke(ShortcutKey.K, listOf(ShortcutModifier.CTRL)))
        val registry = ShortcutRegistry()

        val first = registry.register(
            com.zerostudio.idea.actions.core.model.ActionId("editor.find"),
            Shortcut(key, projectA),
        )
        assertTrue(first is ShortcutRegistrationResult.Registered)

        val duplicate = registry.register(
            com.zerostudio.idea.actions.core.model.ActionId("editor.find"),
            Shortcut(key, projectA),
        )
        assertTrue(duplicate is ShortcutRegistrationResult.Duplicate)

        val overlapping = registry.register(
            com.zerostudio.idea.actions.core.model.ActionId("app.find"),
            Shortcut(key, app),
        )
        assertTrue(overlapping is ShortcutRegistrationResult.Conflicted)
        assertEquals(1, (overlapping as ShortcutRegistrationResult.Conflicted).conflicts.size)

        val sibling = registry.register(
            com.zerostudio.idea.actions.core.model.ActionId("other.find"),
            Shortcut(key, projectB),
        )
        assertTrue(sibling is ShortcutRegistrationResult.Registered)
        assertEquals(
            com.zerostudio.idea.actions.core.model.ActionId("editor.find"),
            registry.resolve(key, editorA)?.actionId,
        )
        assertEquals(
            com.zerostudio.idea.actions.core.model.ActionId("other.find"),
            registry.resolve(key, editorB)?.actionId,
        )

        val handle = (first as ShortcutRegistrationResult.Registered).handle
        handle.close()
        handle.close()
        assertEquals(null, registry.resolve(key, editorA))
        assertEquals(1, registry.snapshot().bindings.size)
    }

    @Test
    fun registrySnapshotsAreImmutableAndClosedRegistryRejectsRegistration() {
        val registry = ShortcutRegistry()
        val scope = ShortcutScope.application("zerostudio")
        val key = listOf(ShortcutStroke(ShortcutKey.P))
        val registered = registry.register(
            com.zerostudio.idea.actions.core.model.ActionId("editor.palette"),
            Shortcut(key, scope),
        ) as ShortcutRegistrationResult.Registered
        val oldSnapshot = registered.snapshot

        registered.handle.close()
        assertEquals(1, oldSnapshot.bindings.size)
        assertEquals(0, registry.snapshot().bindings.size)
        assertThrows(UnsupportedOperationException::class.java) {
            (oldSnapshot.bindings as MutableList).clear()
        }

        registry.close()
        assertThrows(IllegalStateException::class.java) {
            registry.register(
                com.zerostudio.idea.actions.core.model.ActionId("editor.open"),
                Shortcut(key, scope),
            )
        }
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
        assertThrows(IllegalArgumentException::class.java) {
            ActionDefinition(
                id = ActionId("editor.ambiguous"),
                providerId = ActionProviderId("editor.core"),
                title = "Ambiguous",
                shortcuts = listOf(low, low.copyShortcut(priority = 2)),
            )
        }
    }
}
