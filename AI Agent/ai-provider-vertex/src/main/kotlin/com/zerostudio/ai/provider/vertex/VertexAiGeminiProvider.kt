package com.zerostudio.ai.provider.vertex

import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.api.ProviderAdapter
import com.zerostudio.ai.provider.gemini.GeminiGenerateContentRequest
import com.zerostudio.ai.provider.gemini.GeminiGenerateContentResult
import com.zerostudio.ai.provider.gemini.GeminiProviderException
import com.zerostudio.ai.provider.gemini.GeminiStreamEvent
import com.zerostudio.ai.provider.gemini.GeminiGenerateContentProvider
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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

class VertexAiProviderException(
    val statusCode: Int?,
    override val message: String,
    val requestId: String? = null,
    val googleStatus: String? = null,
    val googleErrorCode: Int? = null,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * Native Vertex AI publisher-model adapter.
 *
 * This class intentionally owns its Vertex endpoint and OAuth authorization flow. It
 * never delegates HTTP execution to the Gemini Developer API adapter. Gemini's request
 * and response value objects are reused as protocol-neutral representations of the
 * GenerateContent payload and candidate data.
 */
class VertexAiGeminiProvider(
    private val client: OkHttpClient,
    private val accessTokens: VertexAccessTokenProvider
) : ProviderAdapter {
    override val protocol: ProviderProtocol = ProviderProtocol.VERTEX_AI_GEMINI

    suspend fun generate(
        provider: ProviderProfile,
        request: GeminiGenerateContentRequest
    ): GeminiGenerateContentResult = withContext(Dispatchers.IO) {
        validate(provider)
        val token = resolveToken(provider)
        val httpRequest = buildRequest(provider, request, token, streaming = false)
        configuredClient(provider, streaming = false).newCall(httpRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpFailure(response, body)
            if (body.isBlank()) throw VertexAiProviderException(response.code, "Vertex AI returned an empty response")
            parseResult(parseObject(body, "Invalid Vertex AI generateContent response"))
        }
    }

    suspend fun stream(
        provider: ProviderProfile,
        request: GeminiGenerateContentRequest,
        onEvent: suspend (GeminiStreamEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        validate(provider)
        val token = resolveToken(provider)
        val call = configuredClient(provider, streaming = true)
            .newCall(buildRequest(provider, request, token, streaming = true))
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw httpFailure(response, response.body?.string().orEmpty())
                val source = response.body?.source()
                    ?: throw VertexAiProviderException(response.code, "Vertex AI returned an empty stream")
                consumeSse(source, onEvent)
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private fun validate(provider: ProviderProfile) {
        require(provider.protocol == ProviderProtocol.VERTEX_AI_GEMINI) {
            "Vertex AI adapter cannot serve protocol ${provider.protocol}"
        }
        require(provider.enabled) { "Provider is disabled" }
    }

    private suspend fun resolveToken(provider: ProviderProfile): String {
        val token = accessTokens.accessToken(provider)
        require(token.isNotBlank()) { "Vertex AI access token is empty" }
        return token
    }

    private suspend fun buildRequest(
        provider: ProviderProfile,
        request: GeminiGenerateContentRequest,
        token: String,
        streaming: Boolean
    ): Request {
        val url = endpoint(provider, request.model, streaming)
        val builder = Request.Builder()
            .url(url)
            .post(payload(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $token")
            .header("Accept", if (streaming) "text/event-stream" else "application/json")
            .header("Content-Type", "application/json")
        provider.customHeaders.forEach { (name, value) ->
            require(!name.equals("Authorization", ignoreCase = true)) {
                "Authorization must be supplied by VertexAccessTokenProvider"
            }
            builder.header(name, value)
        }
        return builder.build()
    }

    private fun endpoint(
        provider: ProviderProfile,
        model: String,
        streaming: Boolean
    ): HttpUrl {
        val options = provider.protocolOptions
        val project = option(options, "projectId")
            ?: throw IllegalArgumentException("Vertex AI protocolOptions.projectId is required")
        val location = option(options, "location")
            ?: throw IllegalArgumentException("Vertex AI protocolOptions.location is required")
        val apiVersion = option(options, "apiVersion") ?: "v1"
        val publisher = option(options, "publisher") ?: "google"
        require(model.isNotBlank() && !model.contains('/')) { "Model must be a model ID" }

        val path = "$apiVersion/projects/$project/locations/$location/publishers/$publisher/models/$model:" +
            if (streaming) "streamGenerateContent" else "generateContent"
        val base = provider.endpoint.baseUrl.toHttpUrl()
        val builder = base.newBuilder()
        path.split('/').forEach { segment -> builder.addPathSegment(segment) }
        provider.endpoint.customQuery.forEach { (key, value) -> builder.setQueryParameter(key, value) }
        if (streaming) {
            builder.setQueryParameter(
                option(options, "streamQueryParameter") ?: "alt",
                option(options, "streamQueryValue") ?: "sse"
            )
        }
        return builder.build()
    }

    private fun option(options: JsonObject, key: String): String? =
        options[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            ?.takeIf(String::isNotBlank)

    private fun payload(request: GeminiGenerateContentRequest) = buildJsonObject {
        put("contents", request.contents)
        request.systemInstruction?.let { put("systemInstruction", it) }
        request.generationConfig?.let { put("generationConfig", it) }
        request.safetySettings?.let { put("safetySettings", it) }
        request.tools?.let { put("tools", it) }
        request.toolConfig?.let { put("toolConfig", it) }
        request.cachedContent?.let { put("cachedContent", it) }
        request.labels?.let { put("labels", it) }
        request.customBody.forEach { (key, value) -> put(key, value) }
    }

    private fun configuredClient(provider: ProviderProfile, streaming: Boolean): OkHttpClient =
        client.newBuilder()
            .connectTimeout(provider.endpoint.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .readTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .build()

    private suspend fun consumeSse(
        source: BufferedSource,
        onEvent: suspend (GeminiStreamEvent) -> Unit
    ) {
        val chunks = mutableListOf<JsonObject>()
        val data = StringBuilder()
        val aggregator = VertexGeminiStreamAggregator(onEvent)
        suspend fun dispatch(payload: String) {
            if (payload.isBlank()) return
            val root = parseObject(payload, "Invalid Vertex AI stream event")
            chunks += root
            aggregator.accept(root)
        }
        while (!source.exhausted() && currentCoroutineContext().isActive) {
            val line = source.readUtf8Line() ?: break
            if (line.isEmpty()) {
                dispatch(data.toString())
                data.setLength(0)
            } else if (!line.startsWith(':')) {
                val separator = line.indexOf(':')
                val field = if (separator >= 0) line.substring(0, separator) else line
                val value = if (separator >= 0) line.substring(separator + 1).removePrefix(" ") else ""
                if (field == "data") {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(value)
                }
            }
        }
        if (data.isNotEmpty()) dispatch(data.toString())
        aggregator.complete(JsonObject(mapOf("streamChunks" to kotlinx.serialization.json.JsonArray(chunks))))
    }

    private fun parseResult(root: JsonObject): GeminiGenerateContentResult =
        VertexGeminiJsonParser.parseResult(root)

    private fun parseObject(body: String, message: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Exception) {
        throw VertexAiProviderException(null, message, cause = failure)
    }

    private fun httpFailure(response: Response, body: String): VertexAiProviderException {
        val root = runCatching { parseObject(body, "Invalid Vertex AI error response") }.getOrNull()
        val error = root?.get("error")?.let { runCatching { it.jsonObject }.getOrNull() }
        return VertexAiProviderException(
            statusCode = response.code,
            message = error?.get("message")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
                ?: "Vertex AI request failed with HTTP ${response.code}",
            requestId = response.header("x-request-id") ?: response.header("x-goog-request-id"),
            googleStatus = error?.get("status")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
            googleErrorCode = error?.get("code")?.let { runCatching { it.jsonPrimitive.content.toInt() }.getOrNull() }
        )
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * Aggregates Vertex stream chunks using the same Gemini candidate schema. It delegates
 * detailed parsing to the package-private parser below and emits the same event contract.
 */
private class VertexGeminiStreamAggregator(
    private val onEvent: suspend (GeminiStreamEvent) -> Unit
) {
    private val candidates = linkedMapOf<Int, VertexMutableCandidate>()
    private var usage: com.zerostudio.ai.provider.gemini.GeminiUsageMetadata? = null
    private var promptFeedback: JsonObject? = null
    private var modelVersion: String? = null
    private var responseId: String? = null

    suspend fun accept(root: JsonObject) {
        promptFeedback = root["promptFeedback"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: promptFeedback
        usage = root["usageMetadata"]?.let { VertexGeminiJsonParser.parseUsage(it.jsonObject) } ?: usage
        modelVersion = root["modelVersion"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() } ?: modelVersion
        responseId = root["responseId"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() } ?: responseId
        root["candidates"]?.let { runCatching { it as kotlinx.serialization.json.JsonArray }.getOrNull() }
            ?.forEach { element ->
                val candidateRoot = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
                val candidate = VertexGeminiJsonParser.parseCandidate(candidateRoot)
                val state = candidates.getOrPut(candidate.index) { VertexMutableCandidate(candidate.index) }
                state.merge(candidate)
                onEvent(GeminiStreamEvent.CandidateChunk(candidate))
                candidate.parts.forEach { part ->
                    val obj = runCatching { part.jsonObject }.getOrNull() ?: return@forEach
                    obj["text"]?.let { value ->
                        runCatching { value.jsonPrimitive.content }.getOrNull()
                            ?.let { onEvent(GeminiStreamEvent.TextDelta(candidate.index, it)) }
                    }
                    obj["functionCall"]?.let { callElement ->
                        val call = runCatching { callElement.jsonObject }.getOrNull()
                        if (call != null) {
                            candidate.functionCalls.firstOrNull { it.raw == call }?.let {
                                onEvent(GeminiStreamEvent.FunctionCall(candidate.index, it))
                            }
                        }
                    }
                }
            }
        usage?.let { onEvent(GeminiStreamEvent.Usage(it)) }
    }

    suspend fun complete(raw: JsonObject) {
        val completedCandidates = candidates.values.map { it.toCandidate() }
        val hasCandidateFinishReason = completedCandidates.any { !it.finishReason.isNullOrBlank() }
        val promptBlockReason = promptFeedback?.get("blockReason")
            ?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
        val hasPromptBlockReason = !promptBlockReason.isNullOrBlank()
        if (!hasCandidateFinishReason && !hasPromptBlockReason) {
            throw VertexAiProviderException(
                statusCode = null,
                message = "Vertex AI stream ended without an explicit candidate finishReason or prompt block reason"
            )
        }
        onEvent(
            GeminiStreamEvent.Completed(
                com.zerostudio.ai.provider.gemini.GeminiGenerateContentResult(
                    candidates = completedCandidates,
                    promptFeedback = promptFeedback,
                    usage = usage,
                    modelVersion = modelVersion,
                    responseId = responseId,
                    raw = raw
                )
            )
        )
    }
}

private class VertexMutableCandidate(val index: Int) {
    private var latest: com.zerostudio.ai.provider.gemini.GeminiCandidate? = null
    private val parts = mutableListOf<kotlinx.serialization.json.JsonElement>()
    fun merge(candidate: com.zerostudio.ai.provider.gemini.GeminiCandidate) {
        latest = candidate
        parts += candidate.parts
    }
    fun toCandidate(): com.zerostudio.ai.provider.gemini.GeminiCandidate {
        val last = latest ?: return VertexGeminiJsonParser.emptyCandidate(index)
        val all = parts.toList()
        return last.copy(
            parts = all,
            text = all.mapNotNull { it.let { p -> runCatching { p.jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() } }.joinToString(""),
            functionCalls = all.mapNotNull { p -> runCatching { p.jsonObject["functionCall"]?.jsonObject }.getOrNull() }
                .map { call ->
                    com.zerostudio.ai.provider.gemini.GeminiFunctionCall(
                        name = call["name"]?.jsonPrimitive?.content.orEmpty(),
                        args = call["args"],
                        raw = call
                    )
                }
        )
    }
}

private object VertexGeminiJsonParser {
    fun parseResult(root: JsonObject): GeminiGenerateContentResult =
        com.zerostudio.ai.provider.gemini.GeminiGenerateContentResult(
            candidates = root["candidates"]?.let { runCatching { it as kotlinx.serialization.json.JsonArray }.getOrNull() }
                ?.mapNotNull { runCatching { parseCandidate(it.jsonObject) }.getOrNull() }.orEmpty(),
            promptFeedback = root["promptFeedback"]?.let { runCatching { it.jsonObject }.getOrNull() },
            usage = root["usageMetadata"]?.let { runCatching { parseUsage(it.jsonObject) }.getOrNull() },
            modelVersion = root["modelVersion"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
            responseId = root["responseId"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
            raw = root
        )

    fun parseCandidate(root: JsonObject): com.zerostudio.ai.provider.gemini.GeminiCandidate {
        val content = root["content"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val parts = content?.get("parts")?.let { runCatching { it as kotlinx.serialization.json.JsonArray }.getOrNull() }
            ?.toList().orEmpty()
        val calls = parts.mapNotNull { part ->
            val partObject = runCatching { part.jsonObject }.getOrNull() ?: return@mapNotNull null
            val call = partObject["functionCall"]?.let { runCatching { it.jsonObject }.getOrNull() }
                ?: return@mapNotNull null
            com.zerostudio.ai.provider.gemini.GeminiFunctionCall(
                name = call["name"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }.orEmpty(),
                args = call["args"],
                thoughtSignature = partObject["thoughtSignature"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
                raw = call
            )
        }
        return com.zerostudio.ai.provider.gemini.GeminiCandidate(
            index = root["index"]?.let { runCatching { it.jsonPrimitive.content.toInt() }.getOrNull() } ?: 0,
            role = content?.get("role")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
            parts = parts,
            text = parts.mapNotNull { p -> runCatching { p.jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() }.joinToString(""),
            functionCalls = calls,
            finishReason = root["finishReason"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
            finishMessage = root["finishMessage"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
            safetyRatings = root["safetyRatings"]?.let { runCatching { it as kotlinx.serialization.json.JsonArray }.getOrNull() },
            raw = root
        )
    }

    fun parseUsage(root: JsonObject) = com.zerostudio.ai.provider.gemini.GeminiUsageMetadata(
        promptTokenCount = long(root, "promptTokenCount"),
        candidatesTokenCount = long(root, "candidatesTokenCount"),
        totalTokenCount = long(root, "totalTokenCount"),
        cachedContentTokenCount = long(root, "cachedContentTokenCount"),
        thoughtsTokenCount = long(root, "thoughtsTokenCount"),
        toolUsePromptTokenCount = long(root, "toolUsePromptTokenCount"),
        raw = root
    )

    fun emptyCandidate(index: Int) = com.zerostudio.ai.provider.gemini.GeminiCandidate(
        index = index, role = null, parts = emptyList(), text = "", functionCalls = emptyList(),
        finishReason = null, finishMessage = null, safetyRatings = null, raw = JsonObject(emptyMap())
    )

    private fun long(root: JsonObject, key: String): Long? =
        root[key]?.let { runCatching { it.jsonPrimitive.content.toLong() }.getOrNull() }
}
