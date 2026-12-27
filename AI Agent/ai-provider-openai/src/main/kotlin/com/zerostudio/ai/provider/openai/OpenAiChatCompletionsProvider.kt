package com.zerostudio.ai.provider.openai

import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.api.ProviderAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job

class OpenAiProviderException(
    val statusCode: Int?,
    override val message: String,
    val requestId: String? = null,
    cause: Throwable? = null
) : IOException(message, cause)

class OpenAiChatCompletionsProvider(
    private val client: OkHttpClient,
    private val credentials: ProviderCredentialResolver,
    override val protocol: ProviderProtocol = ProviderProtocol.OPENAI_CHAT_COMPLETIONS
) : ProviderAdapter {
    init {
        require(protocol == ProviderProtocol.OPENAI_CHAT_COMPLETIONS ||
            protocol == ProviderProtocol.OPENAI_COMPATIBLE)
    }

    suspend fun complete(
        provider: ProviderProfile,
        request: OpenAiChatRequest
    ): OpenAiChatCompletion = withContext(Dispatchers.IO) {
        validate(provider, request)
        val httpRequest = buildRequest(provider, request.copy(stream = false))
        configuredClient(provider, streaming = false).newCall(httpRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpFailure(response, body)
            if (body.isBlank()) throw OpenAiProviderException(response.code, "Provider returned an empty response")
            val json = parseObject(body, "Invalid Chat Completions response")
            parseCompletion(json)
        }
    }

    suspend fun stream(
        provider: ProviderProfile,
        request: OpenAiChatRequest,
        onEvent: suspend (OpenAiStreamEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        validate(provider, request)
        val call = configuredClient(provider, streaming = true).newCall(
            buildRequest(provider, request.copy(stream = true))
        )
        val job = currentCoroutineContext()[Job]
        val cancellation = job?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw httpFailure(response, response.body?.string().orEmpty())
                }
                val source = response.body?.source()
                    ?: throw OpenAiProviderException(response.code, "Provider returned an empty stream")
                consumeSse(source, onEvent)
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private suspend fun validate(provider: ProviderProfile, request: OpenAiChatRequest) {
        require(provider.protocol == protocol) {
            "Chat Completions adapter for $protocol cannot serve ${provider.protocol}"
        }
        require(provider.enabled) { "Provider is disabled" }
        require(request.messages.isNotEmpty())
    }

    private suspend fun buildRequest(
        provider: ProviderProfile,
        request: OpenAiChatRequest
    ): Request {
        val url = endpoint(provider)
        val builder = Request.Builder()
            .url(url)
            .post(buildPayload(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", if (request.stream) "text/event-stream" else "application/json")
            .header("Content-Type", "application/json")
        provider.customHeaders.forEach { (name, value) -> builder.header(name, value) }
        val auth = provider.authentication
        when (auth.type) {
            ProviderAuthType.NONE -> Unit
            ProviderAuthType.BEARER -> {
                val secret = resolveSecret(auth.credentialRef)
                builder.header(
                    auth.headerName ?: "Authorization",
                    (auth.valuePrefix.ifBlank { "Bearer " }) + secret
                )
            }
            ProviderAuthType.API_KEY_HEADER -> {
                val secret = resolveSecret(auth.credentialRef)
                builder.header(auth.headerName ?: "X-API-Key", auth.valuePrefix + secret)
            }
            ProviderAuthType.API_KEY_QUERY -> {
                val secret = resolveSecret(auth.credentialRef)
                builder.url(
                    url.newBuilder()
                        .setQueryParameter(auth.queryName ?: "key", secret)
                        .build()
                )
            }
            ProviderAuthType.GOOGLE_API_KEY,
            ProviderAuthType.ANTHROPIC_API_KEY -> throw IllegalArgumentException(
                "Authentication type ${auth.type} is not valid for OpenAI Chat Completions"
            )
        }
        return builder.build()
    }

    private suspend fun resolveSecret(reference: String?): String {
        require(!reference.isNullOrBlank()) { "Provider credential reference is missing" }
        val value = credentials.resolve(reference)
            ?: throw IllegalStateException("Provider credential '$reference' is unavailable")
        require(value.isNotBlank()) { "Provider credential '$reference' is empty" }
        return value
    }

    private fun endpoint(provider: ProviderProfile): HttpUrl {
        val configuredPath = provider.protocolOptions["chatCompletionsPath"]
            ?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank)
            ?: "chat/completions"
        val base = provider.endpoint.baseUrl.trimEnd('/')
        val path = configuredPath.trim('/')
        val url = "$base/$path".toHttpUrl()
        val result = url.newBuilder()
        provider.endpoint.customQuery.forEach { (key, value) ->
            result.setQueryParameter(key, value)
        }
        return result.build()
    }

    private fun configuredClient(
        provider: ProviderProfile,
        streaming: Boolean
    ): OkHttpClient = client.newBuilder()
        .connectTimeout(provider.endpoint.connectTimeoutMillis, TimeUnit.MILLISECONDS)
        .callTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
        .readTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
        .build()

    private fun buildPayload(request: OpenAiChatRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("messages", request.messages)
        request.temperature?.let { put("temperature", it) }
        request.topP?.let { put("top_p", it) }
        request.maxOutputTokens?.let { put(request.tokenLimitField, it) }
        request.reasoningEffort?.let { put("reasoning_effort", it) }
        request.tools?.let { put("tools", it) }
        request.toolChoice?.let { put("tool_choice", it) }
        request.responseFormat?.let { put("response_format", it) }
        put("stream", request.stream)
        if (request.stream && request.includeUsage) {
            put("stream_options", buildJsonObject { put("include_usage", true) })
        }
        request.customBody.forEach { (key, value) -> put(key, value) }
    }



    private suspend fun consumeSse(
        source: BufferedSource,
        onEvent: suspend (OpenAiStreamEvent) -> Unit
    ) {
        var eventName: String? = null
        var completionSent = false
        val data = StringBuilder()
        while (!source.exhausted() && currentCoroutineContext().isActive) {
            val line = source.readUtf8Line() ?: break
            if (line.isEmpty()) {
                val payload = data.toString()
                if (payload == "[DONE]") {
                    onEvent(OpenAiStreamEvent.Completed)
                    completionSent = true
                } else {
                    dispatchSse(eventName, payload, onEvent)
                }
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
        if (data.isNotEmpty()) {
            val payload = data.toString()
            if (payload == "[DONE]") {
                onEvent(OpenAiStreamEvent.Completed)
                completionSent = true
            } else {
                dispatchSse(eventName, payload, onEvent)
            }
        }
        // Chat Completions requires the [DONE] sentinel. EOF without it is an interrupted stream.
    }

    private suspend fun dispatchSse(
        eventName: String?,
        data: String,
        onEvent: suspend (OpenAiStreamEvent) -> Unit
    ) {
        if (data.isBlank()) return
        val root = parseObject(data, "Invalid Chat Completions stream event")
        if (eventName == "error" || root["error"] != null) {
            val errorMessage = runCatching {
                root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            }.getOrNull().orEmpty().ifBlank { "Provider emitted an SSE error event" }
            throw OpenAiProviderException(null, errorMessage.take(2_000))
        }
        val choices = root["choices"] as? JsonArray
        val choice = choices?.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() }
        val delta = choice?.get("delta")?.let { runCatching { it.jsonObject }.getOrNull() }
        delta?.string("content")?.takeIf(String::isNotEmpty)?.let {
            onEvent(OpenAiStreamEvent.TextDelta(it))
        }
        (delta?.string("reasoning_content") ?: delta?.string("reasoning"))
            ?.takeIf(String::isNotEmpty)?.let {
                onEvent(OpenAiStreamEvent.ReasoningDelta(it))
            }
        val toolCalls = delta?.get("tool_calls") as? JsonArray
        toolCalls?.forEach { element ->
            val item = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
            val function = item["function"]?.let { runCatching { it.jsonObject }.getOrNull() }
            onEvent(
                OpenAiStreamEvent.ToolCallDelta(
                    index = item["index"]?.jsonPrimitive?.intOrNull ?: 0,
                    id = item.string("id"),
                    name = function?.string("name"),
                    arguments = function?.string("arguments")
                )
            )
        }
        val finish = choice?.string("finish_reason")
        val usage = root["usage"]?.let { runCatching { parseUsage(it.jsonObject) }.getOrNull() }
        if (finish != null || usage != null) onEvent(OpenAiStreamEvent.Finished(finish, usage))
        if (choice == null && eventName != null) {
            onEvent(OpenAiStreamEvent.ProviderEvent(eventName, data))
        }
    }

    private fun parseCompletion(root: JsonObject): OpenAiChatCompletion {
        val choice = (root["choices"] as? JsonArray)
            ?.firstOrNull()?.jsonObject
            ?: throw OpenAiProviderException(null, "Chat Completions response has no choices")
        val message = choice["message"]?.jsonObject ?: JsonObject(emptyMap())
        val tools = (message["tool_calls"] as? JsonArray).orEmpty().mapNotNull { item ->
            val value = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val function = value["function"]?.let { runCatching { it.jsonObject }.getOrNull() }
            OpenAiToolCall(
                id = value.string("id").orEmpty(),
                name = function?.string("name").orEmpty(),
                arguments = function?.string("arguments").orEmpty()
            )
        }
        return OpenAiChatCompletion(
            id = root.string("id"),
            model = root.string("model"),
            content = message["content"]?.let(::contentText).orEmpty(),
            reasoning = message.string("reasoning_content") ?: message.string("reasoning"),
            finishReason = choice.string("finish_reason"),
            toolCalls = tools,
            usage = root["usage"]?.let { runCatching { parseUsage(it.jsonObject) }.getOrNull() },
            raw = root
        )
    }

    private fun contentText(value: JsonElement): String = when {
        value is JsonPrimitive && value.isString -> value.content
        value is JsonArray -> value.mapNotNull { item ->
            val objectValue = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            objectValue["text"]?.jsonPrimitive?.contentOrNull
        }.joinToString("")
        else -> ""
    }

    private fun parseUsage(value: JsonObject): OpenAiTokenUsage = OpenAiTokenUsage(
        promptTokens = value["prompt_tokens"]?.jsonPrimitive?.longOrNull ?: 0,
        completionTokens = value["completion_tokens"]?.jsonPrimitive?.longOrNull ?: 0,
        totalTokens = value["total_tokens"]?.jsonPrimitive?.longOrNull ?: 0,
        cachedPromptTokens = value["prompt_tokens_details"]?.jsonObject
            ?.get("cached_tokens")?.jsonPrimitive?.longOrNull,
        reasoningTokens = value["completion_tokens_details"]?.jsonObject
            ?.get("reasoning_tokens")?.jsonPrimitive?.longOrNull
    )

    private fun httpFailure(response: Response, body: String): OpenAiProviderException {
        val message = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: root["message"]?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty().ifBlank {
            "OpenAI Chat Completions request failed with HTTP ${response.code}"
        }
        return OpenAiProviderException(
            response.code,
            message.take(2_000),
            response.header("x-request-id") ?: response.header("request-id")
        )
    }

    private fun parseObject(body: String, message: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Exception) {
        throw OpenAiProviderException(null, message, cause = failure)
    }

    private fun JsonObject.string(name: String): String? =
        this[name]?.jsonPrimitive?.contentOrNull

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
