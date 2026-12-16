package com.zerostudio.idea.shortcuts.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.shortcuts.android.AndroidShortcutKeyMapper
import com.zerostudio.idea.shortcuts.core.ShortcutBinding
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrySnapshot
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Wraps a screen and reveals a contextual two-column shortcut panel while Ctrl/Cmd is held.
 * Only bindings visible from activeScope are shown; the registry remains the source of truth.
 */
@Composable
fun ShortcutKeymapHudHost(
    snapshot: ShortcutRegistrySnapshot,
    activeScope: ShortcutScope,
    commandLabel: (ShortcutCommandId) -> String,
    commandCategory: (ShortcutCommandId) -> String = { "General" },
    bindingFilter: (ShortcutBinding) -> Boolean = { true },
    shortcutLabel: (Shortcut) -> String = { it.toString() },
    modifier: Modifier = Modifier,
    holdMillis: Long = 420L,
    title: String = "Keyboard shortcuts",
    dismissHint: String = "Release Ctrl / Cmd to close",
    content: @Composable BoxScope.() -> Unit,
) {
    require(holdMillis >= 0L)
    var visible by remember { mutableStateOf(false) }
    var heldPrimaryModifiers by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val scope = rememberCoroutineScope()
    var showJob by remember { mutableStateOf<Job?>(null) }

    Box(
        modifier = modifier.onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            if (!AndroidShortcutKeyMapper.isPrimaryModifierKey(native.keyCode)) return@onPreviewKeyEvent false
            when (native.action) {
                android.view.KeyEvent.ACTION_DOWN -> {
                    if (native.repeatCount == 0) {
                        val wasEmpty = heldPrimaryModifiers.isEmpty()
                        heldPrimaryModifiers = heldPrimaryModifiers + native.keyCode
                        if (wasEmpty && !visible) {
                            showJob?.cancel()
                            showJob = scope.launch {
                                delay(holdMillis)
                                visible = true
                            }
                        }
                    }
                    false
                }
                android.view.KeyEvent.ACTION_UP -> {
                    heldPrimaryModifiers = heldPrimaryModifiers - native.keyCode
                    if (heldPrimaryModifiers.isEmpty()) {
                        showJob?.cancel()
                        showJob = null
                        visible = false
                    }
                    false
                }
                else -> false
            }
        },
    ) {
        content()
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
        ) {
            val bindings = remember(snapshot.revision, activeScope, commandLabel, commandCategory, bindingFilter) {
                snapshot.bindings.filter { it.shortcut.scope.contains(activeScope) && bindingFilter(it) }
                    .sortedWith(compareBy<ShortcutBinding> { commandCategory(it.commandId).lowercase() }
                        .thenBy { commandLabel(it.commandId).lowercase() }.thenBy { it.shortcut.toString() })
            }
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 6.dp,
                shadowElevation = 12.dp,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(dismissHint, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val groups = bindings.groupBy { commandCategory(it.commandId) }.toSortedMap()
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        groups.forEach { (category, categoryBindings) ->
                            item(key = "category:$category", span = { GridItemSpan(maxLineSpan) }) {
                                Text(category, style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp))
                            }
                            items(categoryBindings, key = { "${it.commandId.value}:${it.registrationId}" }) { binding ->
                                HudBindingRow(commandLabel(binding.commandId), shortcutLabel(binding.shortcut))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudBindingRow(label: String, shortcutLabel: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        ShortcutBadge(shortcutLabel)
    }
}
