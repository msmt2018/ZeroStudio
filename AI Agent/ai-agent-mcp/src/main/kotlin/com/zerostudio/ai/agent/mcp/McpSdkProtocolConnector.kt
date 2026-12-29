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
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.GetPromptRequest
import io.modelcontextprotocol.kotlin.sdk.types.GetPromptRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ListPromptsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListResourcesRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.PaginatedRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceRequest
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceRequestParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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
 * The SDK owns JSON-RPC framing, initialize/initialized handshake, negotiated protocol
 * version, server capabilities, and transport message processing. This adapter maps those
 * SDK models to the stable ZeroStudio Agent MCP contracts.
 */
class McpSdkProtocolConnector(
    private val credentialResolver: McpCredentialResolver = McpCredentialResolver { null },
    private val clientName: String = "ZeroStudio",
    private val clientVersion: String = "1.0.0",
) : McpProtocolConnector {
    override suspend fun connect(config: McpServerConfig): McpProtocolConnection {
        require(config.enabled) { "Cannot start a disabled MCP server" }
        val authorizationValue = config.credentialReference
            ?.let(credentialResolver::resolveAuthorizationValue)

        val client = Client(
            clientInfo = Implementation(
                name = clientName,
                version = clientVersion,
            )
        )
        var httpClient: HttpClient? = null
        var process: Process? = null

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
                                authorizationValue?.let { append(HttpHeaders.Authorization, it) }
                            }
                        },
                    )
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
                                authorizationValue?.let { append(HttpHeaders.Authorization, it) }
                            }
                        },
                    )
                }

                McpTransportKind.STDIO -> {
                    require(authorizationValue == null && config.headers.isEmpty()) {
                        "HTTP headers and credential references are not valid for STDIO MCP servers"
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

            withTimeout(config.requestTimeoutMillis) {
                client.connect(transport)
            }
            return SdkMcpProtocolConnection(
                config = config,
                client = client,
                httpClient = httpClient,
                process = process,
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
) : McpProtocolConnection {
    private var closed = false

    override suspend fun initialize(): McpServerIdentity {
        checkOpen()
        val server = requireNotNull(client.serverVersion) {
            "MCP SDK completed connect without server implementation metadata"
        }
        // SDK 0.16.0 validates the server response against its supported versions,
        // but does not expose the selected response version on Client. Keep it unknown
        // rather than reporting the requested version as if it were the negotiated value.
        return McpServerIdentity(
            name = server.name,
            version = server.version,
            protocolVersion = null,
        )
    }

    override suspend fun listTools(): List<McpRemoteTool> = request {
        val remoteTools = collectPages { cursor ->
            val pageRequest = ListToolsRequest(
                params = cursor?.let { PaginatedRequestParams(cursor = it) },
            )
            val page = client.listTools(pageRequest)
            page.tools to page.nextCursor
        }
        remoteTools.map { tool ->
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
            )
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
            val page = client.listResources(pageRequest)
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
            ReadResourceRequest(ReadResourceRequestParams(uri))
        )
        McpResourceReadResult(
            contents = result.contents.map { McpJson.encodeToJsonElement(it) }
        )
    }

    override suspend fun listPrompts(): List<McpRemotePrompt> = request {
        collectPages { cursor ->
            val pageRequest = ListPromptsRequest(
                params = cursor?.let(::PaginatedRequestParams),
            )
            val page = client.listPrompts(pageRequest)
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
            )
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
