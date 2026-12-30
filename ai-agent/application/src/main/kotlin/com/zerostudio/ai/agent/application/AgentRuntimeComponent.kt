package com.zerostudio.ai.agent.application

import android.content.Context
import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.application.editor.EditorAgentTools
import com.zerostudio.ai.agent.application.editor.EditorDocumentResolver
import com.zerostudio.ai.agent.api.AgentPermissionGate
import com.zerostudio.ai.agent.runtime.AgentPermissionAuditSink
import com.zerostudio.ai.agent.runtime.AgentPermissionProfileStore
import com.zerostudio.ai.agent.runtime.AgentRuntimeRecoveryStartup
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryCoordinatorResult
import com.zerostudio.ai.agent.runtime.DefaultAgentPermissionGate
import com.zerostudio.ai.agent.runtime.DefaultAgentRuntime
import com.zerostudio.ai.agent.runtime.DefaultAgentToolRegistry
import com.zerostudio.ai.agent.runtime.AgentContextSource
import com.zerostudio.ai.agent.runtime.AgentContextAssembly
import com.zerostudio.ai.agent.runtime.AgentContextBudget
import com.zerostudio.ai.chat.context.ChatContextBuilder
import com.zerostudio.ai.agent.runtime.AgentEvidenceCandidate
import com.zerostudio.ai.agent.runtime.AgentEvidencePipeline
import com.zerostudio.ai.agent.planner.AgentEvaluationEvidence
import com.zerostudio.ai.agent.planner.AgentEvaluator
import com.zerostudio.ai.agent.planner.AgentPlanner
import com.zerostudio.ai.agent.planner.ConservativeAgentEvaluator
import com.zerostudio.ai.agent.planner.SingleGoalAgentPlanner
import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.storage.android.AgentRecoveryStorage
import com.zerostudio.ai.agent.storage.android.AgentPermissionStorage
import com.zerostudio.ai.agent.storage.android.AgentPermissionProfileRepository
import com.zerostudio.ai.agent.storage.android.AgentPermissionAuditRepository
import com.zerostudio.ai.agent.storage.android.AgentRunStorage
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.ai.agent.mcp.McpAgentToolBinding
import com.zerostudio.ai.agent.mcp.McpClientManager
import com.zerostudio.ai.agent.mcp.McpCredentialResolver
import com.zerostudio.ai.agent.mcp.McpHttpEndpointPolicy
import com.zerostudio.ai.agent.mcp.McpProtocolConnector
import com.zerostudio.ai.agent.mcp.McpSdkProtocolConnector
import com.zerostudio.ai.agent.mcp.McpServerConfig
import com.zerostudio.ai.agent.mcp.McpStdioCommandPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Inputs owned by the host application. Credentials and provider-specific configuration remain
 * inside the injected ChatModelGateway; the Agent application layer never reads raw secrets.
 */
data class AgentApplicationDependencies(
    val gateway: ChatModelGateway,
    val planner: AgentPlanner = SingleGoalAgentPlanner(),
    val evaluator: AgentEvaluator = ConservativeAgentEvaluator(),
    val evidencePipeline: AgentEvidencePipeline? = null,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val mcpConnector: McpProtocolConnector? = null,
    val mcpCredentialResolver: McpCredentialResolver? = null,
    val mcpStdioCommandPolicy: McpStdioCommandPolicy = McpStdioCommandPolicy { _, _ -> false },
    val mcpHttpEndpointPolicy: McpHttpEndpointPolicy = McpHttpEndpointPolicy { false },
    val mcpResourceContextSelections: List<McpResourceContextSelection> = emptyList(),
    val mcpPromptContextSelections: List<McpPromptContextSelection> = emptyList(),
    val permissionProfiles: AgentPermissionProfileStore? = null,
    val permissionAudit: AgentPermissionAuditSink? = null,
    val tools: List<AgentTool> = emptyList(),
    val editorDocumentResolver: EditorDocumentResolver? = null,
    val contextBudget: AgentContextBudget = AgentContextBudget(),
    val contextTokenEstimator: (String) -> Int = { value -> ChatContextBuilder.estimateTokens(value) },
    val contextSourceProvider: suspend (
        AgentRunRequest,
        List<AgentPlanStep>,
    ) -> List<AgentContextSource> = { _, _ -> emptyList() },
    val evaluationEvidenceProvider: suspend (
        AgentRunRequest,
        List<AgentPlanStep>,
    ) -> List<AgentEvaluationEvidence> = { _, _ -> emptyList() },
    val evidenceCandidateProvider: suspend (
        AgentRunRequest,
        List<AgentPlanStep>,
    ) -> List<AgentEvidenceCandidate> = { _, _ -> emptyList() },
)

/**
 * Session-scoped owner of the Agent runtime, tool registry, and durable Room stores.
 *
 * The host must register every persisted tool adapter before calling
 * [recoverAfterToolRegistration]. Recovery is deliberately not started from Application.onCreate:
 * provider authentication and feature-specific tools may not be ready at that point.
 */
class AgentRuntimeComponent private constructor(
    val runtime: DefaultAgentRuntime,
    val toolRegistry: DefaultAgentToolRegistry,
    private val runStorage: AgentRunStorage,
    private val recoveryStorage: AgentRecoveryStorage,
    private val permissionStorage: AgentPermissionStorage?,
    private val recoveryStartup: AgentRuntimeRecoveryStartup,
    private val mcpManager: McpClientManager?,
    private val mcpBinding: McpAgentToolBinding?,
    private val mcpStateJob: Job?,
) : AutoCloseable {
    val permissionProfiles: AgentPermissionProfileRepository?
        get() = permissionStorage?.profiles

    val permissionAudit: AgentPermissionAuditRepository?
        get() = permissionStorage?.auditRepository

    private val closed = AtomicBoolean(false)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cleanupMutex = Mutex()
    private var cleanupComplete = false
    private val storageClosed = AtomicBoolean(false)

    suspend fun registerTool(tool: AgentTool) {
        check(!closed.get()) { "Agent runtime component is closed" }
        toolRegistry.register(tool)
    }

    suspend fun unregisterTool(toolId: com.zerostudio.ai.agent.api.AgentToolId) {
        check(!closed.get()) { "Agent runtime component is closed" }
        toolRegistry.unregister(toolId)
    }

    /**
     * Call only after provider gateway, permission policy, and all persisted tool adapters are
     * ready. Concurrent calls share one recovery pass; a failed pass can be retried.
     */
    suspend fun recoverAfterToolRegistration(): List<AgentRunRecoveryCoordinatorResult> {
        check(!closed.get()) { "Agent runtime component is closed" }
        return recoveryStartup.recoverAfterToolRegistration()
    }

    /**
     * Non-blocking close request. Durable stores remain open until every runtime child has
     * completed its cancellation/finalization path.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        recoveryStartup.close()
        mcpStateJob?.cancel()
        runtime.close()
        runtime.invokeOnTermination {
            cleanupScope.launch { runCatching { cleanupResources() } }
        }
    }

    /** Waits for active runs and all owned adapters before closing durable storage. */
    suspend fun closeAndJoin() {
        if (closed.compareAndSet(false, true)) {
            recoveryStartup.close()
            mcpStateJob?.cancel()
            runtime.close()
        }
        runtime.closeAndJoin()
        cleanupResources()
    }

    private suspend fun cleanupResources() = cleanupMutex.withLock {
        if (cleanupComplete) return@withLock
        var cleanupFailure: Throwable? = null
        suspend fun attempt(action: suspend () -> Unit) {
            try {
                action()
            } catch (failure: Throwable) {
                if (cleanupFailure == null) cleanupFailure = failure
                else cleanupFailure!!.addSuppressed(failure)
            }
        }
        attempt { mcpStateJob?.cancelAndJoin() }
        attempt { mcpBinding?.unregisterAll() }
        attempt { mcpManager?.closeAndJoin() }
        attempt { toolRegistry.closeAndJoin() }
        try {
            closeStorage()
        } catch (failure: Throwable) {
            if (cleanupFailure == null) cleanupFailure = failure
            else cleanupFailure!!.addSuppressed(failure)
        }
        cleanupComplete = true
        cleanupScope.cancel()
        cleanupFailure?.let { throw it }
    }

    private fun closeStorage() {
        if (!storageClosed.compareAndSet(false, true)) return
        try {
            permissionStorage?.close()
        } finally {
            try {
                recoveryStorage.close()
            } finally {
                runStorage.close()
            }
        }
    }

    companion object {
        /**
         * Creates a fully durable runtime. If initialization fails, already-opened databases are
         * closed before the original failure is rethrown.
         */
        suspend fun create(
            context: Context,
            parentScope: CoroutineScope,
            dependencies: AgentApplicationDependencies,
            runDatabaseName: String = "zerostudio-agent-runs.db",
            recoveryDatabaseName: String = "zerostudio-agent-recovery.db",
            permissionDatabaseName: String = "zerostudio-agent-permissions.db",
        ): AgentRuntimeComponent {
            val appContext = context.applicationContext
            val runStorage = AgentRunStorage.open(appContext, runDatabaseName)
            var recoveryStorage: AgentRecoveryStorage? = null
            var permissionStorage: AgentPermissionStorage? = null
            var runtime: DefaultAgentRuntime? = null
            var recoveryStartup: AgentRuntimeRecoveryStartup? = null
            var mcpManager: McpClientManager? = null
            var mcpBinding: McpAgentToolBinding? = null
            var mcpStateJob: Job? = null
            var registryForCleanup: DefaultAgentToolRegistry? = null
            try {
                val openedRecoveryStorage = AgentRecoveryStorage.open(appContext, recoveryDatabaseName)
                recoveryStorage = openedRecoveryStorage
                val openedPermissionStorage = if (
                    dependencies.permissionProfiles == null || dependencies.permissionAudit == null
                ) {
                    AgentPermissionStorage.open(appContext, permissionDatabaseName)
                } else {
                    null
                }
                permissionStorage = openedPermissionStorage
                val registry = DefaultAgentToolRegistry()
                registryForCleanup = registry
                val initialTools = dependencies.tools +
                    dependencies.editorDocumentResolver?.let { EditorAgentTools(it).all() }.orEmpty()
                initialTools.forEach { tool -> registry.register(tool) }

                if (dependencies.mcpServers.isNotEmpty()) {
                    val credentialResolver = dependencies.mcpCredentialResolver
                        ?: McpCredentialResolver { reference ->
                            throw IllegalStateException(
                                "MCP credential reference requires a host credential resolver: " + reference,
                            )
                        }
                    val connector = dependencies.mcpConnector
                        ?: McpSdkProtocolConnector(
                            credentialResolver = credentialResolver,
                            stdioCommandPolicy = dependencies.mcpStdioCommandPolicy,
                            httpEndpointPolicy = dependencies.mcpHttpEndpointPolicy,
                        )
                    val manager = McpClientManager(
                        connector = connector,
                        parentContext = parentScope.coroutineContext,
                    )
                    mcpManager = manager
                    manager.reconcile(dependencies.mcpServers)
                    val binding = McpAgentToolBinding(manager, registry)
                    mcpBinding = binding
                    manager.state.value.keys.forEach { serverId -> binding.synchronize(serverId) }
                    mcpStateJob = parentScope.launch {
                        var previousSnapshots = manager.state.value
                        manager.state.collect { snapshots ->
                            val removedIds = previousSnapshots.keys - snapshots.keys
                            removedIds.forEach { removedId -> binding.unregisterServer(removedId) }
                            snapshots.forEach { (serverId, snapshot) ->
                                if (previousSnapshots[serverId] != snapshot) {
                                    binding.synchronize(serverId)
                                }
                            }
                            previousSnapshots = snapshots
                        }
                    }
                }
                require(
                    dependencies.mcpResourceContextSelections.isEmpty() &&
                        dependencies.mcpPromptContextSelections.isEmpty() || mcpManager != null,
                ) {
                    "MCP context selections require at least one configured MCP server"
                }
                val mcpContextProvider = mcpManager?.let { manager ->
                    if (dependencies.mcpResourceContextSelections.isEmpty() &&
                        dependencies.mcpPromptContextSelections.isEmpty()
                    ) {
                        null
                    } else {
                        McpAgentContextSourceProvider(
                            manager = manager,
                            resources = dependencies.mcpResourceContextSelections,
                            prompts = dependencies.mcpPromptContextSelections,
                        )
                    }
                }
                val combinedContextSourceProvider: suspend (
                    AgentRunRequest,
                    List<AgentPlanStep>,
                ) -> List<AgentContextSource> = { runRequest, plan ->
                    dependencies.contextSourceProvider(runRequest, plan) +
                        (mcpContextProvider?.load() ?: emptyList())
                }
                val permissionGate: AgentPermissionGate = DefaultAgentPermissionGate(
                    profiles = dependencies.permissionProfiles ?: checkNotNull(openedPermissionStorage).profiles,
                    audit = dependencies.permissionAudit ?: checkNotNull(openedPermissionStorage).audit,
                )
                val createdRuntime = DefaultAgentRuntime(
                    parentScope = parentScope,
                    gateway = dependencies.gateway,
                    tools = registry,
                    permissions = permissionGate,
                    store = runStorage.store,
                    recoveryStore = openedRecoveryStorage.store,
                    contextSourceProvider = combinedContextSourceProvider,
                    contextAssembly = AgentContextAssembly(
                        budget = dependencies.contextBudget,
                        tokenEstimator = dependencies.contextTokenEstimator,
                    ),
                    evaluationEvidenceProvider = dependencies.evaluationEvidenceProvider,
                    evidenceCandidateProvider = dependencies.evidenceCandidateProvider,
                    planner = dependencies.planner,
                    evaluator = dependencies.evaluator,
                    evidencePipeline = dependencies.evidencePipeline,
                )
                runtime = createdRuntime
                val startup = AgentRuntimeRecoveryStartup {
                    createdRuntime.recoverUnfinishedRuns()
                }
                recoveryStartup = startup
                return AgentRuntimeComponent(
                    runtime = createdRuntime,
                    toolRegistry = registry,
                    runStorage = runStorage,
                    recoveryStorage = openedRecoveryStorage,
                    permissionStorage = openedPermissionStorage,
                    recoveryStartup = startup,
                    mcpManager = mcpManager,
                    mcpBinding = mcpBinding,
                    mcpStateJob = mcpStateJob,
                )
            } catch (failure: Throwable) {
                recoveryStartup?.close()
                withContext(NonCancellable) {
                    runtime?.closeAndJoin()
                    mcpStateJob?.cancelAndJoin()
                    runCatching { mcpBinding?.unregisterAll() }
                    runCatching { mcpManager?.closeAndJoin() }
                    runCatching { registryForCleanup?.closeAndJoin() }
                    try {
                        permissionStorage?.close()
                    } finally {
                        try {
                            recoveryStorage?.close()
                        } finally {
                            runStorage.close()
                        }
                    }
                }
                throw failure
            }
        }
    }
}
