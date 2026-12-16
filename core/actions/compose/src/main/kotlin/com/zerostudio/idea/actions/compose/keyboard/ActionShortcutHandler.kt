package com.zerostudio.idea.actions.compose.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrySnapshot
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.compose.shortcutSequenceHandler

/** Action adapter over the generic command-oriented shortcut sequence handler. */
@Composable
fun Modifier.actionShortcutHandler(
    registrySnapshot: ShortcutRegistrySnapshot,
    activeScope: ShortcutScope,
    onAction: (ActionId) -> Unit,
    sequenceTimeoutMillis: Long = 900L,
): Modifier = shortcutSequenceHandler(
    registrySnapshot = registrySnapshot,
    activeScope = activeScope,
    sequenceTimeoutMillis = sequenceTimeoutMillis,
    onCommand = { commandId -> onAction(ActionId(commandId.value)) },
)
