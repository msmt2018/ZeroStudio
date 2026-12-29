package com.zerostudio.idea.terminal.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.terminal.emulator.adapter.RuntimeTerminalViewClient
import com.zerostudio.idea.terminal.terminal.TerminalSession

@Composable
internal fun TerminalVirtualKeyRow(
    session: TerminalSession,
    viewClient: RuntimeTerminalViewClient,
    modifier: Modifier = Modifier,
) {
    var control by remember(session) { mutableStateOf(false) }
    var alt by remember(session) { mutableStateOf(false) }
    var shift by remember(session) { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(viewClient) {
        onDispose {
            viewClient.controlPressed = false
            viewClient.altPressed = false
            viewClient.shiftPressed = false
        }
    }

    val keys = listOf(
        "ESC" to byteArrayOf(0x1b),
        "TAB" to byteArrayOf(0x09),
        "CTRL" to null,
        "ALT" to null,
        "SHIFT" to null,
        "↑" to "\u001b[A".toByteArray(),
        "↓" to "\u001b[B".toByteArray(),
        "←" to "\u001b[D".toByteArray(),
        "→" to "\u001b[C".toByteArray(),
        "HOME" to "\u001b[H".toByteArray(),
        "END" to "\u001b[F".toByteArray(),
        "PGUP" to "\u001b[5~".toByteArray(),
        "PGDN" to "\u001b[6~".toByteArray(),
        "BKSP" to byteArrayOf(0x7f),
        "CTRL+C" to byteArrayOf(0x03),
        "CTRL+D" to byteArrayOf(0x04),
    )

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        keys.forEach { (label, payload) ->
            val toggled = when (label) {
                "CTRL" -> control
                "ALT" -> alt
                "SHIFT" -> shift
                else -> false
            }
            FilledTonalButton(
                onClick = {
                    when (label) {
                        "CTRL" -> {
                            control = !control
                            viewClient.controlPressed = control
                        }
                        "ALT" -> {
                            alt = !alt
                            viewClient.altPressed = alt
                        }
                        "SHIFT" -> {
                            shift = !shift
                            viewClient.shiftPressed = shift
                        }
                        else -> {
                            val bytes = payload ?: return@FilledTonalButton
                            sendVirtualKey(session, bytes, control, alt, shift)
                            control = false
                            alt = false
                            shift = false
                            viewClient.controlPressed = false
                            viewClient.altPressed = false
                            viewClient.shiftPressed = false
                        }
                    }
                },
            ) {
                Text(
                    label,
                    color = if (toggled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

private fun sendVirtualKey(
    session: TerminalSession,
    payload: ByteArray,
    control: Boolean,
    alt: Boolean,
    shift: Boolean,
) {
    val transformed = if (control && payload.size == 1) {
        val value = payload[0].toInt() and 0xff
        if (value in 0x40..0x7e) byteArrayOf((value and 0x1f).toByte()) else payload
    } else if (shift && payload.size == 1) {
        payload.copyOf().also { it[0] = it[0].toInt().toChar().uppercaseChar().code.toByte() }
    } else {
        payload
    }

    val output = if (alt) byteArrayOf(0x1b) + transformed else transformed
    session.write(output, 0, output.size)
}
