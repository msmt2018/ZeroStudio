package com.zerostudio.idea.terminal.ui.screens.terminal

import android.graphics.BitmapFactory
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import com.zerostudio.idea.terminal.ui.screens.settings.LayoutMode
import com.zerostudio.idea.terminal.ui.screens.settings.ShellType
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.zerostudio.idea.terminal.ui.components.SessionTabBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.terminal.ui.screens.settings.TerminalSettingsViewModel
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysConstants
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysInfo
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysListener
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysView
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.ui.RuntimeEmbeddedTerminalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reusable terminal page. The host does not need to be an Activity and the Screen
 * has no dependency on a legacy Service Binder or the legacy terminal MainActivity.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TerminalApplicationScreen(
    viewModel: TerminalApplicationViewModel,
    settingsViewModel: TerminalSettingsViewModel,
    onOpenSettings: () -> Unit = {},
    onOpenDeployment: () -> Unit = {},
    onExitRequested: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val settings by settingsViewModel.state.collectAsState()
    val context = LocalContext.current
    val backgroundImage by produceState<ImageBitmap?>(null, settings.customBackgroundName) {
        value = withContext(Dispatchers.IO) {
            val imageFile = File(context.filesDir, "background")
            if (imageFile.isFile && imageFile.canRead()) {
                try {
                    decodeTerminalBackground(imageFile)
                } catch (_: Exception) {
                    null
                }
            } else null
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            if (effect == TerminalUiEffect.ExitRequested) onExitRequested()
        }
    }
    var renameSessionId by remember { mutableStateOf<String?>(null) }
    var renameSessionTitle by remember { mutableStateOf("") }
    val configuration = LocalConfiguration.current
    val isTabBarLayout = settings.layoutMode == LayoutMode.TAB_BAR
    val showToolbar = settings.toolbar &&
        (configuration.orientation != Configuration.ORIENTATION_LANDSCAPE || settings.toolbarInHorizontal)
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()

    BackHandler(enabled = !isTabBarLayout && drawerState.isOpen) {
        drawerScope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !isTabBarLayout && (drawerState.isOpen || !showToolbar),
        drawerContent = {
            if (!isTabBarLayout) {
                ModalDrawerSheet {
                    Column(Modifier.fillMaxHeight()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Sessions", style = MaterialTheme.typography.titleLarge)
                            Row {
                                IconButton(
                                    onClick = {
                                        drawerScope.launch { drawerState.close() }
                                        onOpenSettings()
                                    },
                                ) {
                                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                                }
                                IconButton(
                                    onClick = {
                                        viewModel.startSession()
                                        drawerScope.launch { drawerState.close() }
                                    },
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "New session")
                                }
                            }
                        }
                        LazyColumn {
                            itemsIndexed(state.sessions, key = { _, session -> session.id }) { index, session ->
                                val selected = session.id == state.selectedSessionId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.secondaryContainer
                                            else Color.Transparent,
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                viewModel.selectSession(session.id)
                                                drawerScope.launch { drawerState.close() }
                                            },
                                            onLongClick = {
                                                renameSessionId = session.id
                                                renameSessionTitle = session.title
                                            },
                                        )
                                        .padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${index + 1}. ${session.title}",
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    IconButton(onClick = { viewModel.closeSession(session.id) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Close session")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                ModalDrawerSheet {}
            }
        },
    ) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(Modifier.fillMaxSize()) {
            backgroundImage?.let { image ->
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(settings.wallTransparency),
                )
            }
            Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isTabBarLayout) {
                SessionTabBar(
                    sessions = state.sessions.map { it.id },
                    currentSessionId = state.selectedSessionId.orEmpty(),
                    getDisplayTitle = { id -> state.sessions.firstOrNull { it.id == id }?.title.orEmpty() },
                    getWorkingMode = { null },
                    onSelectSession = viewModel::selectSession,
                    onCloseSession = viewModel::closeSession,
                    onAddSession = viewModel::startSession,
                    onRenameSession = { id ->
                        renameSessionId = id
                        renameSessionTitle = state.sessions.firstOrNull { it.id == id }?.title.orEmpty()
                    },
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (showToolbar) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                    title = {
                        Column {
                            Text("Termix")
                            state.selectedSession?.let { session ->
                                Text(
                                    session.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { drawerScope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Open sessions")
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::startSession) {
                            Icon(Icons.Default.Add, contentDescription = "New session")
                        }
                    },
                )
            }

            RootfsSelector(
                items = state.rootfsItems,
                selectedId = state.selectedRootfsId,
                enabled = !state.starting && !state.loading,
                onSelected = viewModel::selectRootfs,
            )

            if (state.selectedRootfs != null &&
                !state.selectedRootfs!!.backendId.equals("chroot", ignoreCase = true)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Run as root inside Linux")
                        Text(
                            "Guest-only root mode. This does not grant Android device root.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.rootMode,
                        onCheckedChange = viewModel::setRootMode,
                        enabled = !state.starting && !state.loading,
                    )
                }
            }

            DefaultShellSelector(
                selectedShell = settings.defaultShell,
                enabled = !state.starting && !state.loading,
                onSelected = settingsViewModel::setDefaultShell,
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

            if (state.sessions.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onOpenSettings) { Text("Settings") }
                    TextButton(onClick = onOpenDeployment) { Text("Install Rootfs") }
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
                        fontSizeDp = settings.terminalFontSize.toFloat(),
                        customFontName = settings.customFontName,
                        backgroundImageVisible = backgroundImage != null,
                        client = selectedSession.client,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    if (settings.virtualKeys) {
                        TerminalVirtualKeys(selectedSession.session, selectedSession.client, settings.blackTextColor)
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
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "No verified Rootfs is installed. Install a Linux environment to start the terminal.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onOpenDeployment,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Install Linux Rootfs")
                            }
                        }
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
    }
    val renameId = renameSessionId
    if (renameId != null) {
        AlertDialog(
            onDismissRequest = { renameSessionId = null },
            title = { Text("Rename session") },
            text = {
                OutlinedTextField(
                    value = renameSessionTitle,
                    onValueChange = { renameSessionTitle = it.take(64) },
                    singleLine = true,
                    label = { Text("Session name") },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameSession(renameId, renameSessionTitle)
                        renameSessionId = null
                    },
                    enabled = renameSessionTitle.isNotBlank(),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameSessionId = null }) {
                    Text("Cancel")
                }
            },
        )
    }

}

private fun decodeTerminalBackground(file: File): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while ((bounds.outWidth.toLong() / sampleSize) * (bounds.outHeight.toLong() / sampleSize) > 4_194_304L) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
}

@Composable
private fun DefaultShellSelector(
    selectedShell: Int,
    enabled: Boolean,
    onSelected: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = when (selectedShell) {
        ShellType.ASH -> "Ash"
        ShellType.ZSH -> "Zsh"
        else -> "Bash"
    }
    Column {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Default shell: $selectedLabel")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(
                ShellType.BASH to "Bash",
                ShellType.ASH to "Ash",
                ShellType.ZSH to "Zsh",
            ).forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelected(value)
                    },
                )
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

private val DEFAULT_TERMINAL_VIRTUAL_KEYS = """
[
  [
    "ESC",
    {
      "key": "/",
      "popup": "\\"
    },
    {
      "key": "-",
      "popup": "|"
    },
    "HOME",
    "UP",
    "END",
    "PGUP"
  ],
  [
    "TAB",
    "CTRL",
    "ALT",
    "LEFT",
    "DOWN",
    "RIGHT",
    "PGDN"
  ]
]
""".trimIndent()

@Composable
private fun TerminalVirtualKeys(
    session: TerminalSession,
    client: com.zerostudio.idea.terminal.runtime.ui.RuntimeEmbeddedTerminalClient,
    blackTextColor: Boolean,
) {
    val buttonTextColor = (if (blackTextColor) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White).toArgb()
    val buttonActiveTextColor = MaterialTheme.colorScheme.onPrimaryContainer.toArgb()
    val buttonBackgroundColor = MaterialTheme.colorScheme.surfaceContainer.toArgb()
    val buttonActiveBackgroundColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
    AndroidView(
        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp, max = 88.dp),
        factory = { context ->
            VirtualKeysView(context, null).apply {
                setButtonTextColor(buttonTextColor)
                setButtonActiveTextColor(buttonActiveTextColor)
                setButtonBackgroundColor(buttonBackgroundColor)
                setButtonActiveBackgroundColor(buttonActiveBackgroundColor)
                setVirtualKeysViewClient(VirtualKeysListener(session))
                client.attachVirtualKeys(this)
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
            view.setButtonActiveTextColor(buttonActiveTextColor)
            view.setButtonBackgroundColor(buttonBackgroundColor)
            view.setButtonActiveBackgroundColor(buttonActiveBackgroundColor)
            view.setVirtualKeysViewClient(VirtualKeysListener(session))
            client.attachVirtualKeys(view)
        },
    )
    androidx.compose.runtime.DisposableEffect(client) {
        onDispose { client.attachVirtualKeys(null) }
    }
}
