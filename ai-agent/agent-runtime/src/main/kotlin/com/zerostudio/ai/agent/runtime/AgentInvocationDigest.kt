package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentPermissionRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/** Stable SHA-256 identity for the exact tool operation presented for permission/approval. */
object AgentInvocationDigest {
    fun compute(
        request: AgentPermissionRequest,
        expiresAtEpochMillis: Long?,
    ): String {
        val fields = listOf(
            request.runId.value,
            request.invocation.invocationId.value,
            request.descriptor.id.value,
            request.descriptor.version,
            request.invocation.workspaceId,
            request.descriptor.risk.name,
            request.targetSummary,
            canonicalJson(request.invocation.arguments),
            request.descriptor.requiredCapabilities.sorted().joinToString("\n"),
            request.requestedCapabilities.sorted().joinToString("\n"),
            expiresAtEpochMillis?.toString() ?: "no-expiry",
        )
        val payload = fields.joinToString(separator = "") { field ->
            field.toByteArray(Charsets.UTF_8).size.toString() + ":" + field
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun canonicalJson(element: JsonElement): String = when (element) {
        is JsonObject -> element.entries
            .sortedBy { it.key }
            .joinToString(prefix = "{", postfix = "}") { (key, value) ->
                JsonPrimitive(key).toString() + ":" + canonicalJson(value)
            }
        is JsonArray -> element.joinToString(prefix = "[", postfix = "]") { canonicalJson(it) }
        JsonNull -> "null"
        is JsonPrimitive -> element.toString()
    }
}
