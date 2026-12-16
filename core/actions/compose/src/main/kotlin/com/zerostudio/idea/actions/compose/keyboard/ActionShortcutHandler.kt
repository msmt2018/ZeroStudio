package com.zerostudio.idea.actions.compose.keyboard

import androidx.compose.runtime.Composable
import com.zerostudio.idea.shortcuts.android.AndroidShortcutKeyMapper
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.shortcuts.core.ShortcutBinding
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrySnapshot
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceMatch
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceResolver
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Installs a scope-aware hardware shortcut sequence handler on a Compose focus host.
 *
 * The caller owns focus placement and dispatch. This handler resolves immutable registry snapshots
 * and emits ActionIds; business handlers are never invoked from key-event callbacks. A key that
 * breaks an active chord first commits any deferred exact-match fallback, then is resolved as a
 * fresh root stroke so unrelated typing and independent shortcuts are not swallowed.
 *
 * Registry revision or active-scope changes invalidate pending sequences. A complete binding that
 * also has longer continuations is dispatched only when its chord timeout expires or the next
 * stroke fails to extend that sequence.
 *
 * [sequenceTimeoutMillis] is the maximum interval between strokes and the deferred fallback delay.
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
    val coroutineScope = rememberCoroutineScope()
    val latestOnAction by rememberUpdatedState(onAction)
    val latestSnapshot by rememberUpdatedState(registrySnapshot)
    val latestScope by rememberUpdatedState(activeScope)

    var enteredStrokes by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<List<ShortcutStroke>>(emptyList())
    }
    var pendingFallback by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<ShortcutBinding?>(null)
    }
    var timeoutJob by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<Job?>(null)
    }

    LaunchedEffect(registrySnapshot.revision, activeScope) {
        timeoutJob?.cancel()
        timeoutJob = null
        enteredStrokes = emptyList()
        pendingFallback = null
    }

    fun scheduleTimeout(fallbackActionId: ActionId?) {
        timeoutJob?.cancel()
        val scheduledRevision = registrySnapshot.revision
        timeoutJob = coroutineScope.launch {
            delay(sequenceTimeoutMillis)
            if (latestSnapshot.revision == scheduledRevision && latestScope == activeScope) {
                fallbackActionId?.let(latestOnAction)
            }
            enteredStrokes = emptyList()
            pendingFallback = null
            timeoutJob = null
        }
    }

    fun processMatch(
        match: ShortcutSequenceMatch,
        candidate: List<ShortcutStroke>,
    ): Boolean = when (match) {
        ShortcutSequenceMatch.NoMatch -> {
            timeoutJob?.cancel()
            timeoutJob = null
            enteredStrokes = emptyList()
            pendingFallback = null
            false
        }

        is ShortcutSequenceMatch.Prefix -> {
            enteredStrokes = candidate
            pendingFallback = null
            scheduleTimeout(fallbackActionId = null)
            true
        }

        is ShortcutSequenceMatch.Deferred -> {
            enteredStrokes = candidate
            pendingFallback = match.fallback
            scheduleTimeout(fallbackActionId = ActionId(match.fallback.commandId.value))
            true
        }

        is ShortcutSequenceMatch.Complete -> {
            timeoutJob?.cancel()
            timeoutJob = null
            enteredStrokes = emptyList()
            pendingFallback = null
            latestOnAction(ActionId(match.binding.commandId.value))
            true
        }

        is ShortcutSequenceMatch.Conflict -> {
            timeoutJob?.cancel()
            timeoutJob = null
            enteredStrokes = emptyList()
            pendingFallback = null
            true
        }
    }

    return onPreviewKeyEvent { composeEvent: KeyEvent ->
        val stroke = AndroidShortcutKeyMapper.map(composeEvent.nativeKeyEvent)
            ?: return@onPreviewKeyEvent false
        val candidate = enteredStrokes + stroke
        val match = resolver.resolve(registrySnapshot, candidate, activeScope)

        if (match == ShortcutSequenceMatch.NoMatch && enteredStrokes.isNotEmpty()) {
            val fallbackActionId = pendingFallback?.commandId?.value?.let(::ActionId)
            timeoutJob?.cancel()
            timeoutJob = null
            enteredStrokes = emptyList()
            pendingFallback = null
            fallbackActionId?.let(latestOnAction)

            val rootCandidate = listOf(stroke)
            processMatch(
                resolver.resolve(registrySnapshot, rootCandidate, activeScope),
                rootCandidate,
            )
        } else {
            processMatch(match, candidate)
        }
    }
}

private const val DEFAULT_SEQUENCE_TIMEOUT_MILLIS = 900L
