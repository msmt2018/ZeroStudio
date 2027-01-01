package com.zerostudio.idea.editor.api

import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceMatch
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroEditorCommandRegistryTest {

    private val application = ShortcutScope.application("test-app")
    private val project = ShortcutScope.project(application, "test-project")
    private val editorScope = ShortcutScope.editor(project, "test-editor")

    private fun shortcut(
        key: ShortcutKey,
        vararg modifiers: ShortcutModifier,
        scope: ShortcutScope = editorScope,
    ) = Shortcut(
        strokes = listOf(ShortcutStroke(key, modifiers.toSet())),
        scope = scope,
    )

    @Test
    fun registersInvokesAndUnregistersCommand() {
        val registry = ZeroEditorCommandRegistry()
        var invocations = 0
        val command = ZeroEditorCommand("editor.duplicate-line") {
            invocations++
        }

        assertTrue(registry.register(command))
        assertTrue(registry.invoke(command.id))
        assertEquals(1, invocations)
        assertTrue(registry.unregister(command.id))
        assertFalse(registry.invoke(command.id))
        assertEquals(0, registry.size)
        registry.close()
    }

    @Test
    fun rejectsDuplicateIdsAndExactShortcutCollisions() {
        val registry = ZeroEditorCommandRegistry()
        assertTrue(registry.register(ZeroEditorCommand("first") {}))
        assertFalse(registry.register(ZeroEditorCommand("first") {}))
        assertTrue(registry.register(ZeroEditorCommand("second") {}))

        assertTrue(
            registry.registerShortcut("first", shortcut(ShortcutKey.D, ShortcutModifier.CTRL)) is
                ZeroEditorShortcutRegistrationResult.Registered,
        )
        assertTrue(
            registry.registerShortcut("second", shortcut(ShortcutKey.D, ShortcutModifier.CTRL)) is
                ZeroEditorShortcutRegistrationResult.Conflicted,
        )
        registry.close()
    }

    @Test
    fun availabilityReflectsVisibilityAndEnabledState() {
        val registry = ZeroEditorCommandRegistry()
        var enabled = false
        var visible = true
        registry.register(
            ZeroEditorCommand(
                id = "editor.format",
                isEnabled = { enabled },
                isVisible = { visible },
                execute = {},
            ),
        )

        assertFalse(registry.availability("editor.format").canInvoke)
        enabled = true
        assertTrue(registry.availability("editor.format").canInvoke)
        visible = false
        assertFalse(registry.availability("editor.format").canInvoke)
        assertFalse(registry.invoke("editor.format"))
        registry.close()
    }

    @Test
    fun resolvesEditorShortcutWithinItsScope() {
        val registry = ZeroEditorCommandRegistry()
        var invocations = 0
        registry.register(ZeroEditorCommand("editor.duplicate-line") {
            invocations++
        })
        val registered = registry.registerShortcut(
            "editor.duplicate-line",
            shortcut(ShortcutKey.D, ShortcutModifier.CTRL),
        )
        assertTrue(registered is ZeroEditorShortcutRegistrationResult.Registered)

        assertTrue(
            registry.dispatch(
                listOf(ShortcutStroke(ShortcutKey.D, setOf(ShortcutModifier.CTRL))),
                editorScope,
            ),
        )
        assertEquals(1, invocations)

        val siblingEditor = ShortcutScope.editor(project, "sibling-editor")
        assertFalse(
            registry.dispatch(
                listOf(ShortcutStroke(ShortcutKey.D, setOf(ShortcutModifier.CTRL))),
                siblingEditor,
            ),
        )
        registry.close()
    }

    @Test
    fun sequenceResolverDefersShorterBindingWhenChordContinues() {
        val registry = ZeroEditorCommandRegistry()
        registry.register(ZeroEditorCommand("editor.find") {})
        registry.register(ZeroEditorCommand("editor.find-in-files") {})
        registry.registerShortcut(
            "editor.find",
            shortcut(ShortcutKey.K, ShortcutModifier.CTRL),
        )
        val chord = Shortcut(
            strokes = listOf(
                ShortcutStroke(ShortcutKey.K, setOf(ShortcutModifier.CTRL)),
                ShortcutStroke(ShortcutKey.F, setOf(ShortcutModifier.CTRL)),
            ),
            scope = editorScope,
        )
        registry.registerShortcut("editor.find-in-files", chord)

        val match = registry.resolveSequence(
            listOf(ShortcutStroke(ShortcutKey.K, setOf(ShortcutModifier.CTRL))),
            editorScope,
        )
        assertTrue(match is ShortcutSequenceMatch.Deferred)
        registry.close()
    }

    @Test
    fun unregisterClosesShortcutHandlesAndPreventsStaleInvocation() {
        val registry = ZeroEditorCommandRegistry()
        var invocations = 0
        registry.register(ZeroEditorCommand("editor.save") { invocations++ })
        val registration = registry.registerShortcut(
            "editor.save",
            shortcut(ShortcutKey.S, ShortcutModifier.CTRL),
        ) as ZeroEditorShortcutRegistrationResult.Registered

        val resolved = registry.resolveSequence(
            listOf(ShortcutStroke(ShortcutKey.S, setOf(ShortcutModifier.CTRL))),
            editorScope,
        ) as ShortcutSequenceMatch.Complete
        assertTrue(registry.unregister("editor.save"))
        registration.handle.close()
        assertFalse(registry.invoke(resolved.binding))
        assertEquals(0, invocations)
        registry.close()
    }

    @Test
    fun closeIsIdempotentAndRejectsNewWork() {
        val registry = ZeroEditorCommandRegistry()
        registry.register(ZeroEditorCommand("editor.save") {})
        registry.close()
        registry.close()

        assertTrue(registry.isClosed)
        assertEquals(0, registry.size)
        assertFalse(registry.register(ZeroEditorCommand("editor.new") {}))
        assertFalse(registry.invoke("editor.save"))
        assertTrue(registry.resolveSequence(emptyList(), editorScope) is ShortcutSequenceMatch.NoMatch)
    }

    @Test
    fun unknownCommandCannotRegisterShortcut() {
        val registry = ZeroEditorCommandRegistry()
        assertTrue(
            registry.registerShortcut("missing", shortcut(ShortcutKey.S, ShortcutModifier.CTRL)) is
                ZeroEditorShortcutRegistrationResult.CommandMissing,
        )
        registry.close()
    }
}
