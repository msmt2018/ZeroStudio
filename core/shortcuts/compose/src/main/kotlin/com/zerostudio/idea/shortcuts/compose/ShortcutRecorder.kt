package com.zerostudio.idea.shortcuts.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.shortcuts.android.AndroidShortcutKeyMapper
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutStroke

/** Captures one-to-four-stroke shortcuts from a physical keyboard without accepting text input. */
@Composable
fun ShortcutRecorder(
    scope: ShortcutScope,
    modifier: Modifier = Modifier,
    initial: List<ShortcutStroke> = emptyList(),
    maxStrokes: Int = 4,
    label: String = "Press shortcut keys",
    recordLabel: String = "Apply",
    clearLabel: String = "Clear",
    onRecorded: (Shortcut) -> Unit,
    onCancel: () -> Unit = {},
) {
    require(maxStrokes in 1..4)
    val strokes = remember(initial) { mutableStateListOf<ShortcutStroke>().apply { addAll(initial.take(maxStrokes)) } }
    val display = strokes.joinToString("  ") { it.toString() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = display,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != android.view.KeyEvent.ACTION_DOWN || native.repeatCount > 0) {
                    return@onPreviewKeyEvent false
                }
                when (native.keyCode) {
                    android.view.KeyEvent.KEYCODE_ESCAPE -> { onCancel(); true }
                    android.view.KeyEvent.KEYCODE_DEL -> {
                        if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_ENTER -> {
                        if (strokes.isNotEmpty()) onRecorded(Shortcut(strokes.toList(), scope))
                        true
                    }
                    else -> {
                        val stroke = AndroidShortcutKeyMapper.map(native) ?: return@onPreviewKeyEvent false
                        if (strokes.size < maxStrokes) strokes += stroke
                        true
                    }
                }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (strokes.isNotEmpty()) onRecorded(Shortcut(strokes.toList(), scope)) },
                enabled = strokes.isNotEmpty()) { Text(recordLabel) }
            Button(onClick = { strokes.clear() }, enabled = strokes.isNotEmpty()) { Text(clearLabel) }
        }
    }
}
