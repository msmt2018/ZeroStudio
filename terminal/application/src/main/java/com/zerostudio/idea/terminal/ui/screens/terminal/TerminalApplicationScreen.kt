package com.zerostudio.idea.terminal.ui.screens.terminal

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysConstants
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysInfo
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysListener
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysView
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.ui.RuntimeEmbeddedTerminalView

/**
 * Reusable terminal page. The host does not need to be an Activity and the Screen
 * has no dependency on a legacy Service Binder or the legacy terminal MainActivity.
 */
@Composable
fun TerminalApplicationScreen(
    viewModel: TerminalApplicationViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Terminal", style = MaterialTheme.typography.titleLarge)
                TextButton(
                    onClick = viewModel::startSession,
                    enabled = state.selectedRootfs != null && !state.loading && !state.starting &&\n                        (!state.requiresRootConsent || state.rootAccessConfirmed),
                ) {
                    Text(if (state.sessions.isEmpty()) "Start session" else "New session +")
                }
            }

            RootfsSelector(
                items = state.rootfsItems,
                selectedId = state.selectedRootfsId,
                enabled = !state.starting && !state.loading,
                onSelected = viewModel::selectRootfs,
            )

            if (state.requiresRootConsent) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.rootAccessConfirmed,
                        onCheckedChange = viewModel::setRootAccessConfirmed,
                    )
                    Text(
                        "I understand Chroot requires root access and can modify the host system.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (state.sessions.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.sessions.forEach { item ->
                        FilterChip(
                            selected = item.id == state.selectedSessionId,
                            onClick = { viewModel.selectSession(item.id) },
                            label = { Text(item.title) },
                        )
                        if (item.id == state.selectedSessionId) {
                            TextButton(onClick = { viewModel.closeSession(item.id) }) {
                                Text("Close")
                            }
                        }
                    }
                }
            }

            if (state.loading) {
                Spacer(Modifier.weight(1f))
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.weight(1f))
            } else {
                val selectedSession = state.selectedSession
                if (selectedSession != null) {
                    Text(
                        "${selectedSession.distribution} ${selectedSession.release} · " +
                            "${selectedSession.architecture} · ${selectedSession.backendId}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    RuntimeEmbeddedTerminalView(
                        session = selectedSession.session,
                        client = selectedSession.client,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    if (Settings.virtualKeys) {
                        TerminalVirtualKeys(selectedSession.session)
                    }
                    selectedSession.exitStatus?.let { status ->
                        Text(
                            "Session exited with status $status",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                } else if (state.sessions.isEmpty()) {
                    Spacer(Modifier.weight(1f))
                    if (state.starting) {
                        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    } else if (state.rootfsItems.isEmpty()) {
                        Text(
                            "No verified Rootfs is installed. Complete Rootfs setup first.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Button(
                            onClick = viewModel::startSession,
                            enabled = state.selectedRootfs != null &&
                                (!state.requiresRootConsent || state.rootAccessConfirmed),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Start Linux shell")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                } else {
                    Text(
                        "Select a terminal session or create a new one.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.error?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun RootfsSelector(
    items: List<InstalledRootfs>,
    selectedId: String?,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = items.firstOrNull { it.rootfsId == selectedId }
    Column {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled && items.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                selected?.let {
                    "${it.distribution} ${it.release} · ${it.architecture} · ${it.backendId}"
                } ?: "No verified Rootfs installed",
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Text("${item.distribution} ${item.release} · ${item.backendId}")
                    },
                    onClick = {
                        expanded = false
                        onSelected(item.rootfsId)
                    },
                )
            }
        }
    }
}

private const val DEFAULT_TERMINAL_VIRTUAL_KEYS =
    ("["
        + "\\n  ["
        + "\\n    \\"ESC\\","
        + "\\n    {"
        + "\\n      \\"key\\": \\"/\\","
        + "\\n      \\"popup\\": \\"\\\\\\\\\\\""
        + "\\n    },"
        + "\\n    {"
        + "\\n      \\"key\\": \\"-\\","
        + "\\n      \\"popup\\": \\"|\\""
        + "\\n    },"
        + "\\n    \\"HOME\\","
        + "\\n    \\"UP\\","
        + "\\n    \\"END\\","
        + "\\n    \\"PGUP\\""
        + "\\n  ],"
        + "\\n  ["
        + "\\n    \\"TAB\\","
        + "\\n    \\"CTRL\\","
        + "\\n    \\"ALT\\","
        + "\\n    \\"LEFT\\","
        + "\\n    \\"DOWN\\","
        + "\\n    \\"RIGHT\\","
        + "\\n    \\"PGDN\\""
        + "\\n  ]"
        + "\\n]")

@Composable
private fun TerminalVirtualKeys(session: TerminalSession) {
    val buttonTextColor = MaterialTheme.colorScheme.onSurface.toArgb()
    AndroidView(
        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp, max = 88.dp),
        factory = { context ->
            VirtualKeysView(context, null).apply {
                setButtonTextColor(buttonTextColor)
                setVirtualKeysViewClient(VirtualKeysListener(session))
                reload(
                    VirtualKeysInfo(
                        DEFAULT_TERMINAL_VIRTUAL_KEYS,
                        "",
                        VirtualKeysConstants.CONTROL_CHARS_ALIASES,
                    ),
                )
            }
        },
        update = { view ->
            view.setButtonTextColor(buttonTextColor)
            view.setVirtualKeysViewClient(VirtualKeysListener(session))
        },
    )
}
