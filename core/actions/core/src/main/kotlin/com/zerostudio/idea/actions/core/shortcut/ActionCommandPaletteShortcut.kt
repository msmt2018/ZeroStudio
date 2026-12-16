package com.zerostudio.idea.actions.core.shortcut

import com.zerostudio.idea.actions.core.model.ActionId

/**
 * Reserved default binding for opening the IDE command palette.
 *
 * Registration goes through ShortcutRegistry so an existing overlapping binding is reported as a
 * conflict; this helper never silently replaces a user's or feature's shortcut.
 */
object ActionCommandPaletteShortcut {
  val ACTION_ID = ActionId("actions.command-palette.open")

  fun register(
    registry: ShortcutRegistry,
    scope: ShortcutScope = ShortcutScope.GLOBAL,
  ): ShortcutRegistrationResult = registry.register(
    actionId = ACTION_ID,
    shortcut = Shortcut(
      strokes = listOf(
        ShortcutStroke(
          key = ShortcutKey.P,
          modifiers = setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT),
        ),
      ),
      scope = scope,
      priority = 100,
    ),
  )
}
