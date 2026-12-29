package com.zerostudio.ai.provider.gemini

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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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

class GeminiProviderException(
    val statusCode: Int?,
    override val message: String,
    val requestId: String? = null,
    val googleStatus: String? = null,
    val googleErrorCode: Int? = null,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * Adapter for Google's Gemini Developer API (generativelanguage.googleapis.com).
 * Vertex AI is deliberately implemented by a separate adapter and protocol.
 */
class GeminiGenerateContentProvider(
    private val client: OkHttpClient,
    private val credentials: ProviderCredentialResolver
) : ProviderAdapter {
    override val protocol: ProviderProtocol = ProviderProtocol.GEMINI

    suspend fun generate(
        provider: ProviderProfile,
        request: GeminiGenerateContentRequest
    ): GeminiGenerateContentResult = withContext(Dispatchers.IO) {
        validate(provider)
        val httpRequest = buildRequest(provider, request, streaming = false)
        configuredClient(provider, streaming = false).newCall(httpRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpFailure(response, body)
            if (body.isBlank()) throw GeminiProviderException(response.code, "Gemini returned an empty response")
            parseResult(parseObject(body, "Invalid Gemini generateContent response"))
        }
    }

    suspend fun stream(
        provider: ProviderProfile,
        request: GeminiGenerateContentRequest,
        onEvent: suspend (GeminiStreamEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        validate(provider)
        val call = configuredClient(provider, streaming = true)
            .newCall(buildRequest(provider, request, streaming = true))
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw httpFailure(response, response.body?.string().orEmpty())
                val source = response.body?.source()
                    ?: throw GeminiProviderException(response.code, "Gemini returned an empty stream")
                consumeSse(source, onEvent)
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private fun validate(provider: ProviderProfile) {
        require(provider.protocol == ProviderProtocol.GEMINI) {
            "Gemini Developer API adapter cannot serve protocol ${provider.protocol}"
        }
        require(provider.enabled) { "Provider is disabled" }
    }

    private suspend fun buildRequest(
        provider: ProviderProfile,
        request: GeminiGenerateContentRequest,
        streaming: Boolean
    ): Request {
        val url = endpoint(provider, request.model, streaming)
        val builder = Request.Builder()
            .url(url)
            .post(buildPayload(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", if (streaming) "text/event-stream" else "application/json")
            .header("Content-Type", "application/json")
        provider.customHeaders.forEach { (name, value) -> builder.header(name, value) }

        val auth = provider.authentication
        when (auth.type) {
            ProviderAuthType.NONE -> Unit
            ProviderAuthType.GOOGLE_API_KEY,
            ProviderAuthType.API_KEY_HEADER -> {
                val secret = resolveSecret(auth.credentialRef)
                builder.header(auth.headerName ?: "x-goog-api-key", auth.valuePrefix + secret)
            }
            ProviderAuthType.API_KEY_QUERY -> {
                val secret = resolveSecret(auth.credentialRef)
                builder.url(url.newBuilder().setQueryParameter(auth.queryName ?: "key", secret).build())
            }
            else -> throw IllegalArgumentException(
                "Authentication type ${auth.type} is not valid for Gemini Developer API"
            )
        }
        return builder.build()
    }

    private suspend fun resolveSecret(reference: String?): String {
        require(!reference.isNullOrBlank()) { "Gemini credential reference is missing" }
        val secret = credentials.resolve(reference)
            ?: throw IllegalStateException("Gemini credential '$reference' is unavailable")
        require(secret.isNotBlank()) { "Gemini credential '$reference' is empty" }
        return secret
    }

    private fun endpoint(
        provider: ProviderProfile,
        model: String,
        streaming: Boolean
    ): HttpUrl {
        val method = if (streaming) "streamGenerateContent" else "generateContent"
        val configuredPath = provider.protocolOptions[
            if (streaming) "streamGenerateContentPath" else "generateContentPath"
        ]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            ?.takeIf(String::isNotBlank)
        val apiVersion = provider.protocolOptions["apiVersion"]
            ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
            ?.takeIf(String::isNotBlank) ?: "v1beta"
        val path = configuredPath
            ?.replace("{model}", model)
            ?: "$apiVersion/models/$model:$method"
        val base = provider.endpoint.baseUrl.toHttpUrl()
        val segments = path.trim('/').split('/').toMutableList()
        // Provider presets may include the API version in baseUrl (e.g. .../v1beta).
        // Avoid appending the same version twice when using the default request path.
        if (segments.isNotEmpty() && base.pathSegments.lastOrNull() == segments.first()) {
            segments.removeAt(0)
        }
        val builder = base.newBuilder()
        segments.forEach { segment -> builder.addPathSegment(segment) }
        provider.endpoint.customQuery.forEach { (key, value) -> builder.setQueryParameter(key, value) }
        if (streaming) builder.setQueryParameter("alt", "sse")
        return builder.build()
    }

    private fun configuredClient(provider: ProviderProfile, streaming: Boolean): OkHttpClient =
        client.newBuilder()
            .connectTimeout(provider.endpoint.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .readTimeout(if (streaming) 0 else provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .build()

    private fun buildPayload(request: GeminiGenerateContentRequest): JsonObject = buildJsonObject {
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

    private suspend fun consumeSse(
        source: BufferedSource,
        onEvent: suspend (GeminiStreamEvent) -> Unit
    ) {
        val candidates = linkedMapOf<Int, MutableCandidate>()
        val rawChunks = mutableListOf<JsonObject>()
        var promptFeedback: JsonObject? = null
        var usage: GeminiUsageMetadata? = null
        var modelVersion: String? = null
        var responseId: String? = null
        val data = StringBuilder()

        suspend fun dispatch(payload: String) {
            if (payload.isBlank()) return
            val root = parseObject(payload, "Invalid Gemini stream event")
            rawChunks += root
            promptFeedback = root.objectValue("promptFeedback") ?: promptFeedback
            usage = root.objectValue("usageMetadata")?.let(::parseUsage) ?: usage
            modelVersion = root.string("modelVersion") ?: modelVersion
            responseId = root.string("responseId") ?: responseId
            root.arrayValue("candidates")?.forEach { element ->
                val candidateObject = element.objectOrNull() ?: return@forEach
                val candidate = parseCandidate(candidateObject)
                val state = candidates.getOrPut(candidate.index) { MutableCandidate(candidate.index) }
                state.role = candidate.role ?: state.role
                state.parts += candidate.parts
                state.finishReason = candidate.finishReason ?: state.finishReason
                state.finishMessage = candidate.finishMessage ?: state.finishMessage
                state.safetyRatings = candidate.safetyRatings ?: state.safetyRatings
                state.rawChunks += candidateObject
                onEvent(GeminiStreamEvent.CandidateChunk(candidate))
                candidate.parts.forEach { part ->
                    val partObject = part.objectOrNull() ?: return@forEach
                    partObject.string("text")?.let { onEvent(GeminiStreamEvent.TextDelta(candidate.index, it)) }
                    partObject.objectValue("functionCall")?.let { call ->
                        onEvent(GeminiStreamEvent.FunctionCall(candidate.index, parseFunctionCall(call, partObject)))
                    }
                }
            }
            usage?.let { onEvent(GeminiStreamEvent.Usage(it)) }
        }

        while (!source.exhausted() && currentCoroutineContext().isActive) {
            val line = source.readUtf8Line() ?: break
            if (line.isEmpty()) {
                dispatch(data.toString())
                data.setLength(0)
                continue
            }
            if (line.startsWith(':')) continue
            val separator = line.indexOf(':')
            val field = if (separator >= 0) line.substring(0, separator) else line
            val value = if (separator >= 0) line.substring(separator + 1).removePrefix(" ") else ""
            if (field == "data") {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
        }
        if (data.isNotEmpty()) dispatch(data.toString())
        val completedCandidates = candidates.values.map { it.toCandidate() }
        val hasCandidateFinishReason = completedCandidates.any { !it.finishReason.isNullOrBlank() }
        val hasPromptBlockReason = !promptFeedback?.string("blockReason").isNullOrBlank()
        if (!hasCandidateFinishReason && !hasPromptBlockReason) {
            throw GeminiProviderException(
                statusCode = null,
                message = "Gemini stream ended without an explicit candidate finishReason or prompt block reason"
            )
        }
        val result = GeminiGenerateContentResult(
            candidates = completedCandidates,
            promptFeedback = promptFeedback,
            usage = usage,
            modelVersion = modelVersion,
            responseId = responseId,
            raw = JsonObject(
                mapOf("streamChunks" to JsonArray(rawChunks))
            )
        )
        onEvent(GeminiStreamEvent.Completed(result))
    }

    private fun parseResult(root: JsonObject): GeminiGenerateContentResult = GeminiGenerateContentResult(
        candidates = root.arrayValue("candidates").orEmpty().mapNotNull { it.objectOrNull()?.let(::parseCandidate) },
        promptFeedback = root.objectValue("promptFeedback"),
        usage = root.objectValue("usageMetadata")?.let(::parseUsage),
        modelVersion = root.string("modelVersion"),
        responseId = root.string("responseId"),
        raw = root
    )

    private fun parseCandidate(root: JsonObject): GeminiCandidate {
        val content = root.objectValue("content")
        val parts = content?.arrayValue("parts")?.toList().orEmpty()
        val calls = parts.mapNotNull { part ->
            val partObject = part.objectOrNull() ?: return@mapNotNull null
            partObject.objectValue("functionCall")?.let { parseFunctionCall(it, partObject) }
        }
        return GeminiCandidate(
            index = root.intValue("index") ?: 0,
            role = content?.string("role"),
            parts = parts,
            text = parts.mapNotNull { it.objectOrNull()?.string("text") }.joinToString(""),
            functionCalls = calls,
            finishReason = root.string("finishReason"),
            finishMessage = root.string("finishMessage"),
            safetyRatings = root.arrayValue("safetyRatings"),
            raw = root
        )
    }

    private fun parseFunctionCall(call: JsonObject, part: JsonObject) = GeminiFunctionCall(
        name = call.string("name").orEmpty(),
        args = call["args"],
        thoughtSignature = part.string("thoughtSignature"),
        raw = call
    )

    private fun parseUsage(root: JsonObject) = GeminiUsageMetadata(
        promptTokenCount = root.longValue("promptTokenCount"),
        candidatesTokenCount = root.longValue("candidatesTokenCount"),
        totalTokenCount = root.longValue("totalTokenCount"),
        cachedContentTokenCount = root.longValue("cachedContentTokenCount"),
        thoughtsTokenCount = root.longValue("thoughtsTokenCount"),
        toolUsePromptTokenCount = root.longValue("toolUsePromptTokenCount"),
        raw = root
    )

    private fun httpFailure(response: Response, body: String): GeminiProviderException {
        val root = runCatching { parseObject(body, "Invalid Gemini error response") }.getOrNull()
        val error = root?.objectValue("error")
        return GeminiProviderException(
            statusCode = response.code,
            message = error?.string("message")
                ?: "Gemini Developer API request failed with HTTP ${response.code}",
            requestId = response.header("x-request-id") ?: response.header("x-goog-request-id"),
            googleStatus = error?.string("status"),
            googleErrorCode = error?.intValue("code")
        )
    }

    private fun parseObject(body: String, message: String): JsonObject = try {
        json.parseToJsonElement(body).jsonObject
    } catch (failure: Exception) {
        throw GeminiProviderException(null, message, cause = failure)
    }

    private fun JsonElement.objectOrNull(): JsonObject? = runCatching { jsonObject }.getOrNull()
    private fun JsonObject.objectValue(key: String): JsonObject? = this[key]?.objectOrNull()
    private fun JsonObject.arrayValue(key: String): JsonArray? = this[key]?.let {
        runCatching { it.jsonArray }.getOrNull()
    }
    private fun JsonObject.string(key: String): String? = this[key]?.let {
        runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
    }
    private fun JsonObject.intValue(key: String): Int? = this[key]?.let {
        runCatching { it.jsonPrimitive.intOrNullCompat() }.getOrNull()
    }
    private fun JsonObject.longValue(key: String): Long? = this[key]?.let {
        runCatching { it.jsonPrimitive.longOrNull }.getOrNull()
    }

    private fun kotlinx.serialization.json.JsonPrimitive.intOrNullCompat(): Int? =
        content.toIntOrNull()

    private inner class MutableCandidate(val index: Int) {
        var role: String? = null
        val parts: MutableList<JsonElement> = mutableListOf()
        var finishReason: String? = null
        var finishMessage: String? = null
        var safetyRatings: JsonArray? = null
        val rawChunks: MutableList<JsonObject> = mutableListOf()
        fun toCandidate(): GeminiCandidate {
            val allParts = parts.toList()
            val calls = allParts.mapNotNull { part ->
                val obj = part.objectOrNull() ?: return@mapNotNull null
                obj.objectValue("functionCall")?.let { call ->
                    GeminiFunctionCall(
                        name = call.string("name").orEmpty(),
                        args = call["args"],
                        thoughtSignature = obj.string("thoughtSignature"),
                        raw = call
                    )
                }
            }
            return GeminiCandidate(
                index = index,
                role = role,
                parts = allParts,
                text = allParts.mapNotNull { it.objectOrNull()?.string("text") }.joinToString(""),
                functionCalls = calls,
                finishReason = finishReason,
                finishMessage = finishMessage,
                safetyRatings = safetyRatings,
                raw = JsonObject(mapOf("chunks" to JsonArray(rawChunks)))
            )
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    }
}
