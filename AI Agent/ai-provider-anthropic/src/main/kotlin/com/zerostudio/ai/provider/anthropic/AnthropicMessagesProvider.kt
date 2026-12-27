package com.zerostudio.ai.provider.anthropic

import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.api.ProviderAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.parseToJsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit

class AnthropicMessagesProviderException(
    val statusCode: Int?,
    override val message: String,
    val requestId: String? = null,
    val errorType: String? = null,
    cause: Throwable? = null
) : IOException(message, cause)

class AnthropicMessagesProvider(
    private val client: OkHttpClient,
    private val credentials: ProviderCredentialResolver
) : ProviderAdapter {
    override val protocol: ProviderProtocol = ProviderProtocol.ANTHROPIC_MESSAGES

    suspend fun create(
        provider: ProviderProfile,
        request: AnthropicMessagesRequest
    ): AnthropicMessagesResult = withContext(Dispatchers.IO) {
        validate(provider, request)
        val httpRequest = buildRequest(provider, request.copy(stream = false))
        configuredClient(provider, streaming = false).newCall(httpRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpFailure(response, body)
            if (body.isBlank()) throw AnthropicMessagesProviderException(response.code, "Anthropic returned an empty response")
            parseResult(parseObject(body, "Invalid Anthropic Messages response"))
        }
    }

    suspend fun stream(
        provider: ProviderProfile,
        request: AnthropicMessagesRequest,
        onEvent: suspend (AnthropicMessagesEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        validate(provider, request)
        val call = configuredClient(provider, streaming = true).newCall(
            buildRequest(provider, request.copy(stream = true))
        )
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw httpFailure(response, response.body?.string().orEmpty())
                val source = response.body?.source()
                    ?: throw AnthropicMessagesProviderException(response.code, "Anthropic returned an empty stream")
                consumeSse(source, onEvent)
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private fun validate(provider: ProviderProfile, request: AnthropicMessagesRequest) {
        require(provider.protocol == ProviderProtocol.ANTHROPIC_MESSAGES) {
            "Anthropic Messages adapter cannot serve protocol ${provider.protocol}"
        }
        require(provider.enabled) { "Provider is disabled" }
        require(request.messages.isNotEmpty())
    }

    private suspend fun buildRequest(
        provider: ProviderProfile,
        request: AnthropicMessagesRequest
    ): Request {
        val url = endpoint(provider)
        val builder = Request.Builder()
            .url(url)
            .post(buildPayload(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", if (request.stream) "text/event-stream" else "application/json")
            .header("Content-Type", "application/json")
            .header("anthropic-version", provider.protocolOptions["anthropicVersion"]
                ?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: DEFAULT_API_VERSION)

        provider.protocolOptions["anthropicBeta"]?.let { beta ->
            beta.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank)?.let {
                builder.header("anthropic-beta", it)
            }
        }
        provider.customHeaders.forEach { (name, value) -> builder.header(name, value) }

        when (provider.authentication.type) {
            ProviderAuthType.NONE -> Unit
            ProviderAuthType.ANTHROPIC_API_KEY,
            ProviderAuthType.API_KEY_HEADER -> {
                val secret = resolveSecret(provider.authentication.credentialRef)
                builder.header(provider.authentication.headerName ?: "x-api-key", secret)
            }
            else -> throw IllegalArgumentException(
                "Authentication type ${provider.authentication.type} is not valid for Anthropic Messages"
            )
        }
        return builder.build()
    }

    private suspend fun resolveSecret(reference: String?): String {
        require(!reference.isNullOrBlank()) { "Anthropic credential reference is missing" }
        val secret = credentials.resolve(reference)
            ?: throw IllegalStateException("Anthropic credential '$reference' is unavailable")
        require(secret.isNotBlank()) { "Anthropic credential '$reference' is empty" }
        return secret
    }

    private fun endpoint(provider: ProviderProfile): HttpUrl {
        val path = provider.protocolOptions["messagesPath"]
            ?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: "v1/messages"
        val url = "${provider.endpoint.baseUrl.trimEnd('/')}/${path.trim('/')}".toHttpUrl()
        return url.newBuilder().apply {
            provider.endpoint.customQuery.forEach { (key, value) -> setQueryParameter(key, value) }
        }.build()
    }

    private fun configuredClient(provider: ProviderProfile, streaming: Boolean): OkHttpClient =
        client.newBuilder()
            .connectTimeout(provider.endpoint.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .readTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .build()

    private fun buildPayload(request: AnthropicMessagesRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("messages", request.messages)
        put("max_tokens", request.maxTokens)
        request.system?.let { put("system", it) }
        request.metadata?.let { put("metadata", it) }
        if (request.stopSequences.isNotEmpty()) put("stop_sequences", JsonArray(request.stopSequences.map(::JsonPrimitive)))
        request.temperature?.let { put("temperature", it) }
        request.topK?.let { put("top_k", it) }
        request.topP?.let { put("top_p", it) }
        request.tools?.let { put("tools", it) }
        request.toolChoice?.let { put("tool_choice", it) }
        request.thinking?.let { put("thinking", it) }
        put("stream", request.stream)
        request.customBody.forEach { (key, value) -> put(key, value) }
    }

    private suspend fun consumeSse(
        source: BufferedSource,
        onEvent: suspend (AnthropicMessagesEvent) -> Unit
    ) {
        var eventName: String? = null
        val data = StringBuilder()
        var messageId: String? = null
        var model: String? = null
        var role: String? = null
        var stopReason: String? = null
        var stopSequence: String? = null
        var usage: AnthropicUsage? = null
        val blocks = linkedMapOf<Int, MutableMap<String, JsonElement>>()
        var stopped = false

        suspend fun dispatch(name: String?, payload: String) {
            if (payload.isBlank()) return
            val event = name ?: runCatching { parseObject(payload, "Invalid Anthropic SSE event").string("type") }.getOrNull()
            val root = parseObject(payload, "Invalid Anthropic SSE event")
            if (event == "error" || root.string("type") == "error") {
                val error = root["error"]?.asObject()
                throw AnthropicMessagesProviderException(
                    null,
                    error?.string("message") ?: "Anthropic emitted an SSE error event",
                    errorType = error?.string("type")
                )
            }
            when (event) {
                "message_start" -> {
                    val message = root["message"]?.asObject() ?: JsonObject(emptyMap())
                    messageId = message.string("id")
                    model = message.string("model")
                    role = message.string("role")
                    usage = message["usage"]?.asObject()?.let(::parseUsage)
                    onEvent(AnthropicMessagesEvent.MessageStarted(messageId, model, usage))
                }
                "content_block_start" -> {
                    val index = root.int("index") ?: 0
                    val block = root["content_block"]?.asObject() ?: JsonObject(emptyMap())
                    blocks[index] = block.toMutableMap()
                    onEvent(AnthropicMessagesEvent.ContentBlockStarted(index, parseBlock(index, block)))
                }
                "content_block_delta" -> {
                    val index = root.int("index") ?: 0
                    val delta = root["delta"]?.asObject() ?: JsonObject(emptyMap())
                    val accumulated = blocks.getOrPut(index) { mutableMapOf() }
                    when (delta.string("type")) {
                        "text_delta" -> {
                            val piece = delta.string("text").orEmpty()
                            accumulated["text"] = JsonPrimitive(accumulated.string("text").orEmpty() + piece)
                            onEvent(AnthropicMessagesEvent.TextDelta(index, piece))
                        }
                        "thinking_delta" -> {
                            val piece = delta.string("thinking").orEmpty()
                            accumulated["thinking"] = JsonPrimitive(accumulated.string("thinking").orEmpty() + piece)
                            onEvent(AnthropicMessagesEvent.ThinkingDelta(index, piece))
                        }
                        "signature_delta" -> {
                            val piece = delta.string("signature").orEmpty()
                            accumulated["signature"] = JsonPrimitive(accumulated.string("signature").orEmpty() + piece)
                            onEvent(AnthropicMessagesEvent.SignatureDelta(index, piece))
                        }
                        "input_json_delta" -> {
                            val piece = delta.string("partial_json").orEmpty()
                            accumulated["__partial_json"] = JsonPrimitive(accumulated.string("__partial_json").orEmpty() + piece)
                            onEvent(AnthropicMessagesEvent.InputJsonDelta(index, piece))
                        }
                        else -> onEvent(AnthropicMessagesEvent.ProviderEvent(event, payload))
                    }
                }
                "content_block_stop" -> onEvent(AnthropicMessagesEvent.ContentBlockStopped(root.int("index") ?: 0))
                "message_delta" -> {
                    val delta = root["delta"]?.asObject() ?: JsonObject(emptyMap())
                    stopReason = delta.string("stop_reason") ?: stopReason
                    stopSequence = delta.string("stop_sequence") ?: stopSequence
                    usage = mergeUsage(usage, root["usage"]?.asObject()?.let(::parseUsage))
                    onEvent(AnthropicMessagesEvent.MessageDelta(stopReason, stopSequence, usage))
                }
                "message_stop" -> {
                    stopped = true
                    onEvent(
                        AnthropicMessagesEvent.MessageStopped(
                            AnthropicMessagesResult(
                                id = messageId,
                                model = model,
                                role = role,
                                content = blocks.map { (index, fields) ->
                                    parseBlock(index, JsonObject(fields))
                                },
                                stopReason = stopReason,
                                stopSequence = stopSequence,
                                usage = usage,
                                raw = JsonObject(emptyMap())
                            )
                        )
                    )
                }
                else -> onEvent(AnthropicMessagesEvent.ProviderEvent(event, payload))
            }
        }

        while (!source.exhausted() && currentCoroutineContext().isActive) {
            val line = source.readUtf8Line() ?: break
            if (line.isEmpty()) {
                dispatch(eventName, data.toString())
                eventName = null
                data.setLength(0)
                continue
            }
            if (line.startsWith(':')) continue
            val separator = line.indexOf(':')
            val field = if (separator >= 0) line.substring(0, separator) else line
            val value = if (separator >= 0) line.substring(separator + 1).removePrefix(" ") else ""
            when (field) {
                "event" -> eventName = value
                "data" -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(value)
                }
            }
        }
        if (data.isNotEmpty()) dispatch(eventName, data.toString())
        if (!stopped) onEvent(AnthropicMessagesEvent.MessageStopped(null))
    }

    private fun parseResult(root: JsonObject): AnthropicMessagesResult {
        val content = (root["content"] as? JsonArray).orEmpty().mapIndexedNotNull { index, item ->
            item.asObject()?.let { parseBlock(index, it) }
        }
        return AnthropicMessagesResult(
            id = root.string("id"),
            model = root.string("model"),
            role = root.string("role"),
            content = content,
            stopReason = root.string("stop_reason"),
            stopSequence = root.string("stop_sequence"),
            usage = root["usage"]?.asObject()?.let(::parseUsage),
            raw = root
        )
    }

    private fun parseBlock(index: Int, block: JsonObject) = AnthropicContentBlock(
        index = index,
        type = block.string("type").orEmpty(),
        text = block.string("text"),
        thinking = block.string("thinking"),
        signature = block.string("signature"),
        id = block.string("id"),
        name = block.string("name"),
        input = block["input"] ?: block.string("__partial_json")?.let { partial ->
            runCatching { json.parseToJsonElement(partial) }.getOrNull()
        },
        raw = block
    )

    private fun parseUsage(value: JsonObject) = AnthropicUsage(
        inputTokens = value.long("input_tokens") ?: 0,
        outputTokens = value.long("output_tokens") ?: 0,
        cacheCreationInputTokens = value.long("cache_creation_input_tokens"),
        cacheReadInputTokens = value.long("cache_read_input_tokens")
    )

    private fun mergeUsage(old: AnthropicUsage?, new: AnthropicUsage?): AnthropicUsage? {
        if (old == null) return new
        if (new == null) return old
        return AnthropicUsage(
            inputTokens = if (new.inputTokens != 0L) new.inputTokens else old.inputTokens,
            outputTokens = if (new.outputTokens != 0L) new.outputTokens else old.outputTokens,
            cacheCreationInputTokens = new.cacheCreationInputTokens ?: old.cacheCreationInputTokens,
            cacheReadInputTokens = new.cacheReadInputTokens ?: old.cacheReadInputTokens
        )
    }

    private fun httpFailure(response: Response, body: String): AnthropicMessagesProviderException {
        val root = runCatching { parseObject(body, "Invalid Anthropic error body") }.getOrNull()
        val error = root?.get("error")?.asObject()
        return AnthropicMessagesProviderException(
            response.code,
            error?.string("message") ?: "Anthropic Messages request failed with HTTP ${response.code}",
            response.header("request-id") ?: response.header("x-request-id"),
            error?.string("type")
        )
    }

    private fun parseObject(body: String, message: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Exception) {
        throw AnthropicMessagesProviderException(null, message, cause = failure)
    }

    private fun JsonElement.asObject(): JsonObject? = runCatching { jsonObject }.getOrNull()
    private fun JsonObject.string(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun Map<String, JsonElement>.string(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    private fun JsonObject.int(key: String): Int? =
        this[key]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
    private fun JsonObject.long(key: String): Long? =
        this[key]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }

    companion object {
        private const val DEFAULT_API_VERSION = "2023-06-01"
        private val json = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
