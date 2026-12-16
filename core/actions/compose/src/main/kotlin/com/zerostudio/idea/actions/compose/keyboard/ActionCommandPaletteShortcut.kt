package com.zerostudio.idea.actions.compose.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.core.shortcut.ActionCommandPaletteShortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrySnapshot
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope

/**
 * Routes the registered Ctrl+Shift+P command to the host's palette visibility state.
 *
 * The host must register [ActionCommandPaletteShortcut] with its ShortcutRegistry and pass the
 * resulting current snapshot here. Registry conflict handling is retained; this modifier does not
 * install or overwrite key bindings by itself.
 */
@Composable
fun Modifier.actionCommandPaletteShortcut(
  registrySnapshot: ShortcutRegistrySnapshot,
  activeScope: ShortcutScope,
  onOpen: () -> Unit,
): Modifier = actionShortcutHandler(
  registrySnapshot = registrySnapshot,
  activeScope = activeScope,
  onAction = { actionId ->
    if (actionId == ActionCommandPaletteShortcut.ACTION_ID) onOpen()
  },
)
