package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolLease
import com.zerostudio.ai.agent.api.AgentToolRegistry
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.ai.agent.api.LeasedAgentToolRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class AgentToolRegistrySnapshot(
    val revision: Long,
    val descriptors: List<AgentToolDescriptor>,
) {
    init {
        require(revision >= 0L)
        require(descriptors.map { it.id }.distinct().size == descriptors.size)
    }
}

interface ObservableAgentToolRegistry {
    val snapshots: StateFlow<AgentToolRegistrySnapshot>
}

/**
 * Concurrent registry with deterministic discovery, invocation leases and draining removal.
 * A removed tool is hidden from new callers immediately; unregister/replace waits for every
 * acquired invocation to release its lease before closing the old adapter.
 */
class DefaultAgentToolRegistry : LeasedAgentToolRegistry, ObservableAgentToolRegistry {
    private val mutex = Mutex()
    private val leaseLock = Any()
    @Volatile private var toolsById: Map<AgentToolId, AgentTool> = emptyMap()
    private val activeCalls = HashMap<AgentToolId, Int>()
    private val drainingIds = HashSet<AgentToolId>()
    private val idleWaiters = HashMap<AgentToolId, CompletableDeferred<Unit>>()
    private val drainCompletions = HashMap<AgentToolId, CompletableDeferred<Unit>>()
    private var revision = 0L
    private val closed = AtomicBoolean(false)
    private val mutableSnapshots = MutableStateFlow(AgentToolRegistrySnapshot(0L, emptyList()))

    override val snapshots: StateFlow<AgentToolRegistrySnapshot> = mutableSnapshots.asStateFlow()

    override fun descriptors(): List<AgentToolDescriptor> {
        val current = toolsById
        if (closed.get()) return emptyList()
        return current.filterKeys { !isDraining(it) }
            .values.map { it.descriptor }
            .sortedBy { it.id.value }
    }

    override fun find(toolId: AgentToolId): AgentTool? =
        if (closed.get() || isDraining(toolId)) null else toolsById[toolId]

    override suspend fun acquire(toolId: AgentToolId): AgentToolLease? = mutex.withLock {
        if (closed.get()) return@withLock null
        val tool = toolsById[toolId] ?: return@withLock null
        synchronized(leaseLock) {
            if (toolId in drainingIds) {
                null
            } else {
                activeCalls[toolId] = (activeCalls[toolId] ?: 0) + 1
                RegistryLease(tool) { release(toolId) }
            }
        }
    }

    override suspend fun register(tool: AgentTool) {
        check(!closed.get()) { "Agent tool registry is closed" }
        validateDescriptor(tool.descriptor)
        mutex.withLock {
            check(!closed.get()) { "Agent tool registry is closed" }
            check(!isDraining(tool.descriptor.id)) {
                "Agent tool is draining and cannot be registered: " + tool.descriptor.id.value
            }
            check(tool.descriptor.id !in toolsById) {
                "Agent tool is already registered: " + tool.descriptor.id.value
            }
            val updated = LinkedHashMap(toolsById)
            updated[tool.descriptor.id] = tool
            publish(updated)
        }
    }

    suspend fun replace(tool: AgentTool, expectedCurrentVersion: String): Boolean {
        validateDescriptor(tool.descriptor)
        require(expectedCurrentVersion.isNotBlank())
        require(tool.descriptor.version != expectedCurrentVersion) {
            "Replacement must advance the tool version"
        }
        return drainAndReplace(tool.descriptor.id, expectedCurrentVersion, tool)
    }

    override suspend fun unregister(toolId: AgentToolId) {
        drainAndReplace(toolId, expectedVersion = null, replacement = null)
    }

    /** Stops registration and drains every active invocation before releasing tool resources. */
    suspend fun closeAndJoin() {
        closed.set(true)
        val toolIds = mutex.withLock {
            val registered = toolsById.keys
            val draining = synchronized(leaseLock) { drainCompletions.keys }
            (registered + draining).distinct()
        }
        toolIds.forEach { toolId ->
            drainAndReplace(toolId, expectedVersion = null, replacement = null)
        }
    }

    private suspend fun drainAndReplace(
        toolId: AgentToolId,
        expectedVersion: String?,
        replacement: AgentTool?,
    ): Boolean {
        val plan = mutex.withLock {
            val current = toolsById[toolId]
            if (current == null) {
                val pending = synchronized(leaseLock) { drainCompletions[toolId] }
                return@withLock DrainPlan(null, null, pending, owner = false)
            }
            if (expectedVersion != null && current.descriptor.version != expectedVersion) {
                return@withLock null
            }
            val completion = CompletableDeferred<Unit>()
            val idle = synchronized(leaseLock) {
                check(drainingIds.add(toolId)) {
                    "Agent tool is already draining: " + toolId.value
                }
                drainCompletions[toolId] = completion
                if ((activeCalls[toolId] ?: 0) > 0) {
                    CompletableDeferred<Unit>().also { idleWaiters[toolId] = it }
                } else {
                    null
                }
            }
            val updated = LinkedHashMap(toolsById)
            updated.remove(toolId)
            publish(updated)
            DrainPlan(current, idle, completion, owner = true)
        } ?: return false

        if (!plan.owner) {
            plan.completion?.await()
            return false
        }

        var closeFailure: Throwable? = null
        withContext(NonCancellable) {
            try {
                plan.idle?.await()
                (plan.tool as? AutoCloseable)?.let { closeable ->
                    withContext(Dispatchers.IO) { closeable.close() }
                }
            } catch (failure: Throwable) {
                closeFailure = failure
            }

            mutex.withLock {
                val updated = LinkedHashMap(toolsById)
                if (closeFailure == null && replacement != null) {
                    updated[toolId] = replacement
                }
                synchronized(leaseLock) {
                    drainingIds.remove(toolId)
                    activeCalls.remove(toolId)
                    idleWaiters.remove(toolId)
                    drainCompletions.remove(toolId)
                }
                if (closeFailure == null && replacement != null) {
                    publish(updated)
                }
            }
            plan.completion?.complete(Unit)
        }
        closeFailure?.let { throw it }
        return true
    }

    private fun release(toolId: AgentToolId) {
        synchronized(leaseLock) {
            val active = activeCalls[toolId] ?: return
            if (active <= 1) {
                activeCalls.remove(toolId)
                idleWaiters[toolId]?.complete(Unit)
            } else {
                activeCalls[toolId] = active - 1
            }
        }
    }

    private fun isDraining(toolId: AgentToolId): Boolean =
        synchronized(leaseLock) { toolId in drainingIds }

    private fun publish(updated: Map<AgentToolId, AgentTool>) {
        check(revision < Long.MAX_VALUE) { "Agent tool registry revision exhausted" }
        revision += 1L
        toolsById = updated.toMap()
        mutableSnapshots.value = AgentToolRegistrySnapshot(
            revision,
            updated.values.map { it.descriptor }.sortedBy { it.id.value },
        )
    }

    private fun validateDescriptor(descriptor: AgentToolDescriptor) {
        require(TOOL_ID_PATTERN.matches(descriptor.id.value)) {
            "Tool ID must be a stable 1-128 character identifier: " + descriptor.id.value
        }
        require(descriptor.requiredCapabilities.all(CAPABILITY_PATTERN::matches)) {
            "Tool '" + descriptor.id.value + "' contains an invalid capability identifier"
        }
        require(descriptor.inputSchema["type"]?.toString()?.trim('"') == "object") {
            "Tool '" + descriptor.id.value + "' input schema root must be an object"
        }
        if (descriptor.risk == AgentToolRisk.DESTRUCTIVE || descriptor.risk == AgentToolRisk.PRIVILEGED) {
            require(descriptor.requiresApproval) {
                "Destructive and privileged tools must declare requiresApproval=true"
            }
        }
    }

    private data class DrainPlan(
        val tool: AgentTool?,
        val idle: CompletableDeferred<Unit>?,
        val completion: CompletableDeferred<Unit>?,
        val owner: Boolean,
    )

    private class RegistryLease(
        override val tool: AgentTool,
        private val release: () -> Unit,
    ) : AgentToolLease {
        private val closed = AtomicBoolean(false)

        override fun close() {
            if (closed.compareAndSet(false, true)) release()
        }
    }

    private companion object {
        val TOOL_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")
        val CAPABILITY_PATTERN = Regex("[a-z][a-z0-9]*(?:[._:-][a-z0-9]+)*")
    }
}
