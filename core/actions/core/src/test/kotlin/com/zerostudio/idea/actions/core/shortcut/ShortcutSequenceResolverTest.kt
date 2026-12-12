package com.zerostudio.idea.actions.core.shortcut

import com.zerostudio.idea.actions.core.model.ActionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ShortcutSequenceResolverTest {
    private val resolver = ShortcutSequenceResolver()
    private val application = ShortcutScope.application("zerostudio")
    private val project = ShortcutScope.project(application, "project-a")
    private val editor = ShortcutScope.editor(project, "editor-a")

    private fun stroke(key: ShortcutKey, vararg modifiers: ShortcutModifier) =
        ShortcutStroke(key, modifiers.toList())

    private fun register(
        registry: ShortcutRegistry,
        id: String,
        scope: ShortcutScope,
        vararg strokes: ShortcutStroke,
    ): ShortcutRegistrationResult.Registered =
        registry.register(ActionId(id), Shortcut(strokes.toList(), scope))
            as ShortcutRegistrationResult.Registered

    @Test
    fun resolvesStrictPrefixWithoutDispatchingAnIncompleteBinding() {
        val registry = ShortcutRegistry()
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val second = stroke(ShortcutKey.C, ShortcutModifier.CTRL)
        register(registry, "editor.comment", project, first, second)

        val result = resolver.resolve(registry.snapshot(), listOf(first), editor)

        assertTrue(result is ShortcutSequenceMatch.Prefix)
        assertEquals(
            listOf(ActionId("editor.comment")),
            (result as ShortcutSequenceMatch.Prefix).candidates.map { it.actionId },
        )
    }

    @Test
    fun resolvesCompletedSequenceOnlyAfterAllStrokesMatch() {
        val registry = ShortcutRegistry()
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val second = stroke(ShortcutKey.C, ShortcutModifier.CTRL)
        register(registry, "editor.comment", project, first, second)

        val result = resolver.resolve(registry.snapshot(), listOf(first, second), editor)

        assertTrue(result is ShortcutSequenceMatch.Complete)
        assertEquals(
            ActionId("editor.comment"),
            (result as ShortcutSequenceMatch.Complete).binding.actionId,
        )
    }

    @Test
    fun defersSingleStrokeFallbackWhenLongerChordSharesItsPrefix() {
        val registry = ShortcutRegistry()
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val second = stroke(ShortcutKey.C, ShortcutModifier.CTRL)
        register(registry, "editor.quick-command", project, first)
        register(registry, "editor.comment", project, first, second)

        val result = resolver.resolve(registry.snapshot(), listOf(first), editor)

        assertTrue(result is ShortcutSequenceMatch.Deferred)
        result as ShortcutSequenceMatch.Deferred
        assertEquals(ActionId("editor.quick-command"), result.fallback.actionId)
        assertEquals(listOf(ActionId("editor.comment")), result.continuations.map { it.actionId })
    }

    @Test
    fun resolvesOnlyBindingsVisibleFromTheActiveScope() {
        val registry = ShortcutRegistry()
        val projectB = ShortcutScope.project(application, "project-b")
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val comment = stroke(ShortcutKey.C, ShortcutModifier.CTRL)
        val close = stroke(ShortcutKey.W, ShortcutModifier.CTRL)
        register(registry, "project-a.comment", project, first, comment)
        register(registry, "project-b.close", projectB, first, close)

        val result = resolver.resolve(registry.snapshot(), listOf(first), editor)

        assertTrue(result is ShortcutSequenceMatch.Prefix)
        val candidates = (result as ShortcutSequenceMatch.Prefix).candidates
        assertEquals(listOf(ActionId("project-a.comment")), candidates.map { it.actionId })
        assertFalse(candidates.any { it.actionId == ActionId("project-b.close") })
    }

    @Test
    fun ordersVisiblePrefixCandidatesByScopeSpecificityThenPriority() {
        val registry = ShortcutRegistry()
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        val globalContinuation = stroke(ShortcutKey.G, ShortcutModifier.CTRL)
        val projectContinuation = stroke(ShortcutKey.P, ShortcutModifier.CTRL)
        registry.register(
            ActionId("global.command"),
            Shortcut(listOf(first, globalContinuation), ShortcutScope.GLOBAL, priority = 100),
        )
        registry.register(
            ActionId("project.low"),
            Shortcut(listOf(first, projectContinuation), project, priority = 1),
        )
        registry.register(
            ActionId("project.high"),
            Shortcut(listOf(first, stroke(ShortcutKey.H, ShortcutModifier.CTRL)), project, priority = 10),
        )

        val result = resolver.resolve(registry.snapshot(), listOf(first), editor)

        assertTrue(result is ShortcutSequenceMatch.Prefix)
        assertEquals(
            listOf("project.high", "project.low", "global.command"),
            (result as ShortcutSequenceMatch.Prefix).candidates.map { it.actionId.value },
        )
    }

    @Test
    fun invalidSequenceLengthsReturnNoMatch() {
        val registry = ShortcutRegistry()
        val empty = resolver.resolve(registry.snapshot(), emptyList(), editor)
        val tooLong = resolver.resolve(
            registry.snapshot(),
            List(5) { stroke(ShortcutKey.A) },
            editor,
        )

        assertTrue(empty is ShortcutSequenceMatch.NoMatch)
        assertTrue(tooLong is ShortcutSequenceMatch.NoMatch)
    }

    @Test
    fun returnedCandidateCollectionsAreImmutable() {
        val registry = ShortcutRegistry()
        val first = stroke(ShortcutKey.K, ShortcutModifier.CTRL)
        register(
            registry,
            "editor.comment",
            project,
            first,
            stroke(ShortcutKey.C, ShortcutModifier.CTRL),
        )
        val result = resolver.resolve(registry.snapshot(), listOf(first), editor)
            as ShortcutSequenceMatch.Prefix

        assertThrows(UnsupportedOperationException::class.java) {
            (result.candidates as MutableList).clear()
        }
    }
}
