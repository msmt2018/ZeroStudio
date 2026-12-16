package com.zerostudio.idea.shortcuts.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.zerostudio.idea.shortcuts.android.AndroidShortcutKeyMapper
import com.zerostudio.idea.shortcuts.core.ShortcutBinding
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrySnapshot
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceMatch
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceResolver
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Generic shortcut dispatch adapter. It emits command ids and never invokes feature handlers. */
@Composable
fun Modifier.shortcutSequenceHandler(
    registrySnapshot: ShortcutRegistrySnapshot,
    activeScope: ShortcutScope,
    onCommand: (ShortcutCommandId) -> Unit,
    sequenceTimeoutMillis: Long = 900L,
): Modifier {
    require(sequenceTimeoutMillis > 0L)
    val resolver = remember { ShortcutSequenceResolver() }
    val coroutineScope = rememberCoroutineScope()
    val latestOnCommand by rememberUpdatedState(onCommand)
    val latestSnapshot by rememberUpdatedState(registrySnapshot)
    val latestScope by rememberUpdatedState(activeScope)
    var enteredStrokes by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<List<ShortcutStroke>>(emptyList())
    }
    var pendingFallback by remember(registrySnapshot.revision, activeScope) {
        mutableStateOf<ShortcutBinding?>(null)
    }
    var timeoutJob by remember(registrySnapshot.revision, activeScope) { mutableStateOf<Job?>(null) }

    LaunchedEffect(registrySnapshot.revision, activeScope) {
        timeoutJob?.cancel()
        timeoutJob = null
        enteredStrokes = emptyList()
        pendingFallback = null
    }

    fun scheduleTimeout(fallback: ShortcutCommandId?) {
        timeoutJob?.cancel()
        val revision = registrySnapshot.revision
        timeoutJob = coroutineScope.launch {
            delay(sequenceTimeoutMillis)
            if (latestSnapshot.revision == revision && latestScope == activeScope) fallback?.let(latestOnCommand)
            enteredStrokes = emptyList()
            pendingFallback = null
            timeoutJob = null
        }
    }

    fun apply(match: ShortcutSequenceMatch, candidate: List<ShortcutStroke>): Boolean =
        when (match) {
            ShortcutSequenceMatch.NoMatch -> {
                timeoutJob?.cancel(); timeoutJob = null
                enteredStrokes = emptyList(); pendingFallback = null
                false
            }
            is ShortcutSequenceMatch.Prefix -> {
                enteredStrokes = candidate; pendingFallback = null
                scheduleTimeout(null); true
            }
            is ShortcutSequenceMatch.Deferred -> {
                enteredStrokes = candidate; pendingFallback = match.fallback
                scheduleTimeout(match.fallback.commandId); true
            }
            is ShortcutSequenceMatch.Complete -> {
                timeoutJob?.cancel(); timeoutJob = null
                enteredStrokes = emptyList(); pendingFallback = null
                latestOnCommand(match.binding.commandId); true
            }
            is ShortcutSequenceMatch.Conflict -> {
                timeoutJob?.cancel(); timeoutJob = null
                enteredStrokes = emptyList(); pendingFallback = null
                true
            }
        }

    return onPreviewKeyEvent { composeEvent ->
        val stroke = AndroidShortcutKeyMapper.map(composeEvent.nativeKeyEvent)
            ?: return@onPreviewKeyEvent false
        val candidate = enteredStrokes + stroke
        val match = resolver.resolve(registrySnapshot, candidate, activeScope)
        if (match == ShortcutSequenceMatch.NoMatch && enteredStrokes.isNotEmpty()) {
            val fallback = pendingFallback?.commandId
            timeoutJob?.cancel(); timeoutJob = null
            enteredStrokes = emptyList(); pendingFallback = null
            fallback?.let(latestOnCommand)
            val root = listOf(stroke)
            apply(resolver.resolve(registrySnapshot, root, activeScope), root)
        } else {
            apply(match, candidate)
        }
    }
}
