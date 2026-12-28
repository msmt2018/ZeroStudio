package com.zerostudio.idea.terminal.ui.screens.deployment

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.terminal.runtime.api.DeploymentTaskId
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentRequest
import com.zerostudio.idea.terminal.runtime.client.TerminalDeploymentClient
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import me.zerostudio.rootfscatalog.RootfsCatalog
import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.RootfsCatalogVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface RootfsDeploymentEffect {
    data object Completed : RootfsDeploymentEffect
}

data class RootfsDeploymentState(
    val loadingCatalog: Boolean = true,
    val sources: List<RootfsCatalog.Source> = emptyList(),
    val selectedSourceId: String? = null,
    val versions: List<RootfsCatalogVersion> = emptyList(),
    val selectedVersionKey: String? = null,
    val selectedBuildUrl: String? = null,
    val backendId: String = "proot",
    val rootAccessConfirmed: Boolean = false,
    val snapshot: DeploymentSnapshot? = null,
    val taskId: String? = null,
    val starting: Boolean = false,
    val error: String? = null,
    val architectureSupported: Boolean = true,
) {
    val selectedVersion: RootfsCatalogVersion?
        get() = versions.firstOrNull { it.key == selectedVersionKey }

    val selectedBuild: RootfsCatalogEntry?
        get() = selectedVersion?.builds?.firstOrNull { it.url == selectedBuildUrl }
            ?: selectedVersion?.latest

    val isDeploying: Boolean
        get() = snapshot?.isActive == true || starting
}

class RootfsDeploymentViewModel(application: Application) : AndroidViewModel(application) {
    private val deploymentClient = TerminalDeploymentClient(application.applicationContext)
    private val _state = MutableStateFlow(RootfsDeploymentState())
    val state: StateFlow<RootfsDeploymentState> = _state.asStateFlow()
    private val _effects = MutableSharedFlow<RootfsDeploymentEffect>(extraBufferCapacity = 1)
    val effects: SharedFlow<RootfsDeploymentEffect> = _effects.asSharedFlow()
    private var observationJob: kotlinx.coroutines.Job? = null
    private var catalogEntries: List<RootfsCatalogEntry> = emptyList()

    init {
        loadCatalog()
        recoverDeployment()
    }

    private fun loadCatalog() {
        viewModelScope.launch {
            _state.update { it.copy(loadingCatalog = true, error = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    RootfsCatalog.load(getApplication())
                }
            }.onSuccess { entries ->
                catalogEntries = entries
                val sources = RootfsCatalog.sources
                val supported = Build.SUPPORTED_ABIS.any { RootfsCatalog.archiveArchitecture(it) != null }
                val preferredSource = sources.firstOrNull { it.id == RootfsCatalog.UBUNTU_WSL_STANDARD }
                    ?: sources.firstOrNull()
                val sourceId = preferredSource?.id
                val versions = sourceId?.let {
                    RootfsCatalog.versions(entries, it, Build.SUPPORTED_ABIS)
                }.orEmpty()
                val version = versions.firstOrNull()
                _state.update {
                    it.copy(
                        loadingCatalog = false,
                        sources = sources,
                        selectedSourceId = sourceId,
                        versions = versions,
                        selectedVersionKey = version?.key,
                        selectedBuildUrl = version?.latest?.url,
                        architectureSupported = supported,
                        error = when {
                            !supported -> "This device ABI is not supported by the bundled Rootfs catalogue."
                            entries.isEmpty() -> "The Rootfs catalogue contains no installable archives."
                            versions.isEmpty() -> "No Rootfs release is available for the selected source and device architecture."
                            else -> null
                        },
                    )
                }
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        loadingCatalog = false,
                        error = failure.message ?: "Unable to load the bundled Rootfs catalogue.",
                    )
                }
            }
        }
    }

    fun selectSource(sourceId: String) {
        if (_state.value.isDeploying) return
        val versions = RootfsCatalog.versions(catalogEntries, sourceId, Build.SUPPORTED_ABIS)
        val version = versions.firstOrNull()
        _state.update {
            it.copy(
                selectedSourceId = sourceId,
                versions = versions,
                selectedVersionKey = version?.key,
                selectedBuildUrl = version?.latest?.url,
                rootAccessConfirmed = false,
                error = if (versions.isEmpty()) "No compatible Rootfs release exists for this source." else null,
            )
        }
    }

    fun selectVersion(versionKey: String) {
        if (_state.value.isDeploying) return
        val version = _state.value.versions.firstOrNull { it.key == versionKey } ?: return
        _state.update {
            it.copy(
                selectedVersionKey = versionKey,
                selectedBuildUrl = version.latest.url,
                error = null,
            )
        }
    }

    fun selectBuild(url: String) {
        if (_state.value.isDeploying) return
        val version = _state.value.selectedVersion ?: return
        if (version.builds.none { it.url == url }) return
        _state.update { it.copy(selectedBuildUrl = url, error = null) }
    }

    fun selectBackend(backendId: String) {
        if (_state.value.isDeploying) return
        if (backendId !in SUPPORTED_BACKENDS) return
        _state.update { it.copy(backendId = backendId, rootAccessConfirmed = false, error = null) }
    }

    fun setRootAccessConfirmed(confirmed: Boolean) {
        _state.update { it.copy(rootAccessConfirmed = confirmed, error = null) }
    }

    fun startDeployment() {
        val current = _state.value
        val artifact = current.selectedBuild ?: return
        if (current.isDeploying || current.loadingCatalog) return
        val requiresRoot = current.backendId == "chroot"
        if (requiresRoot && !current.rootAccessConfirmed) {
            _state.update { it.copy(error = "Chroot deployment requires explicit root-access confirmation.") }
            return
        }
        val rootfsId = RootfsId(
            "rootfs-${artifact.sourceId}-${artifact.release}-${artifact.profile}-${artifact.architecture}"
                .replace(Regex("[^A-Za-z0-9._-]"), "-")
                .take(128),
        )
        val request = runCatching {
            RuntimeDeploymentRequest(
                rootfsId = rootfsId,
                distribution = artifact.distribution,
                release = artifact.release,
                architecture = artifact.architecture,
                archiveUrl = artifact.url,
                expectedSha256 = null,
                backendId = current.backendId,
                rootAccessConfirmed = current.rootAccessConfirmed,
                labels = mapOf(
                    "catalogSource" to artifact.sourceId,
                    "profile" to artifact.profile,
                    "archiveName" to artifact.name,
                ),
            )
        }
        if (request.isFailure) {
            _state.update { it.copy(error = request.exceptionOrNull()?.message ?: "Invalid Rootfs deployment request.") }
            return
        }
        _state.update { it.copy(starting = true, error = null) }
        viewModelScope.launch {
            runCatching { deploymentClient.start(request.getOrThrow()) }
                .onSuccess { taskId ->
                    _state.update { it.copy(starting = false, taskId = taskId.value) }
                    observeTask(taskId)
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            starting = false,
                            error = failure.message ?: "Unable to start Rootfs deployment.",
                        )
                    }
                }
        }
    }

    fun cancelDeployment() {
        val taskId = _state.value.taskId?.let(::DeploymentTaskId) ?: return
        if (!_state.value.isDeploying) return
        viewModelScope.launch {
            runCatching { deploymentClient.cancel(taskId) }
                .onFailure { failure ->
                    _state.update { it.copy(error = failure.message ?: "Unable to cancel deployment.") }
                }
        }
    }

    private fun recoverDeployment() {
        viewModelScope.launch {
            runCatching { deploymentClient.recover() }
                .onSuccess { snapshots ->
                    val snapshot = snapshots.lastOrNull()
                    if (snapshot == null) {
                        deploymentClient.disconnect()
                        return@onSuccess
                    }
                    _state.update {
                        it.copy(snapshot = snapshot, taskId = snapshot.taskId)
                    }
                    val recoveredTaskId = snapshot.taskId
                    if (snapshot.isActive && !recoveredTaskId.isNullOrBlank()) {
                        observeTask(DeploymentTaskId(recoveredTaskId))
                    } else {
                        if (snapshot.phase == DeploymentPhase.COMPLETED) {
                            _effects.tryEmit(RootfsDeploymentEffect.Completed)
                        }
                        deploymentClient.disconnect()
                    }
                }
                .onFailure { failure ->
                    deploymentClient.disconnect()
                    _state.update { it.copy(error = failure.message ?: "Unable to recover deployment status.") }
                }
        }
    }

    private fun observeTask(taskId: DeploymentTaskId) {
        observationJob?.cancel()
        observationJob = viewModelScope.launch {
            runCatching {
                deploymentClient.observe(taskId).collect { snapshot ->
                    _state.update { it.copy(snapshot = snapshot, taskId = snapshot.taskId) }
                    if (snapshot.phase == DeploymentPhase.COMPLETED) {
                        _effects.tryEmit(RootfsDeploymentEffect.Completed)
                    }
                }
            }.onFailure { failure ->
                _state.update { it.copy(error = failure.message ?: "Lost connection to the deployment service.") }
            }
            deploymentClient.disconnect()
        }
    }

    override fun onCleared() {
        observationJob?.cancel()
        deploymentClient.close()
        super.onCleared()
    }

    private companion object {
        val SUPPORTED_BACKENDS = setOf("proot", "proroot", "chroot")
    }
}
