package com.zerostudio.idea.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.ui.components.terminal.RuntimeEmbeddedTerminalClient
import com.zerostudio.idea.ui.components.terminal.RuntimeEmbeddedTerminalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Regular terminal entry point. Runtime service owns processes, PTYs and Rootfs leases. */
class TerminalRuntimeActivity : ComponentActivity() {
    private var rootfsItems by mutableStateOf<List<InstalledRootfs>>(emptyList())
    private var selectedRootfs by mutableStateOf<InstalledRootfs?>(null)
    private var activeSession by mutableStateOf<TerminalSession?>(null)
    private var loading by mutableStateOf(true)
    private var starting by mutableStateOf(false)
    private var rootConsent by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var exitStatus by mutableStateOf<Int?>(null)
    private lateinit var client: RuntimeEmbeddedTerminalClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = RuntimeEmbeddedTerminalClient(applicationContext) { code ->
            runOnUiThread {
                activeSession = null
                exitStatus = code
            }
        }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    TerminalRuntimeContent(
                        rootfsItems = rootfsItems,
                        selectedRootfs = selectedRootfs,
                        session = activeSession,
                        client = client,
                        loading = loading,
                        starting = starting,
                        rootConsent = rootConsent,
                        error = error,
                        exitStatus = exitStatus,
                        onSelectRootfs = {
                            selectedRootfs = it
                            rootConsent = false
                            error = null
                        },
                        onRootConsent = { rootConsent = it },
                        onStart = ::startSession,
                    )
                }
            }
        }
        lifecycleScope.launch {
            loading = true
            try {
                val entries = withContext(Dispatchers.IO) {
                    RootfsRegistry(applicationContext).listInstalled()
                }
                rootfsItems = entries
                selectedRootfs = entries.firstOrNull()
                if (entries.isEmpty()) error = "No verified Rootfs is installed. Complete Rootfs setup in onboarding."
            } catch (failure: Throwable) {
                error = failure.message ?: "Unable to read the Runtime Rootfs registry"
            } finally {
                loading = false
            }
        }
    }

    private fun startSession() {
        val rootfs = selectedRootfs ?: return
        val needsRoot = rootfs.backendId.equals("chroot", ignoreCase = true)
        if (needsRoot && !rootConsent) {
            error = "Chroot root-access consent is required."
            return
        }
        if (starting || activeSession != null) return
        lifecycleScope.launch {
            starting = true
            error = null
            exitStatus = null
            try {
                activeSession = client.startSession(
                    rootfsId = rootfs.rootfsId,
                    backendId = rootfs.backendId,
                    rootAccessConfirmed = needsRoot && rootConsent,
                    environment = emptyMap(),
                    workingDirectory = "/",
                )
            } catch (failure: Throwable) {
                error = failure.message ?: "Unable to start the Runtime terminal session"
            } finally {
                starting = false
            }
        }
    }

    override fun onDestroy() {
        if (::client.isInitialized) client.close()
        super.onDestroy()
    }
}

@Composable
private fun TerminalRuntimeContent(
    rootfsItems: List<InstalledRootfs>,
    selectedRootfs: InstalledRootfs?,
    session: TerminalSession?,
    client: RuntimeEmbeddedTerminalClient,
    loading: Boolean,
    starting: Boolean,
    rootConsent: Boolean,
    error: String?,
    exitStatus: Int?,
    onSelectRootfs: (InstalledRootfs) -> Unit,
    onRootConsent: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Terminal", style = MaterialTheme.typography.headlineSmall)
        if (session != null) {
            Text(
                "${selectedRootfs?.distribution.orEmpty()} ${selectedRootfs?.release.orEmpty()}",
                style = MaterialTheme.typography.titleSmall,
            )
            RuntimeEmbeddedTerminalView(session, client, Modifier.fillMaxWidth().weight(1f))
        } else if (loading) {
            CircularProgressIndicator()
        } else {
            RootfsMenu(rootfsItems, selectedRootfs, onSelectRootfs)
            if (selectedRootfs?.backendId.equals("chroot", ignoreCase = true)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(rootConsent, onRootConsent)
                    Text(
                        "I understand Chroot requires root access and may modify the host system.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Button(
                onClick = onStart,
                enabled = selectedRootfs != null && !starting &&
                    (!selectedRootfs.backendId.equals("chroot", ignoreCase = true) || rootConsent),
            ) {
                if (starting) CircularProgressIndicator() else Text("Start Linux shell")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            exitStatus?.let { Text("Shell exited with status $it") }
        }
    }
}

@Composable
private fun RootfsMenu(
    items: List<InstalledRootfs>,
    selected: InstalledRootfs?,
    onSelect: (InstalledRootfs) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = items.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(selected?.let {
                "${it.distribution} ${it.release} · ${it.architecture} · ${it.backendId}"
            } ?: "No verified Rootfs installed")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text("${item.distribution} ${item.release} · ${item.backendId}") },
                    onClick = {
                        expanded = false
                        onSelect(item)
                    },
                )
            }
        }
    }
}
