package com.zerostudio.idea.actions.core.search

import com.zerostudio.idea.actions.core.shortcut.ActionCommandPaletteShortcut
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrationResult
import com.zerostudio.idea.shortcuts.core.ShortcutRegistry
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionCommandPaletteShortcutTest {
  @Test
  fun defaultBindingRegistersCtrlShiftPAtGlobalScope() {
    val registry = ShortcutRegistry()
    val result = ActionCommandPaletteShortcut.register(registry)
    assertTrue(result is ShortcutRegistrationResult.Registered)
    val binding = registry.snapshot().resolve(
      listOf(ShortcutStroke(ShortcutKey.P, setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT))),
      ShortcutScope.editor(ShortcutScope.project(ShortcutScope.application("test.app"), "project"), "editor"),
    )
    assertEquals(ActionCommandPaletteShortcut.ACTION_ID.value, binding?.commandId?.value)
  }

  @Test
  fun defaultBindingNeverOverwritesAnExistingShortcut() {
    val registry = ShortcutRegistry()
    registry.register(
      ShortcutCommandId("editor.open.project"),
      Shortcut(
        listOf(ShortcutStroke(ShortcutKey.P, setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT))),
        ShortcutScope.application("test.app"),
      ),
    )
    val result = ActionCommandPaletteShortcut.register(registry)
    assertTrue(result is ShortcutRegistrationResult.Conflicted)
  }
}
