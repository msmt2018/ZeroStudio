package com.zerostudio.idea.ai.agent

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.ai.agent.application.AgentApplicationDependencies
import com.zerostudio.ai.agent.application.editor.AgentEditorDocumentId
import com.zerostudio.ai.agent.application.editor.EditorDocumentResolver
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.idea.projects.IProjectManager
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IdeAgentRuntimeFactoryTest {

    @Test
    fun compositionAddsIdeWorkspaceToolsAndUsesSharedEditorBindings() {
        val bindings = IdeAgentWorkspaceBindings(unavailableProjectManager())
        val hostTool = FakeTool("feature.inspect")
        val dependencies = dependencies(tools = listOf(hostTool))

        val composed = IdeAgentRuntimeFactory.composeDependencies(dependencies, bindings)

        assertSame(dependencies.gateway, composed.gateway)
        assertSame(bindings, composed.editorDocumentResolver)
        assertTrue(composed.tools.contains(hostTool))
        assertEquals(
            setOf("workspace.list", "workspace.read_file", "workspace.search", "feature.inspect"),
            composed.tools.map { it.descriptor.id.value }.toSet(),
        )
    }

    @Test
    fun hostProvidedEditorResolverTakesPrecedence() {
        val bindings = IdeAgentWorkspaceBindings(unavailableProjectManager())
        val customResolver = EditorDocumentResolver { _, _ -> null }

        val composed = IdeAgentRuntimeFactory.composeDependencies(
            dependencies(editorDocumentResolver = customResolver),
            bindings,
        )

        assertSame(customResolver, composed.editorDocumentResolver)
        assertTrue(composed.tools.any { it.descriptor.id == AgentToolId("workspace.list") })
    }

    @Test
    fun hostCannotOverrideReservedWorkspaceToolIds() {
        val bindings = IdeAgentWorkspaceBindings(unavailableProjectManager())
        val failure = assertThrows(IllegalStateException::class.java) {
            IdeAgentRuntimeFactory.composeDependencies(
                dependencies(tools = listOf(FakeTool("workspace.list"))),
                bindings,
            )
        }

        assertTrue(failure.message.orEmpty().contains("workspace.list"))
    }

    private fun dependencies(
        tools: List<AgentTool> = emptyList(),
        editorDocumentResolver: EditorDocumentResolver? = null,
    ) = AgentApplicationDependencies(
        gateway = ChatModelGateway { flowOf(ChatModelEvent.Completed()) },
        tools = tools,
        editorDocumentResolver = editorDocumentResolver,
    )

    private fun unavailableProjectManager(): IProjectManager =
        Proxy.newProxyInstance(
            IProjectManager::class.java.classLoader,
            arrayOf(IProjectManager::class.java),
        ) { proxy, method, arguments ->
            when (method.name) {
                "toString" -> "UnavailableProjectManager"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> throw AssertionError("Unexpected project manager access: " + method.name)
            }
        } as IProjectManager

    private class FakeTool(name: String) : AgentTool {
        override val descriptor = AgentToolDescriptor(
            id = AgentToolId(name),
            version = "1.0.0",
            title = name,
            description = "Test host tool",
            inputSchema = JsonObject(emptyMap()),
            requiredCapabilities = emptySet(),
            risk = AgentToolRisk.READ_ONLY,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = 1_000L,
            maxOutputBytes = 1_024L,
            requiresApproval = false,
        )

        override suspend fun execute(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
        ): AgentToolResult = AgentToolResult(isError = false, content = "ok")
    }
}
