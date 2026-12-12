package com.zerostudio.idea.actions.compose.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrySnapshot
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutSequenceMatch
import com.zerostudio.idea.actions.core.shortcut.ShortcutSequenceResolver
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Installs a scope-aware hardware shortcut sequence handler on a Compose focus host.
 *
 * The caller owns focus placement and dispatch. The handler only resolves immutable registry
 * snapshots and emits ActionIds; business handlers are never invoked from key-event callbacks.
 * Chords are consumed only when the current prefix is registered. Registry revision or scope
 * changes invalidate pending sequences so an old binding cannot fire after reconfiguration.
 *
 * [sequenceTimeoutMillis] is the maximum interval between strokes, and also the delay before a
 * complete binding that has longer continuations is dispatched as its fallback.
 */
@Composable
fun Modifier.actionShortcutHandler(
    registrySnapshot: ShortcutRegistrySnapshot,
    activeScope: ShortcutScope,
    onAction: (ActionId) -> Unit,
    sequenceTimeoutMillis: Long = DEFAULT_SEQUENCE_TIMEOUT_MILLIS,
): Modifier {
    require(sequenceTimeoutMillis > 0L) { "sequenceTimeoutMillis must be positive" }

    val resolver = remember { ShortcutSequenceResolver() }
    val scope = rememberCoroutineScope()
    val latestOnAction by androidx.compose.runtime.rememberUpdatedState(onAction)
    val latestSnapshot by androidx.compose.runtime.rememberUpdatedState(registrySnapshot)
    val latestScope by androidx.compose.runtime.rememberUpdatedState(activeScope)
    var enteredStrokes by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<List<ShortcutStroke>>(emptyList())
    }
    var timeoutJob by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<Job?>(null)
    }

    LaunchedEffect(registrySnapshot.revision, activeScope) {
        timeoutJob?.cancel()
        timeoutJob = null
        enteredStrokes = emptyList()
    }

    return onPreviewKeyEvent { composeEvent: KeyEvent ->
        val nativeEvent = composeEvent.nativeKeyEvent
        val stroke = AndroidShortcutKeyMapper.map(nativeEvent) ?: return@onPreviewKeyEvent false
        val candidate = enteredStrokes + stroke
        val match = resolver.resolve(registrySnapshot, candidate, activeScope)

        when (match) {
            ShortcutSequenceMatch.NoMatch -> {
                timeoutJob?.cancel()
                timeoutJob = null
                enteredStrokes = emptyList()
                false
            }

            is ShortcutSequenceMatch.Prefix -> {
                enteredStrokes = candidate
                timeoutJob?.cancel()
                timeoutJob = scope.launch {
                    delay(sequenceTimeoutMillis)
                    enteredStrokes = emptyList()
                    timeoutJob = null
                }
                true
            }

            is ShortcutSequenceMatch.Deferred -> {
                enteredStrokes = candidate
                timeoutJob?.cancel()
                val scheduledRevision = registrySnapshot.revision
                timeoutJob = scope.launch {
                    delay(sequenceTimeoutMillis)
                    if (latestSnapshot.revision == scheduledRevision && latestScope == activeScope) {
                        latestOnAction(match.fallback.actionId)
                    }
                    enteredStrokes = emptyList()
                    timeoutJob = null
                }
                true
            }

            is ShortcutSequenceMatch.Complete -> {
                timeoutJob?.cancel()
                timeoutJob = null
                enteredStrokes = emptyList()
                latestOnAction(match.binding.actionId)
                true
            }

            is ShortcutSequenceMatch.Conflict -> {
                timeoutJob?.cancel()
                timeoutJob = null
                enteredStrokes = emptyList()
                true
            }
        }
    }
}

private const val DEFAULT_SEQUENCE_TIMEOUT_MILLIS = 900L
