package com.zerostudio.idea.actions.core.search

import com.zerostudio.idea.actions.core.shortcut.ActionCommandPaletteShortcut
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrationResult
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistry
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import com.zerostudio.idea.actions.core.model.ActionId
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
    assertEquals(ActionCommandPaletteShortcut.ACTION_ID, binding?.actionId)
  }

  @Test
  fun defaultBindingNeverOverwritesAnExistingShortcut() {
    val registry = ShortcutRegistry()
    registry.register(
      ActionId("editor.open.project"),
      Shortcut(
        listOf(ShortcutStroke(ShortcutKey.P, setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT))),
        ShortcutScope.application("test.app"),
      ),
    )
    val result = ActionCommandPaletteShortcut.register(registry)
    assertTrue(result is ShortcutRegistrationResult.Conflicted)
  }
}
