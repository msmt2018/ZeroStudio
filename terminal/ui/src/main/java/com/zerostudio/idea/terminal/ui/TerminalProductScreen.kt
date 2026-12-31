package com.zerostudio.idea.terminal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.terminal.emulator.adapter.RuntimeTerminalViewClient
import com.zerostudio.idea.terminal.terminal.TerminalColors
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TextStyle
import com.zerostudio.idea.terminal.view.TerminalView

@Composable
fun TerminalProductScreen(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    initialRootfsId: String? = null,
    initialBackendId: String? = null,
    autoStartSession: Boolean = false,
    rootAccessConfirmed: Boolean = false,
) {
    val context = LocalContext.current
    val controller = remember(context) { TerminalUiController(context) }
    val state by controller.state.collectAsState()
    var didAutoStartSession by remember(controller) { mutableStateOf(false) }

    LaunchedEffect(autoStartSession, state.isLoading, state.sessions.size, state.isStartingSession) {
        if (
            autoStartSession &&
            !state.isLoading &&
            state.sessions.isEmpty() &&
            !state.isStartingSession &&
            !didAutoStartSession
        ) {
            didAutoStartSession = true
            controller.startSession()
        }
    }

    DisposableEffect(controller, initialRootfsId, initialBackendId, autoStartSession, rootAccessConfirmed) {
        controller.load(
            initialRootfsId = initialRootfsId,
            initialBackendId = initialBackendId,
            autoStartSession = autoStartSession,
            rootAccessConfirmed = rootAccessConfirmed,
        )
        onDispose { controller.close() }
    }

    var showRootConsent by remember { mutableStateOf(false) }
    val selectedSession = state.selectedSession
    fun requestNewSession() {
        if (state.selectedBackendId == "chroot") showRootConsent = true
        else controller.newSession()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { event ->
                val ctrl = event.isCtrlPressed
                val shift = event.isShiftPressed
                when {
                    ctrl && shift && event.key == Key.N -> {
                        requestNewSession()
                        true
                    }
                    ctrl && shift && event.key == Key.W -> {
                        selectedSession?.let { controller.closeSession(it.id) }
                        true
                    }
                    ctrl && event.key == Key.Tab -> {
                        controller.selectAdjacentSession(if (shift) -1 else 1)
                        true
                    }
                    ctrl && event.key == Key.C && selectedSession != null -> {
                        sendBytes(selectedSession.attachment.terminalSession, byteArrayOf(0x03))
                        true
                    }
                    ctrl && event.key == Key.D && selectedSession != null -> {
                        sendBytes(selectedSession.attachment.terminalSession, byteArrayOf(0x04))
                        true
                    }
                    ctrl && event.key == Key.L && selectedSession != null -> {
                        sendBytes(selectedSession.attachment.terminalSession, byteArrayOf(0x0c))
                        true
                    }
                    else -> false
                }
            },
    ) {
        TerminalHeader(
            onBack = onBack,
            sessionCount = state.sessions.size,
            onNewSession = { requestNewSession() },
        )

        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            selectedSession != null -> {
                SessionTabs(
                    sessions = state.sessions,
                    selectedId = selectedSession.id,
                    onSelect = controller::selectSession,
                    onClose = controller::closeSession,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        RootfsDropdown(
                            label = "New session Rootfs",
                            values = state.installedRootfs.map {
                                it.rootfsId to "${it.distribution} ${it.release} · ${it.architecture}"
                            },
                            selected = state.selectedRootfsId,
                            onSelected = controller::selectInstalledRootfs,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        BackendDropdown(
                            values = state.backends,
                            selected = state.selectedBackendId,
                            onSelected = controller::selectBackend,
                        )
                    }
                }
                TerminalEmulatorSurface(
                    session = selectedSession.attachment.terminalSession,
                    viewClient = selectedSession.viewClient,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                TerminalVirtualKeyRow(
                    session = selectedSession.attachment.terminalSession,
                    viewClient = selectedSession.viewClient,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${selectedSession.label} · PID ${selectedSession.attachment.processId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { controller.closeSession(selectedSession.id) }) {
                        Text("Close session")
                    }
                }
            }
            else -> {
                TerminalSetupPanel(
                    state = state,
                    controller = controller,
                    onStart = {
                        if (state.selectedBackendId == "chroot") showRootConsent = true
                        else controller.startSession()
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }

        state.error?.let {
            Text(
                it,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        state.lastExitCode?.let {
            Text(
                "Last session exit status: $it",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }

    if (showRootConsent) {
        AlertDialog(
            onDismissRequest = { showRootConsent = false },
            title = { Text("Enable Chroot root access?") },
            text = {
                Text(
                    "Chroot requests UID 0 through the installed root manager and creates a private mount namespace. " +
                        "It can access privileged host resources. Continue only if you trust this Rootfs.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRootConsent = false
                        controller.startSession(rootAccessConfirmed = true)
                    },
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showRootConsent = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun TerminalHeader(
    onBack: (() -> Unit)?,
    sessionCount: Int,
    onNewSession: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) TextButton(onClick = onBack) { Text("Back") }
        Column(Modifier.weight(1f)) {
            Text("Linux Terminal", style = MaterialTheme.typography.titleLarge)
            Text(
                if (sessionCount == 0) "Runtime-backed terminal" else "$sessionCount active session(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onNewSession, enabled = sessionCount > 0) {
            Text("New session")
        }
    }
}

@Composable
private fun SessionTabs(
    sessions: List<TerminalUiSession>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        sessions.forEach { session ->
            val selected = session.id == selectedId
            Surface(
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    TextButton(onClick = { onSelect(session.id) }) {
                        Text(session.label, color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { onClose(session.id) }) { Text("×") }
                }
            }
        }
    }
}

@Composable
private fun TerminalSetupPanel(
    state: TerminalUiState,
    controller: TerminalUiController,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Installed Linux systems", style = MaterialTheme.typography.titleMedium)
        if (state.installedRootfs.isEmpty()) {
            Text(
                "No verified Rootfs is installed. Select an image below and complete the deployment before starting Linux.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            RootfsDropdown(
                label = "Installed Rootfs",
                values = state.installedRootfs.map {
                    it.rootfsId to "${it.distribution} ${it.release} · ${it.architecture}"
                },
                selected = state.selectedRootfsId,
                onSelected = controller::selectInstalledRootfs,
            )
            BackendDropdown(
                values = state.backends,
                selected = state.selectedBackendId,
                onSelected = controller::selectBackend,
            )
            Button(
                onClick = onStart,
                enabled = !state.isStartingSession && state.selectedRootfsId != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isStartingSession) CircularProgressIndicator()
                else Text("Start Linux session")
            }
        }

        Spacer(Modifier.height(4.dp))
        Text("Install a Linux distribution", style = MaterialTheme.typography.titleMedium)
        if (state.installOptions.isEmpty()) {
            Text(
                "No Rootfs archive matching this device ABI was found in the bundled catalog.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            RootfsDropdown(
                label = "Available image",
                values = state.installOptions.map { option ->
                    option.rootfsId to (option.title + if (option.recommended) " · Recommended" else "")
                },
                selected = state.selectedInstallRootfsId,
                onSelected = controller::selectInstallOption,
            )
            Button(
                onClick = controller::installSelectedRootfs,
                enabled = state.selectedInstallRootfsId != null && !state.activeDeployment,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Download and install Linux") }
        }

        state.deployment?.let { deployment ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Deployment · ${deployment.phase}", style = MaterialTheme.typography.titleSmall)
                    Text(deployment.message, style = MaterialTheme.typography.bodySmall)
                    deployment.progress?.percentage?.let { progress ->
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("$progress%", style = MaterialTheme.typography.labelSmall)
                    } ?: if (deployment.isActive) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        Unit
                    }
                    if (deployment.logs.isNotEmpty()) {
                        Text(
                            "Deployment logs · long-press to select and copy",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SelectionContainer {
                            Text(
                                text = deployment.logs.joinToString("\n"),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (deployment.isActive) {
                        TextButton(onClick = controller::cancelDeployment) { Text("Cancel deployment") }
                    }
                    if (deployment.phase == com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase.FAILED) {
                        Text(
                            "${deployment.errorCode.orEmpty()}: ${deployment.errorMessage.orEmpty()}",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RootfsDropdown(
    label: String,
    values: List<Pair<String, String>>,
    selected: String?,
    onSelected: (String) -> Unit,
) {
    var expanded by remember(label) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        OutlinedButton(
            onClick = { expanded = true },
            enabled = values.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(values.firstOrNull { it.first == selected }?.second ?: "Select")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { (id, title) ->
                DropdownMenuItem(
                    text = { Text(title) },
                    onClick = {
                        expanded = false
                        onSelected(id)
                    },
                )
            }
        }
    }
}

@Composable
private fun BackendDropdown(
    values: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Execution backend", style = MaterialTheme.typography.labelMedium)
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected.uppercase())
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { backend ->
                DropdownMenuItem(
                    text = { Text(backend.uppercase()) },
                    onClick = {
                        expanded = false
                        onSelected(backend)
                    },
                )
            }
        }
    }
}

@Composable
private fun TerminalEmulatorSurface(
    session: TerminalSession,
    viewClient: RuntimeTerminalViewClient,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val textSize = 13
    AndroidView(
        modifier = modifier
            .background(colors.surface)
            .focusable(),
        factory = { viewContext ->
            TerminalView(viewContext, null).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                setTextSize(textSize)
                setBackgroundColor(colors.surface.toArgb())
                viewClient.attach(this, session)
                onScreenUpdated()
                applyTerminalTheme(
                    background = colors.surface.toArgb(),
                    foreground = colors.onSurface.toArgb(),
                    primary = colors.primary.toArgb(),
                    secondary = colors.secondary.toArgb(),
                    tertiary = colors.tertiary.toArgb(),
                    error = colors.error.toArgb(),
                    surfaceVariant = colors.surfaceVariant.toArgb(),
                )
                mEmulator?.mColors?.reset()
            }
        },
        update = { view ->
            view.setBackgroundColor(colors.surface.toArgb())
            viewClient.attach(view, session)
            view.onScreenUpdated()
            applyTerminalTheme(
                background = colors.surface.toArgb(),
                foreground = colors.onSurface.toArgb(),
                primary = colors.primary.toArgb(),
                secondary = colors.secondary.toArgb(),
                tertiary = colors.tertiary.toArgb(),
                error = colors.error.toArgb(),
                surfaceVariant = colors.surfaceVariant.toArgb(),
            )
            view.mEmulator?.mColors?.reset()
        },
    )
    DisposableEffect(viewClient, session) {
        onDispose { viewClient.detachFromCurrentView() }
    }
}

private fun applyTerminalTheme(
    background: Int,
    foreground: Int,
    primary: Int,
    secondary: Int,
    tertiary: Int,
    error: Int,
    surfaceVariant: Int,
) {
    val defaults = TerminalColors.COLOR_SCHEME.mDefaultColors
    val ansi = intArrayOf(
        background, error, tertiary, secondary, primary, tertiary, secondary, foreground,
        surfaceVariant, error, tertiary, secondary, primary, tertiary, secondary, foreground,
    )
    ansi.copyInto(defaults, destinationOffset = 0)
    defaults[TextStyle.COLOR_INDEX_BACKGROUND] = background
    defaults[TextStyle.COLOR_INDEX_FOREGROUND] = foreground
    TerminalColors.COLOR_SCHEME.setCursorColorForBackground()
}

private fun sendBytes(session: TerminalSession, bytes: ByteArray) {
    session.write(bytes, 0, bytes.size)
}
