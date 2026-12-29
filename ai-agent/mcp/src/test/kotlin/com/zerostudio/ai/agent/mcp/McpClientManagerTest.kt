package com.zerostudio.ai.agent.mcp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.flow.MutableSharedFlow

class McpClientManagerTest {
    @Test
    fun reconcileConnectsEnabledServersAndPublishesCatalog() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(connector, coroutineContext)
        val config = config()

        manager.reconcile(listOf(config))

        assertEquals(1, connector.connectCount)
        assertEquals(McpConnectionPhase.READY, manager.state.value.getValue(config.id).phase)
        assertEquals("echo", manager.state.value.getValue(config.id).tools.single().name)
        assertEquals("file:///readme", manager.state.value.getValue(config.id).resources.single().uri)
        assertEquals("summarize", manager.state.value.getValue(config.id).prompts.single().name)
        manager.closeAndJoin()
    }

    @Test
    fun reconcileDisconnectsChangedAndRemovedServers() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(connector, coroutineContext)
        val original = config()
        manager.reconcile(listOf(original))
        manager.reconcile(listOf(original.copy(endpoint = "https://new.example/mcp")))

        assertEquals(2, connector.connectCount)
        assertEquals(1, connector.connections.first().closeCount)
        assertEquals("https://new.example/mcp", manager.state.value.getValue(original.id).config.endpoint)
        manager.reconcile(emptyList())
        assertFalse(original.id in manager.state.value)
        manager.closeAndJoin()
    }

    @Test
    fun disabledServerIsPublishedWithoutConnecting() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(connector, coroutineContext)
        val config = config().copy(enabled = false)

        manager.reconcile(listOf(config))

        assertEquals(0, connector.connectCount)
        assertEquals(McpConnectionPhase.DISABLED, manager.state.value.getValue(config.id).phase)
        manager.closeAndJoin()
    }

    @Test
    fun serverConfigRejectsEmbeddedCredentialsAndUnsafeHeaders() {
        assertThrows(IllegalArgumentException::class.java) {
            config().copy(endpoint = "https://user:secret@example.test/mcp")
        }
        assertThrows(IllegalArgumentException::class.java) {
            config().copy(headers = mapOf("X-Test" to "value\r\nInjected: true"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            config().copy(
                transport = McpTransportKind.STDIO,
                endpoint = "/usr/bin/node",
                headers = mapOf("X-Test" to "value"),
            )
        }
    }

    @Test
    fun duplicateIdsAreRejectedBeforeMutatingState() = runTest {
        val manager = McpClientManager(FakeConnector(), coroutineContext)
        val config = config()

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                manager.reconcile(listOf(config, config.copy(displayName = "duplicate")))
            }
        }
        assertTrue(manager.state.value.isEmpty())
        manager.closeAndJoin()
    }

    @Test
    fun failedInitializationClosesPartialConnectionAndPublishesFailure() = runTest {
        val connector = FakeConnector(failInitialization = true)
        val manager = McpClientManager(connector, coroutineContext)
        val config = config()

        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { manager.connect(config) }
        }

        assertEquals(1, connector.connections.single().closeCount)
        assertEquals(McpConnectionPhase.FAILED, manager.state.value.getValue(config.id).phase)
        manager.closeAndJoin()
    }

    @Test
    fun disconnectWaitsForInFlightToolCallBeforeClosingTransport() = runTest {
        val callStarted = CompletableDeferred<Unit>()
        val releaseCall = CompletableDeferred<Unit>()
        val connector = FakeConnector(
            callStarted = callStarted,
            releaseCall = releaseCall,
        )
        val manager = McpClientManager(connector, coroutineContext)
        val config = config()
        manager.connect(config)

        val call = async {
            manager.callTool(config.id, "echo", JsonObject(emptyMap()))
        }
        callStarted.await()
        val disconnect = async { manager.disconnect(config.id) }
        yield()

        assertFalse(disconnect.isCompleted)
        releaseCall.complete(Unit)
        call.await()
        disconnect.await()

        assertEquals(1, connector.connections.single().closeCount)
        assertEquals(McpConnectionPhase.DISCONNECTED, manager.state.value.getValue(config.id).phase)
        manager.closeAndJoin()
    }

    @Test
    fun catalogNotificationRefreshesCatalogAndIsForwardedWithServerIdentity() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(connector, coroutineContext)
        val config = config()
        manager.connect(config)
        yield()
        val connection = connector.connections.single()

        connection.events.emit(McpProtocolEvent.CatalogChanged(McpCatalogKind.TOOLS))
        repeat(4) { yield() }

        assertEquals(2, connection.listToolsCalls)
        assertEquals(
            McpServerEvent(config.id, McpProtocolEvent.CatalogChanged(McpCatalogKind.TOOLS)),
            manager.events.replayCache.last(),
        )
        manager.closeAndJoin()
    }

    @Test
    fun expiredSessionDrainsAndReplacesTheConnection() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(
            connector = connector,
            parentContext = coroutineContext,
            recovery = McpSessionRecovery(
                maxAttempts = 2,
                initialDelayMillis = 0,
                maxDelayMillis = 0,
                delayStrategy = {},
                jitterFactor = { 1.0 },
            ),
        )
        val config = config()
        manager.connect(config)
        val expired = connector.connections.single()
        // Ensure the manager's event collector is subscribed before emitting into the
        // non-replaying fake transport flow.
        yield()

        expired.events.emit(McpProtocolEvent.SessionExpired)
        repeat(20) { yield() }

        assertEquals(2, connector.connectCount)
        assertEquals(1, expired.closeCount)
        assertEquals(McpConnectionPhase.READY, manager.state.value.getValue(config.id).phase)
        manager.closeAndJoin()
    }

    @Test
    fun resourceSubscriptionOperationsAreForwardedToProtocolConnection() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(connector, coroutineContext)
        val config = config()
        manager.connect(config)

        manager.subscribeResource(config.id, "file:///readme")
        manager.unsubscribeResource(config.id, "file:///readme")

        assertEquals(listOf("subscribe:file:///readme", "unsubscribe:file:///readme"),
            connector.connections.single().subscriptionCalls)
        manager.closeAndJoin()
    }

    @Test
    fun closeAndJoinClosesEveryLiveConnection() = runTest {
        val connector = FakeConnector()
        val manager = McpClientManager(connector, coroutineContext)
        manager.reconcile(listOf(config("one"), config("two")))

        manager.closeAndJoin()

        assertTrue(connector.connections.all { it.closeCount == 1 })
        assertTrue(manager.state.value.isEmpty())
        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { manager.reconcile(emptyList()) }
        }
    }

    private fun config(id: String = "server") = McpServerConfig(
        id = id,
        displayName = id,
        transport = McpTransportKind.STREAMABLE_HTTP,
        endpoint = "https://example.test/mcp",
    )

    private class FakeConnector(
        private val failInitialization: Boolean = false,
        private val callStarted: CompletableDeferred<Unit>? = null,
        private val releaseCall: CompletableDeferred<Unit>? = null,
    ) : McpProtocolConnector {
        val connections = mutableListOf<FakeConnection>()
        var connectCount: Int = 0

        override suspend fun connect(config: McpServerConfig): McpProtocolConnection {
            connectCount++
            return FakeConnection(failInitialization, callStarted, releaseCall).also(connections::add)
        }
    }

    private class FakeConnection(
        private val failInitialization: Boolean,
        private val callStarted: CompletableDeferred<Unit>? = null,
        private val releaseCall: CompletableDeferred<Unit>? = null,
    ) : McpProtocolConnection {
        override val events = MutableSharedFlow<McpProtocolEvent>(extraBufferCapacity = 16)
        var closeCount: Int = 0
        var listToolsCalls: Int = 0
        val subscriptionCalls = mutableListOf<String>()

        override suspend fun initialize(): McpServerIdentity {
            if (failInitialization) error("handshake rejected")
            return McpServerIdentity("fake-server", "1.0", null)
        }

        override suspend fun listTools(): List<McpRemoteTool> {
            listToolsCalls++
            return listOf(McpRemoteTool("echo", inputSchema = JsonObject(emptyMap())))
        }

        override suspend fun callTool(name: String, arguments: JsonObject): McpToolCallResult {
            callStarted?.complete(Unit)
            releaseCall?.await()
            return McpToolCallResult(content = emptyList())
        }

        override suspend fun listResources() =
            listOf(McpRemoteResource("file:///readme", "readme"))

        override suspend fun readResource(uri: String) =
            McpResourceReadResult(contents = emptyList())

        override suspend fun subscribeResource(uri: String) {
            subscriptionCalls += "subscribe:$uri"
        }

        override suspend fun unsubscribeResource(uri: String) {
            subscriptionCalls += "unsubscribe:$uri"
        }

        override suspend fun listPrompts() =
            listOf(McpRemotePrompt("summarize"))

        override suspend fun getPrompt(name: String, arguments: JsonObject) =
            McpPromptResult(messages = emptyList())

        override suspend fun close() {
            closeCount++
        }
    }
}
