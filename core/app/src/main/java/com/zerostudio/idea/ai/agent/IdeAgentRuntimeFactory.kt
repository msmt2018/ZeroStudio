package com.zerostudio.idea.ai.agent

import android.content.Context
import com.zerostudio.ai.agent.application.AgentApplicationDependencies
import com.zerostudio.ai.agent.application.AgentRuntimeComponent
import kotlinx.coroutines.CoroutineScope

/**
 * Creates the Agent application component with the IDE-owned project and editor adapters.
 *
 * The host remains responsible for creating an authenticated ChatModelGateway and for supplying
 * any additional feature tools. Project and editor access are adapted from core/projects and
 * FileManager through one shared IdeAgentWorkspaceBindings instance.
 */
object IdeAgentRuntimeFactory {

    /**
     * Adds the built-in IDE workspace tools and uses the IDE editor resolver when the host has
     * not supplied a specialized resolver.
     *
     * A host must not register another implementation of the reserved workspace tool IDs.
     * Failing fast here avoids silently selecting an arbitrary adapter during registry startup.
     */
    internal fun composeDependencies(
        dependencies: AgentApplicationDependencies,
        workspaceBindings: IdeAgentWorkspaceBindings,
    ): AgentApplicationDependencies {
        val workspaceTools = workspaceBindings.workspaceTools()
        val workspaceToolIds = workspaceTools.mapTo(linkedSetOf()) { it.descriptor.id }
        val collisions = dependencies.tools
            .asSequence()
            .map { it.descriptor.id }
            .filter { it in workspaceToolIds }
            .distinct()
            .toList()
        check(collisions.isEmpty()) {
            "Host tools cannot replace IDE-owned workspace tools: " +
                collisions.joinToString { it.value }
        }

        return dependencies.copy(
            tools = dependencies.tools + workspaceTools,
            editorDocumentResolver = dependencies.editorDocumentResolver ?: workspaceBindings,
        )
    }

    suspend fun create(
        context: Context,
        parentScope: CoroutineScope,
        dependencies: AgentApplicationDependencies,
        workspaceBindings: IdeAgentWorkspaceBindings = IdeAgentWorkspaceBindings(),
        runDatabaseName: String = DEFAULT_RUN_DATABASE,
        recoveryDatabaseName: String = DEFAULT_RECOVERY_DATABASE,
        permissionDatabaseName: String = DEFAULT_PERMISSION_DATABASE,
    ): AgentRuntimeComponent {
        val composedDependencies = composeDependencies(dependencies, workspaceBindings)
        return AgentRuntimeComponent.create(
            context = context,
            parentScope = parentScope,
            dependencies = composedDependencies,
            runDatabaseName = runDatabaseName,
            recoveryDatabaseName = recoveryDatabaseName,
            permissionDatabaseName = permissionDatabaseName,
        )
    }

    private const val DEFAULT_RUN_DATABASE = "zerostudio-agent-runs.db"
    private const val DEFAULT_RECOVERY_DATABASE = "zerostudio-agent-recovery.db"
    private const val DEFAULT_PERMISSION_DATABASE = "zerostudio-agent-permissions.db"
}
