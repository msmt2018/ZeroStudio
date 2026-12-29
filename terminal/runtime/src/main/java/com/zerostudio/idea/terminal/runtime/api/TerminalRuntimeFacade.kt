package com.zerostudio.idea.terminal.runtime.api

import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendDescriptor
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import kotlinx.coroutines.flow.Flow

data class RootfsQuery(
    val distribution: String? = null,
    val release: String? = null,
    val architecture: String? = null,
    val includeUnverified: Boolean = false,
)

data class RootfsLeaseRequest(
    val rootfsId: RootfsId,
    val ownerId: RuntimeClientId,
    val purpose: String,
    val exclusive: Boolean = false,
)

interface RuntimeDeploymentApi {
    suspend fun start(request: RuntimeDeploymentRequest): DeploymentTaskId
    suspend fun cancel(taskId: DeploymentTaskId)
    suspend fun recover(): List<DeploymentSnapshot>
    fun observe(taskId: DeploymentTaskId): Flow<DeploymentSnapshot>
}

data class RuntimeDeploymentRequest(
    val rootfsId: RootfsId,
    val distribution: String,
    val release: String,
    val architecture: String,
    val archiveUrl: String,
    val checksumUrl: String? = null,
    val expectedSha256: String? = null,
    val backendId: String = "proot",
    val replaceExisting: Boolean = false,
    val rootAccessConfirmed: Boolean = false,
    val labels: Map<String, String> = emptyMap(),
) {
    init {
        require(distribution.isNotBlank() && release.isNotBlank() && architecture.isNotBlank())
        require(archiveUrl.startsWith("https://"))
        require(expectedSha256 == null || expectedSha256.matches(Regex("[A-Fa-f0-9]{64}")))
        require(checksumUrl == null || checksumUrl.startsWith("https://", ignoreCase = true))
        require(TerminalBackendId.fromPersistedValue(backendId) != null) { "Unsupported terminal backend: $backendId" }
        require(!backendId.equals("chroot", ignoreCase = true) || rootAccessConfirmed) {
            "Chroot deployment requires explicit root access confirmation"
        }
    }
}

interface RuntimeRootfsApi {
    suspend fun discover(query: RootfsQuery = RootfsQuery()): List<InstalledRootfs>
    suspend fun register(rootfs: InstalledRootfs)
    suspend fun inspect(rootfsId: RootfsId): InstalledRootfs?
    suspend fun acquireLease(request: RootfsLeaseRequest): RuntimeRootfsLease
    suspend fun releaseLease(leaseId: String)
    suspend fun repair(rootfsId: RootfsId): InstalledRootfs
    suspend fun remove(rootfsId: RootfsId)
}

interface RuntimeRootfsLease {
    val leaseId: String
    val rootfs: InstalledRootfs
    val exclusive: Boolean
    suspend fun release()
}

interface RuntimeBackendApi {
    suspend fun discover(): List<TerminalBackendDescriptor>
    suspend fun capabilities(backendId: String, rootfsId: RootfsId? = null): RuntimeShellCapabilities
    suspend fun preflight(backendId: String, rootfsId: RootfsId): RuntimeBackendPreflight
    suspend fun authorize(backendId: String, rootfsId: RootfsId, clientId: RuntimeClientId): RuntimeBackendAuthorization
    suspend fun launch(
        request: RuntimeSessionRequest,
        authorization: RuntimeBackendAuthorization? = null,
    ): RuntimeSessionHandle
    suspend fun stop(sessionId: RuntimeSessionId)
    suspend fun cleanup(sessionId: RuntimeSessionId)
    suspend fun recover(): List<RuntimeSessionSnapshot>
    suspend fun switch(sessionId: RuntimeSessionId, targetBackendId: String): RuntimeSessionHandle
}

data class RuntimeBackendPreflight(
    val backendId: String,
    val available: Boolean,
    val requiresAuthorization: Boolean,
    val blockers: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

data class RuntimeBackendAuthorization(
    val backendId: String,
    val authorized: Boolean,
    val authorizationToken: String? = null,
    val expiresAtEpochMillis: Long? = null,
)

interface TerminalRuntimeFacade {
    val deployment: RuntimeDeploymentApi
    val rootfs: RuntimeRootfsApi
    val backend: RuntimeBackendApi
    val sessions: RuntimeSessionManager
    val pty: RuntimePtyController
    val commands: RuntimeCommandExecutor
    val shell: RuntimeShellService
}
