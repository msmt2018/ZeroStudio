package com.zerostudio.ai.agent.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

/**
 * Owns MCP connection lifetimes and exposes protocol operations without leaking SDK types
 * into Agent Core. A concrete connector is responsible for MCP wire transport and handshake.
 */
class McpClientManager(
    private val connector: McpProtocolConnector,
    parentContext: CoroutineContext = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val recovery: McpSessionRecovery = McpSessionRecovery(),
) : AutoCloseable {
    private val scope = CoroutineScope(parentContext + SupervisorJob(parentContext[Job]))
    private val mutex = Mutex()
    private val connections = LinkedHashMap<String, ManagedConnection>()
    private val configs = LinkedHashMap<String, McpServerConfig>()
    private val recoveryJobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()
    private val snapshots = MutableStateFlow<Map<String, McpServerSnapshot>>(emptyMap())
    private val mutableEvents = MutableSharedFlow<McpServerEvent>(
        replay = 32,
        extraBufferCapacity = 64,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    private var closed = false

    val state: StateFlow<Map<String, McpServerSnapshot>> = snapshots.asStateFlow()
    val events: SharedFlow<McpServerEvent> = mutableEvents.asSharedFlow()

    suspend fun reconcile(serverConfigs: List<McpServerConfig>) = mutex.withLock {
        checkOpen()
        require(serverConfigs.map { it.id }.distinct().size == serverConfigs.size) {
            "MCP server configuration contains duplicate ids"
        }
        val incoming = serverConfigs.associateBy { it.id }
        val removals = configs.values.filter { previous ->
            val next = incoming[previous.id]
            next == null || next != previous || !next.enabled
        }
        removals.forEach { disconnectLocked(it.id, publish = false) }
        incoming.values.filter { it.enabled }.forEach { config ->
            if (configs[config.id] != config || config.id !in connections) {
                connectLocked(config)
            }
        }
        incoming.values.filterNot { it.enabled }.forEach { config ->
            configs[config.id] = config
            publish(
                McpServerSnapshot(
                    config = config,
                    phase = McpConnectionPhase.DISABLED,
                    updatedAtEpochMillis = clock(),
                )
            )
        }
        val removedIds = configs.keys - incoming.keys
        removedIds.forEach { configs.remove(it) }
        publishAll()
    }

    suspend fun connect(config: McpServerConfig) = mutex.withLock {
        checkOpen()
        require(config.enabled) { "Cannot connect a disabled MCP server" }
        disconnectLocked(config.id, publish = false)
        connectLocked(config)
        publishAll()
    }

    suspend fun disconnect(serverId: String) = mutex.withLock {
        checkOpen()
        disconnectLocked(serverId, publish = true)
    }

    suspend fun refresh(serverId: String) = mutex.withLock {
        checkOpen()
        val connection = requireConnection(serverId).protocol
        val config = configs.getValue(serverId)
        publish(snapshotOf(config, McpConnectionPhase.INITIALIZING))
        try {
            val tools = connection.listTools()
            val resources = connection.listResources()
            val prompts = connection.listPrompts()
            val current = snapshots.value[serverId]
            publish(
                McpServerSnapshot(
                    config = config,
                    phase = McpConnectionPhase.READY,
                    identity = current?.identity,
                    tools = tools,
                    resources = resources,
                    prompts = prompts,
                    updatedAtEpochMillis = clock(),
                )
            )
        } catch (failure: Throwable) {
            rethrowCancellation(failure)
            publish(snapshotOf(config, McpConnectionPhase.FAILED, errorMessage(failure)))
            throw failure
        }
    }

    suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): McpToolCallResult =
        withConnectionOperation(serverId) { connection ->
            connection.callTool(toolName, arguments)
        }

    suspend fun readResource(serverId: String, uri: String): McpResourceReadResult =
        withConnectionOperation(serverId) { connection ->
            connection.readResource(uri)
        }

    suspend fun subscribeResource(serverId: String, uri: String) =
        withConnectionOperation(serverId) { connection ->
            connection.subscribeResource(uri)
        }

    suspend fun unsubscribeResource(serverId: String, uri: String) =
        withConnectionOperation(serverId) { connection ->
            connection.unsubscribeResource(uri)
        }

    suspend fun getPrompt(
        serverId: String,
        promptName: String,
        arguments: JsonObject = JsonObject(emptyMap()),
    ): McpPromptResult = withConnectionOperation(serverId) { connection ->
        connection.getPrompt(promptName, arguments)
    }

    private suspend fun <T> withConnectionOperation(
        serverId: String,
        operation: suspend (McpProtocolConnection) -> T,
    ): T {
        val managed = mutex.withLock {
            checkOpen()
            requireConnection(serverId).also { entry ->
                check(!entry.closing) { "MCP server '$serverId' is closing" }
                entry.activeCalls.incrementAndGet()
            }
        }
        return try {
            operation(managed.protocol)
        } finally {
            if (managed.activeCalls.decrementAndGet() == 0 && managed.closing) {
                managed.drained.complete(Unit)
            }
        }
    }

    private suspend fun connectLocked(config: McpServerConfig) {
        configs[config.id] = config
        publish(snapshotOf(config, McpConnectionPhase.CONNECTING))
        var partialConnection: McpProtocolConnection? = null
        try {
            val connection = connector.connect(config)
            partialConnection = connection
            publish(snapshotOf(config, McpConnectionPhase.INITIALIZING))
            val identity = connection.initialize()
            val tools = connection.listTools()
            val resources = connection.listResources()
            val prompts = connection.listPrompts()
            val managed = ManagedConnection(connection)
            connections[config.id] = managed
            managed.eventJob = scope.launch {
                connection.events.collect { event ->
                    mutableEvents.emit(McpServerEvent(config.id, event))
                    when {
                        event is McpProtocolEvent.CatalogChanged -> {
                            // Do not await refresh from the collector: disconnect holds mutex while
                            // joining this collector, and refresh also needs that mutex.
                            scope.launch {
                                try {
                                    refresh(config.id)
                                } catch (failure: Throwable) {
                                    rethrowCancellation(failure)
                                }
                            }
                        }
                        event is McpProtocolEvent.SessionExpired || recovery.shouldRecover(event) -> {
                            scheduleRecovery(config.id, managed)
                        }
                    }
                }
            }
            publish(
                McpServerSnapshot(
                    config = config,
                    phase = McpConnectionPhase.READY,
                    identity = identity,
                    tools = tools,
                    resources = resources,
                    prompts = prompts,
                    updatedAtEpochMillis = clock(),
                )
            )
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                runCatching { partialConnection?.close() }
            }
            if (failure is CancellationException) throw failure
            publish(snapshotOf(config, McpConnectionPhase.FAILED, errorMessage(failure)))
            throw failure
        }
    }

    private fun scheduleRecovery(serverId: String, expected: ManagedConnection) {
        val job = scope.launch { recoverSession(serverId, expected) }
        recoveryJobs.add(job)
        job.invokeOnCompletion { recoveryJobs.remove(job) }
    }

    /**
     * Replaces only the connection instance that emitted the recovery event. Explicit disconnect,
     * config replacement, or manager shutdown wins by removing/replacing that instance first.
     */
    private suspend fun recoverSession(serverId: String, expected: ManagedConnection) {
        val config = mutex.withLock {
            if (closed || connections[serverId] !== expected) return
            val currentConfig = configs[serverId] ?: return
            expected.closing = true
            connections.remove(serverId)
            publish(snapshotOf(currentConfig, McpConnectionPhase.RECONNECTING))
            currentConfig
        }

        withContext(NonCancellable) {
            expected.eventJob?.cancelAndJoin()
            if (expected.activeCalls.get() > 0) expected.drained.await()
            runCatching { expected.protocol.close() }
        }

        try {
            recovery.execute {
                mutex.withLock {
                    if (closed || configs[serverId] != config || serverId in connections) {
                        return@withLock
                    }
                    connectLocked(config)
                }
            }
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            mutex.withLock {
                if (!closed && configs[serverId] == config && serverId !in connections) {
                    publish(snapshotOf(config, McpConnectionPhase.FAILED, errorMessage(failure)))
                }
            }
        }
    }

    private suspend fun disconnectLocked(serverId: String, publish: Boolean) {
        val previousConfig = configs.remove(serverId)
        val connection = connections.remove(serverId)
        if (previousConfig != null && publish) {
            publish(snapshotOf(previousConfig, McpConnectionPhase.CLOSING))
        }
        try {
            withContext(NonCancellable) {
                connection?.let { entry ->
                    entry.closing = true
                    entry.eventJob?.cancelAndJoin()
                    if (entry.activeCalls.get() > 0) entry.drained.await()
                    entry.protocol.close()
                }
            }
        } finally {
            if (previousConfig != null && publish) {
                this.publish(snapshotOf(previousConfig, McpConnectionPhase.DISCONNECTED))
            } else if (previousConfig != null) {
                snapshots.value = snapshots.value - serverId
            }
        }
    }

    private fun requireConnection(serverId: String): ManagedConnection =
        connections[serverId] ?: error("MCP server '$serverId' is not connected")

    private class ManagedConnection(
        val protocol: McpProtocolConnection,
    ) {
        val activeCalls = AtomicInteger(0)
        val drained = CompletableDeferred<Unit>()
        @Volatile
        var closing: Boolean = false
        var eventJob: Job? = null
    }

    private fun snapshotOf(
        config: McpServerConfig,
        phase: McpConnectionPhase,
        error: String? = null,
    ) = McpServerSnapshot(
        config = config,
        phase = phase,
        lastError = error,
        updatedAtEpochMillis = clock(),
    )

    private fun publish(snapshot: McpServerSnapshot) {
        snapshots.value = snapshots.value + (snapshot.config.id to snapshot)
    }

    private fun publishAll() {
        snapshots.value = snapshots.value.toMap()
    }

    private fun checkOpen() {
        check(!closed) { "MCP client manager is closed" }
    }

    private suspend fun rethrowCancellation(failure: Throwable) {
        if (failure is CancellationException) throw failure
        currentCoroutineContext().ensureActive()
    }

    private fun errorMessage(failure: Throwable): String =
        failure.message?.takeIf { it.isNotBlank() } ?: failure::class.java.name

    override fun close() {
        if (closed) return
        // AutoCloseable cannot suspend. Schedule deterministic transport teardown on the
        // manager-owned scope; lifecycle owners should prefer closeAndJoin() and await it.
        scope.launch {
            closeAndJoin()
        }
    }

    suspend fun closeAndJoin() = mutex.withLock {
        if (closed && connections.isEmpty()) return@withLock
        closed = true
        val active = connections.values.toList()
        connections.clear()
        configs.clear()
        snapshots.value = emptyMap()
        var firstFailure: Throwable? = null
        withContext(NonCancellable) {
            recoveryJobs.toList().forEach { it.cancelAndJoin() }
            active.forEach { it.closing = true }
            active.forEach { it.eventJob?.cancelAndJoin() }
            active.forEach { connection ->
                try {
                    if (connection.activeCalls.get() > 0) connection.drained.await()
                    connection.protocol.close()
                } catch (failure: Throwable) {
                    if (firstFailure == null) firstFailure = failure
                }
            }
            scope.cancel()
        }
        firstFailure?.let { throw it }
    }
}
