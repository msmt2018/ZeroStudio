package com.zerostudio.ai.agent.mcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.headers
import io.ktor.http.HttpHeaders
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.SseClientTransport
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpError
import io.modelcontextprotocol.kotlin.sdk.shared.RequestOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.GetPromptRequest
import io.modelcontextprotocol.kotlin.sdk.types.GetPromptRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ListPromptsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListResourcesRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.LoggingMessageNotification
import io.modelcontextprotocol.kotlin.sdk.types.Method
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.PromptListChangedNotification
import io.modelcontextprotocol.kotlin.sdk.types.PaginatedRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Progress
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceRequest
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.ResourceListChangedNotification
import io.modelcontextprotocol.kotlin.sdk.types.ResourceUpdatedNotification
import io.modelcontextprotocol.kotlin.sdk.types.SubscribeRequest
import io.modelcontextprotocol.kotlin.sdk.types.SubscribeRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.ToolListChangedNotification
import io.modelcontextprotocol.kotlin.sdk.types.UnsubscribeRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

fun interface McpCredentialResolver {
    /**
     * Returns the complete Authorization header value, for example "Bearer <token>".
     * Implementations must retrieve secrets from the host credential vault and must not log them.
     */
    suspend fun resolveAuthorizationValue(reference: String): String?
}

/**
 * Concrete adapter over the official Model Context Protocol Kotlin SDK.
 *
 * The SDK owns JSON-RPC framing, initialize/initialized handshake, protocol compatibility
 * validation, server capability checks, request correlation, and transport message processing.
 */
class McpSdkProtocolConnector(
    private val credentialResolver: McpCredentialResolver = McpCredentialResolver { null },
    private val stdioCommandPolicy: McpStdioCommandPolicy = McpStdioCommandPolicy { _, _ -> false },
    private val httpEndpointPolicy: McpHttpEndpointPolicy = McpHttpEndpointPolicy { false },
    private val clientName: String = "ZeroStudio",
    private val clientVersion: String = "1.0.0",
) : McpProtocolConnector {
    override suspend fun connect(config: McpServerConfig): McpProtocolConnection {
        require(config.enabled) { "Cannot start a disabled MCP server" }
        if (config.transport != McpTransportKind.STDIO) {
            val endpoint = java.net.URI(config.endpoint)
            require(httpEndpointPolicy.isAllowed(endpoint)) {
                "MCP HTTP endpoint is not allowed by the host network policy"
            }
        }
        val authorizationValue = config.credentialReference?.let { reference ->
            credentialResolver.resolveAuthorizationValue(reference)
        }

        val client = Client(
            clientInfo = Implementation(
                name = clientName,
                version = clientVersion,
            )
        )
        val mutableEvents = MutableSharedFlow<McpProtocolEvent>(
            replay = 32,
            extraBufferCapacity = 64,
            onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
        )
        registerNotificationHandlers(client, mutableEvents)
        var httpClient: HttpClient? = null
        var process: Process? = null
        var streamableHttpTransport: StreamableHttpClientTransport? = null

        try {
            val transport = when (config.transport) {
                McpTransportKind.STREAMABLE_HTTP -> {
                    httpClient = createHttpClient()
                    StreamableHttpClientTransport(
                        client = httpClient,
                        url = config.endpoint,
                        requestBuilder = {
                            headers {
                                config.headers.forEach { (name, value) -> append(name, value) }
                                if (authorizationValue != null) {
                                    append(HttpHeaders.Authorization, authorizationValue)
                                }
                            }
                        },
                    ).also { streamableHttpTransport = it }
                }

                McpTransportKind.SSE -> {
                    httpClient = createHttpClient()
                    @Suppress("DEPRECATION")
                    SseClientTransport(
                        client = httpClient,
                        urlString = config.endpoint,
                        requestBuilder = {
                            headers {
                                config.headers.forEach { (name, value) -> append(name, value) }
                                if (authorizationValue != null) {
                                    append(HttpHeaders.Authorization, authorizationValue)
                                }
                            }
                        },
                    )
                }

                McpTransportKind.STDIO -> {
                    require(authorizationValue == null && config.headers.isEmpty()) {
                        "HTTP headers and credential references are not valid for STDIO MCP servers"
                    }
                    require(stdioCommandPolicy.isAllowed(config.endpoint, config.commandArguments)) {
                        "MCP STDIO executable is not allowed by the host command policy"
                    }
                    val command = buildList {
                        add(config.endpoint)
                        addAll(config.commandArguments)
                    }
                    val started = withContext(Dispatchers.IO) {
                        ProcessBuilder(command)
                            .redirectErrorStream(false)
                            .start()
                    }
                    process = started
                    StdioClientTransport(
                        input = started.inputStream.asSource().buffered(),
                        output = started.outputStream.asSink().buffered(),
                        error = started.errorStream.asSource().buffered(),
                    )
                }
            }

            streamableHttpTransport?.onError { failure ->
                val httpFailure = failure as? StreamableHttpError
                val statusCode = httpFailure?.code
                if (statusCode == 404 && streamableHttpTransport?.sessionId != null) {
                    mutableEvents.tryEmit(McpProtocolEvent.SessionExpired)
                } else {
                    val ioCause = generateSequence(failure) { it.cause }
                        .take(16)
                        .firstOrNull { it is java.io.IOException }
                    mutableEvents.tryEmit(
                        McpProtocolEvent.TransportFailure(
                            statusCode = statusCode,
                            failureType = ioCause?.javaClass?.name ?: failure.javaClass.name,
                            message = when {
                                statusCode != null -> "MCP HTTP transport returned status $statusCode"
                                ioCause != null -> "MCP transport I/O failure"
                                else -> "MCP transport failure"
                            },
                        )
                    )
                }
            }
            withTimeout(config.requestTimeoutMillis) {
                client.connect(transport)
            }
            return SdkMcpProtocolConnection(
                config = config,
                client = client,
                httpClient = httpClient,
                process = process,
                mutableEvents = mutableEvents,
            )
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                runCatching { client.close() }
                httpClient?.close()
                process?.let { running ->
                    withContext(Dispatchers.IO) { terminateProcess(running) }
                }
            }
            throw failure
        }
    }

    private fun registerNotificationHandlers(
        client: Client,
        events: MutableSharedFlow<McpProtocolEvent>,
    ) {
        client.setNotificationHandler<ToolListChangedNotification>(
            Method.Defined.NotificationsToolsListChanged,
        ) {
            events.tryEmit(McpProtocolEvent.CatalogChanged(McpCatalogKind.TOOLS))
            completedNotification()
        }
        client.setNotificationHandler<ResourceListChangedNotification>(
            Method.Defined.NotificationsResourcesListChanged,
        ) {
            events.tryEmit(McpProtocolEvent.CatalogChanged(McpCatalogKind.RESOURCES))
            completedNotification()
        }
        client.setNotificationHandler<PromptListChangedNotification>(
            Method.Defined.NotificationsPromptsListChanged,
        ) {
            events.tryEmit(McpProtocolEvent.CatalogChanged(McpCatalogKind.PROMPTS))
            completedNotification()
        }
        client.setNotificationHandler<ResourceUpdatedNotification>(
            Method.Defined.NotificationsResourcesUpdated,
        ) { notification ->
            events.tryEmit(McpProtocolEvent.ResourceUpdated(notification.params.uri))
            completedNotification()
        }
        client.setNotificationHandler<LoggingMessageNotification>(
            Method.Defined.NotificationsMessage,
        ) { notification ->
            events.tryEmit(
                McpProtocolEvent.LogMessage(
                    level = notification.params.level.name.lowercase(),
                    logger = notification.params.logger,
                    data = notification.params.data,
                )
            )
            completedNotification()
        }
    }

    private fun completedNotification(): CompletableDeferred<Unit> =
        CompletableDeferred<Unit>().also { it.complete(Unit) }

    private fun createHttpClient(): HttpClient = HttpClient(CIO) {
        install(SSE)
        expectSuccess = false
    }

    private fun terminateProcess(process: Process) {
        process.destroy()
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            process.waitFor(2, TimeUnit.SECONDS)
        }
    }
}

private const val MAX_PAGES_PER_CATALOG = 1_000

private class SdkMcpProtocolConnection(
    private val config: McpServerConfig,
    private val client: Client,
    private val httpClient: HttpClient?,
    private val process: Process?,
    private val mutableEvents: MutableSharedFlow<McpProtocolEvent>,
) : McpProtocolConnection {
    override val events: SharedFlow<McpProtocolEvent> = mutableEvents.asSharedFlow()
    private var closed = false

    override suspend fun initialize(): McpServerIdentity {
        checkOpen()
        val server = requireNotNull(client.serverVersion) {
            "MCP SDK completed connect without server implementation metadata"
        }
        // SDK 0.16.0 validates the server response against its supported versions,
        // but does not expose the selected response version on Client.
        return McpServerIdentity(
            name = server.name,
            version = server.version,
            protocolVersion = null,
        )
    }

    override suspend fun listTools(): List<McpRemoteTool> = request {
        collectPages { cursor ->
            val pageRequest = ListToolsRequest(
                params = cursor?.let { PaginatedRequestParams(cursor = it) },
            )
            val page = client.listTools(pageRequest, requestOptions("tools/list"))
            page.tools to page.nextCursor
        }.map { tool ->
            McpRemoteTool(
                name = tool.name,
                description = tool.description,
                inputSchema = McpJson.encodeToJsonElement(tool.inputSchema).jsonObject,
                annotations = tool.annotations
                    ?.let { McpJson.encodeToJsonElement(it).jsonObject }
                    ?: JsonObject(emptyMap()),
            )
        }
    }

    override suspend fun callTool(
        name: String,
        arguments: JsonObject,
    ): McpToolCallResult = request {
        val result = client.callTool(
            CallToolRequest(
                CallToolRequestParams(
                    name = name,
                    arguments = arguments,
                )
            ),
            requestOptions("tools/call"),
        )
        McpToolCallResult(
            content = result.content.map { McpJson.encodeToJsonElement(it) },
            structuredContent = result.structuredContent,
            isError = result.isError == true,
        )
    }

    override suspend fun listResources(): List<McpRemoteResource> = request {
        collectPages { cursor ->
            val pageRequest = ListResourcesRequest(
                params = cursor?.let(::PaginatedRequestParams),
            )
            val page = client.listResources(pageRequest, requestOptions("resources/list"))
            page.resources to page.nextCursor
        }.map { resource ->
            McpRemoteResource(
                uri = resource.uri,
                name = resource.name,
                description = resource.description,
                mimeType = resource.mimeType,
            )
        }
    }

    override suspend fun readResource(uri: String): McpResourceReadResult = request {
        val result = client.readResource(
            ReadResourceRequest(ReadResourceRequestParams(uri)),
            requestOptions("resources/read"),
        )
        McpResourceReadResult(
            contents = result.contents.map { McpJson.encodeToJsonElement(it) }
        )
    }

    override suspend fun subscribeResource(uri: String) = request {
        client.subscribeResource(SubscribeRequest(SubscribeRequestParams(uri)), requestOptions("resources/subscribe"))
        Unit
    }

    override suspend fun unsubscribeResource(uri: String) = request {
        client.unsubscribeResource(UnsubscribeRequest(uri), requestOptions("resources/unsubscribe"))
        Unit
    }

    override suspend fun listPrompts(): List<McpRemotePrompt> = request {
        collectPages { cursor ->
            val pageRequest = ListPromptsRequest(
                params = cursor?.let(::PaginatedRequestParams),
            )
            val page = client.listPrompts(pageRequest, requestOptions("prompts/list"))
            page.prompts to page.nextCursor
        }.map { prompt ->
            McpRemotePrompt(
                name = prompt.name,
                description = prompt.description,
                arguments = prompt.arguments.orEmpty().map { argument ->
                    McpPromptArgument(
                        name = argument.name,
                        description = argument.description,
                        required = argument.required == true,
                    )
                },
            )
        }
    }

    override suspend fun getPrompt(
        name: String,
        arguments: JsonObject,
    ): McpPromptResult = request {
        val stringArguments = arguments.mapNotNull { (key, value) ->
            val primitive = value as? JsonPrimitive
            primitive?.contentOrNull?.let { key to it }
        }.toMap()
        val result = client.getPrompt(
            GetPromptRequest(
                GetPromptRequestParams(
                    name = name,
                    arguments = stringArguments,
                )
            ),
            requestOptions("prompts/get"),
        )
        McpPromptResult(
            description = result.description,
            messages = result.messages.map { message ->
                McpPromptMessage(
                    role = message.role.name.lowercase(),
                    content = McpJson.encodeToJsonElement(message.content),
                )
            },
        )
    }

    private fun requestOptions(operation: String): RequestOptions =
        RequestOptions(
            onProgress = { progress: Progress ->
                // The SDK correlates progress tokens to the active request. Its public callback
                // exposes the progress payload but intentionally hides the wire token.
                mutableEvents.tryEmit(
                    McpProtocolEvent.Progress(
                        operation = operation,
                        progress = progress.progress,
                        total = progress.total,
                        message = progress.message,
                    )
                )
            },
            timeout = config.requestTimeoutMillis.milliseconds,
        )

    private suspend fun <T> collectPages(
        fetchPage: suspend (cursor: String?) -> Pair<List<T>, String?>,
    ): List<T> {
        val items = ArrayList<T>()
        val seenCursors = HashSet<String>()
        var cursor: String? = null
        var pageCount = 0
        do {
            check(++pageCount <= MAX_PAGES_PER_CATALOG) {
                "MCP server exceeded the catalog pagination safety limit"
            }
            val (pageItems, nextCursor) = fetchPage(cursor)
            items.addAll(pageItems)
            if (nextCursor != null) {
                check(seenCursors.add(nextCursor)) {
                    "MCP server returned a repeated pagination cursor"
                }
            }
            cursor = nextCursor
        } while (cursor != null)
        return items
    }

    private suspend fun <T> request(block: suspend () -> T): T {
        checkOpen()
        return withTimeout(config.requestTimeoutMillis) { block() }
    }

    private fun checkOpen() {
        check(!closed) { "MCP connection is closed" }
    }

    override suspend fun close() {
        if (closed) return
        closed = true
        var firstFailure: Throwable? = null
        try {
            client.close()
        } catch (failure: Throwable) {
            firstFailure = failure
        } finally {
            withContext(NonCancellable) {
                httpClient?.close()
                process?.let { running ->
                    try {
                        withContext(Dispatchers.IO) {
                            running.destroy()
                            if (!running.waitFor(2, TimeUnit.SECONDS)) {
                                running.destroyForcibly()
                                running.waitFor(2, TimeUnit.SECONDS)
                            }
                        }
                    } catch (failure: Throwable) {
                        if (firstFailure == null) firstFailure = failure
                    }
                }
            }
        }
        firstFailure?.let { throw it }
    }
}
