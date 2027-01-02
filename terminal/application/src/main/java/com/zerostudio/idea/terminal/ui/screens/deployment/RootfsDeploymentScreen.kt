package com.zerostudio.idea.terminal.ui.screens.deployment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import kotlinx.coroutines.flow.collect

@Composable
fun RootfsDeploymentScreen(
    viewModel: RootfsDeploymentViewModel,
    onBack: () -> Unit,
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            if (effect == RootfsDeploymentEffect.Completed) onCompleted()
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Install Linux Rootfs", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onBack) {
                    Text("Back")
                }
            }

            if (state.loadingCatalog) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else {
                CatalogDropdown(
                    label = "Source",
                    selected = state.sources.firstOrNull { it.id == state.selectedSourceId }?.title
                        ?: "No source available",
                    enabled = !state.isDeploying && state.sources.isNotEmpty(),
                    values = state.sources.map { it.id to it.title },
                    onSelected = viewModel::selectSource,
                )
                CatalogDropdown(
                    label = "Distribution / release / profile",
                    selected = state.selectedVersion?.let {
                        "${it.distribution} ${it.releaseLabel} · ${it.profile} · ${it.architecture}"
                    } ?: "No compatible release",
                    enabled = !state.isDeploying && state.versions.isNotEmpty(),
                    values = state.versions.map {
                        it.key to "${it.distribution} ${it.releaseLabel} · ${it.profile} · ${it.architecture}"
                    },
                    onSelected = viewModel::selectVersion,
                )
                CatalogDropdown(
                    label = "Archive build",
                    selected = state.selectedBuild?.let { "${it.name} · ${it.size ?: "size unknown"}" }
                        ?: "No archive available",
                    enabled = !state.isDeploying && (state.selectedVersion?.builds?.size ?: 0) > 1,
                    values = state.selectedVersion?.builds.orEmpty().map {
                        it.url to "${it.name} · ${it.size ?: "size unknown"}"
                    },
                    onSelected = viewModel::selectBuild,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Execution backend", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = state.backendId.equals("proot", ignoreCase = true),
                            onClick = { viewModel.selectBackend("proot") },
                            enabled = !state.isDeploying,
                            label = { Text("PRoot") },
                        )
                        FilterChip(
                            selected = state.backendId.equals("proroot", ignoreCase = true),
                            onClick = { viewModel.selectBackend("proroot") },
                            enabled = !state.isDeploying,
                            label = { Text("PRORoot") },
                        )
                        FilterChip(
                            selected = state.backendId.equals("chroot", ignoreCase = true),
                            onClick = { viewModel.selectBackend("chroot") },
                            enabled = !state.isDeploying,
                            label = { Text("Chroot") },
                        )
                    }
                    Text(
                        when (state.backendId.lowercase()) {
                            "proroot" -> "PRORoot backend. Uses the configured PRORoot runtime."
                            "chroot" -> "Chroot backend. Requires working root access on this device."
                            else -> "PRoot backend. Runs without requiring device root access."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.backendId == "chroot") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = state.rootAccessConfirmed,
                            onCheckedChange = viewModel::setRootAccessConfirmed,
                            enabled = !state.isDeploying,
                        )
                        Text(
                            "I understand Chroot requires root privileges and can modify the host system.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(
                    "Archive URL: ${state.selectedBuild?.url.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.selectedBuild?.lastModified?.let {
                    Text("Last modified: $it", style = MaterialTheme.typography.labelSmall)
                }
                if (state.isDeploying) {
                    Text(
                        "Deployment continues in the background if you leave this screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DeploymentProgressPanel(state.snapshot)
                    OutlinedButton(
                        onClick = viewModel::cancelDeployment,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancel deployment")
                    }
                } else {
                    Button(
                        onClick = viewModel::startDeployment,
                        enabled = state.selectedBuild != null &&
                            (!state.backendId.equals("chroot", true) || state.rootAccessConfirmed),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.snapshot?.phase == com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase.FAILED ||
                            state.snapshot?.phase == com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase.CANCELLED
                        ) "Retry installation" else "Download and install Rootfs")
                    }
                }
            }

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }

            Text("Deployment log", style = MaterialTheme.typography.titleSmall)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 112.dp, max = 260.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
            ) {
                val logText = state.snapshot?.logs
                    ?.takeLast(200)
                    ?.joinToString("\n")
                    ?.takeIf(String::isNotBlank)
                    ?: "Download and installation output will appear here."
                Text(
                    logText,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CatalogDropdown(
    label: String,
    selected: String,
    enabled: Boolean,
    values: List<Pair<String, String>>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember(label) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(selected, maxLines = 2)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { (key, title) ->
                DropdownMenuItem(
                    text = { Text(title) },
                    onClick = {
                        expanded = false
                        onSelected(key)
                    },
                )
            }
        }
    }
}

@Composable
private fun DeploymentProgressPanel(snapshot: DeploymentSnapshot?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            snapshot?.phase?.name?.replace('_', ' ') ?: "Starting deployment",
            style = MaterialTheme.typography.titleMedium,
        )
        snapshot?.message?.takeIf(String::isNotBlank)?.let { Text(it) }
        val percentage = snapshot?.progress?.percentage
        if (percentage != null) {
            LinearProgressIndicator(
                progress = { percentage / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("$percentage%")
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        snapshot?.progress?.let { progress ->
            if (progress.completedBytes != null && progress.totalBytes != null) {
                Text(
                    "${progress.completedBytes} / ${progress.totalBytes} bytes",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        snapshot?.errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
}
