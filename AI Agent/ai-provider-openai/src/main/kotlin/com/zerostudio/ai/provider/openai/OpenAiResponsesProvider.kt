package com.zerostudio.ai.provider.openai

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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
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

class OpenAiResponsesProviderException(
    val statusCode: Int?,
    override val message: String,
    val requestId: String? = null,
    cause: Throwable? = null
) : IOException(message, cause)

class OpenAiResponsesProvider(
    private val client: OkHttpClient,
    private val credentials: ProviderCredentialResolver
) : ProviderAdapter {
    override val protocol: ProviderProtocol = ProviderProtocol.OPENAI_RESPONSES

    suspend fun create(
        provider: ProviderProfile,
        request: OpenAiResponsesRequest
    ): OpenAiResponsesResult = withContext(Dispatchers.IO) {
        validate(provider, request)
        val httpRequest = buildRequest(provider, request.copy(stream = false))
        clientFor(provider, streaming = false).newCall(httpRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpFailure(response, body)
            if (body.isBlank()) {
                throw OpenAiResponsesProviderException(response.code, "Responses API returned an empty body")
            }
            parseResult(parseObject(body, "Invalid Responses API response"))
        }
    }

    suspend fun stream(
        provider: ProviderProfile,
        request: OpenAiResponsesRequest,
        onEvent: suspend (OpenAiResponsesEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        validate(provider, request)
        val call = clientFor(provider, streaming = true).newCall(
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
                    ?: throw OpenAiResponsesProviderException(response.code, "Responses API returned an empty stream")
                consumeSse(source, onEvent)
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private fun validate(provider: ProviderProfile, request: OpenAiResponsesRequest) {
        require(provider.protocol == ProviderProtocol.OPENAI_RESPONSES) {
            "OpenAI Responses adapter cannot serve protocol ${provider.protocol}"
        }
        require(provider.enabled) { "Provider is disabled" }
        require(request.input.isNotEmpty())
    }

    private suspend fun buildRequest(
        provider: ProviderProfile,
        request: OpenAiResponsesRequest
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
                "Authentication type ${auth.type} is not valid for OpenAI Responses"
            )
        }
        return builder.build()
    }

    private suspend fun resolveSecret(reference: String?): String {
        require(!reference.isNullOrBlank()) { "Provider credential reference is missing" }
        val secret = credentials.resolve(reference)
            ?: throw IllegalStateException("Provider credential '$reference' is unavailable")
        require(secret.isNotBlank()) { "Provider credential '$reference' is empty" }
        return secret
    }

    private fun endpoint(provider: ProviderProfile): HttpUrl {
        val configuredPath = provider.protocolOptions["responsesPath"]
            ?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank)
            ?: "responses"
        val url = "${provider.endpoint.baseUrl.trimEnd('/')}/${configuredPath.trim('/')}".toHttpUrl()
        val result = url.newBuilder()
        provider.endpoint.customQuery.forEach { (key, value) -> result.setQueryParameter(key, value) }
        return result.build()
    }

    private fun clientFor(provider: ProviderProfile, streaming: Boolean): OkHttpClient =
        client.newBuilder()
            .connectTimeout(provider.endpoint.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(
                if (streaming) 0 else provider.endpoint.requestTimeoutMillis,
                TimeUnit.MILLISECONDS
            )
            .readTimeout(
                if (streaming) 0 else provider.endpoint.requestTimeoutMillis,
                TimeUnit.MILLISECONDS
            )
            .build()

    private fun buildPayload(request: OpenAiResponsesRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("input", request.input)
        request.instructions?.let { put("instructions", it) }
        request.maxOutputTokens?.let { put("max_output_tokens", it) }
        request.temperature?.let { put("temperature", it) }
        request.topP?.let { put("top_p", it) }
        request.tools?.let { put("tools", it) }
        request.toolChoice?.let { put("tool_choice", it) }
        request.reasoning?.let { put("reasoning", it) }
        if (request.include.isNotEmpty()) {
            put("include", JsonArray(request.include.map { JsonPrimitive(it) }))
        }
        request.metadata?.let { put("metadata", it) }
        put("stream", request.stream)
        put("store", request.store)
        request.customBody.forEach { (key, value) -> put(key, value) }
    }

    private suspend fun consumeSse(
        source: BufferedSource,
        onEvent: suspend (OpenAiResponsesEvent) -> Unit
    ) {
        var eventName: String? = null
        val data = StringBuilder()
        var completed = false

        suspend fun dispatch(name: String?, payload: String) {
            if (payload.isBlank()) return
            if (payload == "[DONE]") {
                // A clean response.completed event or [DONE] sentinel is required; EOF alone is interruption.
                completed = true
                return
            }
            val root = parseObject(payload, "Invalid Responses API stream event")
            val eventType = name ?: root.string("type")
            if (eventType == "error" || root["error"] != null) {
                throw streamFailure(root, "Responses API emitted an error event")
            }
            when (eventType) {
                "response.output_text.delta" -> {
                    onEvent(
                        OpenAiResponsesEvent.TextDelta(
                            root.string("item_id"),
                            root.int("output_index"),
                            root.string("delta").orEmpty()
                        )
                    )
                }
                "response.reasoning_summary_text.delta" -> {
                    onEvent(
                        OpenAiResponsesEvent.ReasoningDelta(
                            root.string("item_id"),
                            root.int("summary_index"),
                            root.string("delta").orEmpty()
                        )
                    )
                }
                "response.output_item.added" -> {
                    val item = root["item"]?.asObject() ?: JsonObject(emptyMap())
                    if (item.string("type") == "function_call") {
                        onEvent(
                            OpenAiResponsesEvent.FunctionCallStarted(
                                item.string("id"),
                                root.int("output_index"),
                                item.string("call_id"),
                                item.string("name")
                            )
                        )
                    } else {
                        onEvent(OpenAiResponsesEvent.ProviderEvent(name, payload))
                    }
                }
                "response.function_call_arguments.delta" -> {
                    onEvent(
                        OpenAiResponsesEvent.FunctionArgumentsDelta(
                            root.string("item_id"),
                            root.int("output_index"),
                            root.string("delta").orEmpty()
                        )
                    )
                }
                "response.output_item.done" -> {
                    val item = root["item"]?.asObject()
                    if (item?.string("type") == "function_call") {
                        onEvent(OpenAiResponsesEvent.FunctionCallCompleted(parseFunctionCall(item)))
                    } else {
                        onEvent(OpenAiResponsesEvent.ProviderEvent(name, payload))
                    }
                }
                "response.completed" -> {
                    val response = root["response"]?.asObject() ?: root
                    onEvent(
                        OpenAiResponsesEvent.Lifecycle(
                            name ?: "response.completed",
                            response.string("id"),
                            response.string("status")
                        )
                    )
                    if (!completed) onEvent(OpenAiResponsesEvent.Completed(parseResult(response)))
                    completed = true
                }
                "response.failed" -> {
                    val response = root["response"]?.asObject() ?: root
                    onEvent(
                        OpenAiResponsesEvent.Lifecycle(
                            eventType,
                            response.string("id"),
                            response.string("status")
                        )
                    )
                    throw streamFailure(response, "Responses API generation failed")
                }
                "response.incomplete" -> {
                    val response = root["response"]?.asObject() ?: root
                    onEvent(
                        OpenAiResponsesEvent.Lifecycle(
                            eventType,
                            response.string("id"),
                            response.string("status")
                        )
                    )
                    if (!completed) onEvent(OpenAiResponsesEvent.Completed(parseResult(response)))
                    completed = true
                }
                "response.created", "response.in_progress", "response.queued" -> {
                    val response = root["response"]?.asObject() ?: root
                    onEvent(
                        OpenAiResponsesEvent.Lifecycle(
                            name ?: "response.lifecycle",
                            response.string("id"),
                            response.string("status")
                        )
                    )
                }
                else -> onEvent(OpenAiResponsesEvent.ProviderEvent(name, payload))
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
        if (!completed) onEvent(OpenAiResponsesEvent.Completed(null))
    }

    private fun parseResult(root: JsonObject): OpenAiResponsesResult {
        val output = root["output"] as? JsonArray ?: JsonArray(emptyList())
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val calls = mutableListOf<OpenAiResponseFunctionCall>()
        output.forEach { element ->
            val item = element.asObject() ?: return@forEach
            when (item.string("type")) {
                "message" -> {
                    val content = item["content"] as? JsonArray ?: JsonArray(emptyList())
                    content.forEach blockLoop@{ blockElement ->
                        val block = blockElement.asObject() ?: return@blockLoop
                        when (block.string("type")) {
                            "output_text" -> text.append(block.string("text").orEmpty())
                            "refusal" -> text.append(block.string("refusal").orEmpty())
                        }
                    }
                }
                "reasoning" -> {
                    val summaries = item["summary"] as? JsonArray ?: JsonArray(emptyList())
                    summaries.forEach { summary ->
                        summary.asObject()?.string("text")?.let(reasoning::append)
                    }
                }
                "function_call" -> calls += parseFunctionCall(item)
            }
        }
        return OpenAiResponsesResult(
            id = root.string("id"),
            model = root.string("model"),
            status = root.string("status"),
            outputText = text.toString(),
            reasoningSummary = reasoning.toString().takeIf { it.isNotEmpty() },
            functionCalls = calls,
            usage = root["usage"]?.asObject()?.let(::parseUsage),
            raw = root
        )
    }

    private fun parseFunctionCall(item: JsonObject) = OpenAiResponseFunctionCall(
        id = item.string("id"),
        callId = item.string("call_id").orEmpty(),
        name = item.string("name").orEmpty(),
        arguments = item.string("arguments").orEmpty()
    )

    private fun parseUsage(value: JsonObject) = OpenAiResponsesUsage(
        inputTokens = value.long("input_tokens") ?: 0L,
        outputTokens = value.long("output_tokens") ?: 0L,
        totalTokens = value.long("total_tokens") ?: 0L,
        cachedInputTokens = value["input_tokens_details"]?.asObject()?.long("cached_tokens"),
        reasoningTokens = value["output_tokens_details"]?.asObject()?.long("reasoning_tokens")
    )

    private fun httpFailure(response: Response, body: String): OpenAiResponsesProviderException {
        val root = runCatching { parseObject(body, "Invalid error body") }.getOrNull()
        val message = root?.get("error")?.asObject()?.string("message")
            ?: root?.string("message")
            ?: "OpenAI Responses request failed with HTTP ${response.code}"
        return OpenAiResponsesProviderException(
            response.code,
            message.take(2_000),
            response.header("x-request-id") ?: response.header("request-id")
        )
    }

    private fun streamFailure(root: JsonObject, fallback: String): OpenAiResponsesProviderException {
        val error = root["error"]?.asObject()
        return OpenAiResponsesProviderException(
            null,
            (error?.string("message") ?: root.string("message") ?: fallback).take(2_000),
            error?.string("request_id") ?: root.string("request_id")
        )
    }

    private fun parseObject(body: String, message: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Exception) {
        throw OpenAiResponsesProviderException(null, message, cause = failure)
    }

    private fun JsonElement.asObject(): JsonObject? = runCatching { jsonObject }.getOrNull()
    private fun JsonObject.string(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    private fun JsonObject.int(key: String): Int? =
        this[key]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
    private fun JsonObject.long(key: String): Long? =
        this[key]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
