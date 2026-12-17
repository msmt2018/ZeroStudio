package com.zerostudio.idea.actions.core.shortcut

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrationResult
import com.zerostudio.idea.shortcuts.core.ShortcutRegistry
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutStroke

/** Action-specific bridge; shortcut ownership and registration live in the independent shortcuts module. */
object ActionCommandPaletteShortcut {
  val ACTION_ID = ActionId("actions.command-palette.open")
  val COMMAND_ID = ShortcutCommandId(ACTION_ID.value)

  fun register(
    registry: ShortcutRegistry,
    scope: ShortcutScope = ShortcutScope.GLOBAL,
  ): ShortcutRegistrationResult = registry.register(
    commandId = COMMAND_ID,
    shortcut = Shortcut(
      strokes = listOf(ShortcutStroke(
        key = ShortcutKey.P,
        modifiers = setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT),
      )),
      scope = scope,
      priority = 100,
    ),
  )
}
