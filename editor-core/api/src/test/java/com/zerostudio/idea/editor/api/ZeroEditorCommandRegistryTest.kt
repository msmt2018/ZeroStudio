package com.zerostudio.idea.editor.api

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroEditorCommandRegistryTest {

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
    fun rejectsDuplicateIdsAndKeybindingConflicts() {
        val registry = ZeroEditorCommandRegistry()
        val chord = ZeroEditorKeyBinding(KeyEvent.KEYCODE_D, ctrl = true)

        assertTrue(registry.register(ZeroEditorCommand("first") {}, chord))
        assertFalse(registry.register(ZeroEditorCommand("first") {}))
        assertFalse(registry.register(ZeroEditorCommand("second") {}, chord))
        assertEquals(1, registry.size)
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
    fun dispatchesExactModifierChordOnly() {
        val registry = ZeroEditorCommandRegistry()
        var invocations = 0
        val chord = ZeroEditorKeyBinding(
            keyCode = KeyEvent.KEYCODE_D,
            ctrl = true,
            shift = true,
        )
        registry.register(ZeroEditorCommand("editor.duplicate-line") {
            invocations++
        }, chord)

        val ctrl = KeyEvent.META_CTRL_ON
        assertFalse(registry.dispatchKey(KeyEvent.KEYCODE_D, ctrl))
        assertTrue(
            registry.dispatchKey(
                KeyEvent.KEYCODE_D,
                ctrl or KeyEvent.META_SHIFT_ON,
            ),
        )
        assertEquals(1, invocations)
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
        assertFalse(registry.dispatchKey(KeyEvent.KEYCODE_S, KeyEvent.META_CTRL_ON))
    }
}
