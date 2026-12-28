package com.zerostudio.idea.terminal.ui.screens.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.ui.RuntimeEmbeddedTerminalView

/** Reusable Screen; no Activity, Fragment, Service Binder or NavController dependency. */
@Composable
fun TerminalApplicationScreen(
    viewModel: TerminalApplicationViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Terminal", style = MaterialTheme.typography.headlineSmall)
            val session = state.session
            if (session != null) {
                Text(
                    text = state.selectedRootfs?.let {
                        "${it.distribution} ${it.release} · ${it.architecture}"
                    }.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                )
                RuntimeEmbeddedTerminalView(
                    session = session,
                    client = viewModel.terminalClientForScreen(),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            } else if (state.loading) {
                Spacer(Modifier.weight(1f))
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.weight(1f))
            } else {
                RootfsSelector(
                    items = state.rootfsItems,
                    selectedId = state.selectedRootfsId,
                    enabled = !state.starting,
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
                Button(
                    onClick = viewModel::startSession,
                    enabled = state.selectedRootfs != null && !state.starting &&
                        (!state.requiresRootConsent || state.rootAccessConfirmed),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.starting) CircularProgressIndicator() else Text("Start Linux shell")
                }
                state.exitStatus?.let { Text("Shell exited with status $it") }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
                    text = { Text("${item.distribution} ${item.release} · ${item.backendId}") },
                    onClick = {
                        expanded = false
                        onSelected(item.rootfsId)
                    },
                )
            }
        }
    }
}
