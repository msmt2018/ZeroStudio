package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolRegistry
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

/** Concurrent registry with deterministic discovery and explicit compare-and-set replacement. */
class DefaultAgentToolRegistry : AgentToolRegistry, ObservableAgentToolRegistry {
    private val mutex = Mutex()
    @Volatile private var toolsById: Map<AgentToolId, AgentTool> = emptyMap()
    private var revision = 0L
    private val mutableSnapshots = MutableStateFlow(AgentToolRegistrySnapshot(0L, emptyList()))

    override val snapshots: StateFlow<AgentToolRegistrySnapshot> = mutableSnapshots.asStateFlow()

    override fun descriptors(): List<AgentToolDescriptor> =
        toolsById.values.map { it.descriptor }.sortedBy { it.id.value }

    override fun find(toolId: AgentToolId): AgentTool? = toolsById[toolId]

    override suspend fun register(tool: AgentTool) {
        validateDescriptor(tool.descriptor)
        mutex.withLock {
            check(tool.descriptor.id !in toolsById) {
                "Agent tool is already registered: ${tool.descriptor.id.value}"
            }
            val updated = LinkedHashMap(toolsById)
            updated[tool.descriptor.id] = tool
            publish(updated)
        }
    }

    suspend fun replace(tool: AgentTool, expectedCurrentVersion: String): Boolean {
        validateDescriptor(tool.descriptor)
        require(expectedCurrentVersion.isNotBlank())
        return mutex.withLock {
            val current = toolsById[tool.descriptor.id] ?: return@withLock false
            if (current.descriptor.version != expectedCurrentVersion) return@withLock false
            require(tool.descriptor.version != expectedCurrentVersion) {
                "Replacement must advance the tool version"
            }
            val updated = LinkedHashMap(toolsById)
            updated[tool.descriptor.id] = tool
            publish(updated)
            true
        }
    }

    override suspend fun unregister(toolId: AgentToolId) {
        mutex.withLock {
            if (toolId !in toolsById) return@withLock
            val updated = LinkedHashMap(toolsById)
            updated.remove(toolId)
            publish(updated)
        }
    }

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
            "Tool ID must be a stable 1-128 character identifier: ${descriptor.id.value}"
        }
        require(descriptor.requiredCapabilities.all(CAPABILITY_PATTERN::matches)) {
            "Tool '${descriptor.id.value}' contains an invalid capability identifier"
        }
        require(descriptor.inputSchema["type"]?.toString()?.trim('"') == "object") {
            "Tool '${descriptor.id.value}' input schema root must be an object"
        }
        if (descriptor.risk == AgentToolRisk.DESTRUCTIVE || descriptor.risk == AgentToolRisk.PRIVILEGED) {
            require(descriptor.requiresApproval) {
                "Destructive and privileged tools must declare requiresApproval=true"
            }
        }
    }

    private companion object {
        val TOOL_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")
        val CAPABILITY_PATTERN = Regex("[a-z][a-z0-9]*(?:[._:-][a-z0-9]+)*")
    }
}
