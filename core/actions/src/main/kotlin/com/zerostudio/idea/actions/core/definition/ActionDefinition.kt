package com.zerostudio.idea.actions.core.definition

import com.zerostudio.idea.actions.core.context.ActionContextSnapshot
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.identity.ActionContextId
import com.zerostudio.idea.actions.core.identity.ActionGroupId
import com.zerostudio.idea.actions.core.identity.ActionId
import com.zerostudio.idea.actions.core.identity.ActionInvocationId
import com.zerostudio.idea.actions.core.identity.ActionProviderId
import java.util.Collections

/** Localizable text key plus deterministic fallback for hosts without the key. */
data class ActionText(val key: String, val fallback: String) {
    init {
        require(key.isNotBlank()) { "Action text key must not be blank" }
        require(fallback.isNotBlank()) { "Action text fallback must not be blank" }
    }
}

/** Capabilities are declarations; hosts decide which surfaces can expose them. */
data class ActionCapabilities(
    val supportsShortcut: Boolean = false,
    val supportsCommandPalette: Boolean = true,
    val supportsBatch: Boolean = false,
    val destructive: Boolean = false,
    val requiresConfirmation: Boolean = false
)

/** Immutable declaration; runtime state and executable behavior are registered separately. */
class ActionDefinition(
    val id: ActionId,
    val providerId: ActionProviderId,
    val title: ActionText,
    val subtitle: ActionText? = null,
    val description: ActionText? = null,
    val groupId: ActionGroupId? = null,
    val order: Int = 0,
    keywords: Set<String> = emptySet(),
    val capabilities: ActionCapabilities = ActionCapabilities()
) {
    val keywords: Set<String> = Collections.unmodifiableSet(
        keywords.asSequence().map(String::trim).filter(String::isNotEmpty)
            .toCollection(LinkedHashSet())
    )

    override fun equals(other: Any?): Boolean =
        other is ActionDefinition &&
            id == other.id && providerId == other.providerId && title == other.title &&
            subtitle == other.subtitle && description == other.description &&
            groupId == other.groupId && order == other.order &&
            keywords == other.keywords && capabilities == other.capabilities

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + providerId.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + (subtitle?.hashCode() ?: 0)
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (groupId?.hashCode() ?: 0)
        result = 31 * result + order
        result = 31 * result + keywords.hashCode()
        result = 31 * result + capabilities.hashCode()
        return result
    }
}

/** State identity is isolated by both action and execution context. */
data class ActionStateKey(val actionId: ActionId, val contextId: ActionContextId)

/** Context-derived state. It is never written back into ActionDefinition. */
data class ActionState(
    val visible: Boolean = true,
    val enabled: Boolean = true,
    val checked: Boolean = false,
    val loading: Boolean = false,
    val progress: Float? = null,
    val badge: String? = null,
    val disabledReason: String? = null,
    val revision: Long = 0
) {
    init {
        require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
            "Action progress must be null or within 0..1"
        }
        require(revision >= 0) { "Action state revision must be non-negative" }
        require(disabledReason == null || disabledReason.isNotBlank()) {
            "disabledReason must be null or non-blank"
        }
    }
}

/** Validated, immutable parameter payload for one action invocation. */
class ActionParameters(values: Map<String, ActionValue> = emptyMap()) {
    val values: Map<String, ActionValue> =
        Collections.unmodifiableMap(LinkedHashMap(values))

    init {
        require(this.values.keys.all { it.isNotBlank() }) { "Parameter keys must not be blank" }
    }

    operator fun get(key: String): ActionValue? = values[key]
    override fun equals(other: Any?): Boolean = other is ActionParameters && values == other.values
    override fun hashCode(): Int = values.hashCode()
    override fun toString(): String = "ActionParameters(values=$values)"

    companion object {
        val Empty = ActionParameters()
    }
}

/** Complete immutable invocation envelope. */
data class ActionExecutionRequest(
    val actionId: ActionId,
    val context: ActionContextSnapshot,
    val parameters: ActionParameters = ActionParameters.Empty,
    val invocationId: ActionInvocationId
)

data class ActionFailure(
    val code: String,
    val message: String,
    val retryable: Boolean = false
) {
    init {
        require(code.isNotBlank()) { "Failure code must not be blank" }
        require(message.isNotBlank()) { "Failure message must not be blank" }
    }
}

/** Typed outcome; UI effects are data interpreted by a Host adapter. */
sealed interface ActionResult {
    data class Success(val output: ActionValue? = null) : ActionResult
    data class Failure(val failure: ActionFailure, val cause: Throwable? = null) : ActionResult
    data class Cancelled(val reason: CancellationReason) : ActionResult
    data class Navigate(
        val destinationId: String,
        val arguments: ActionParameters = ActionParameters.Empty
    ) : ActionResult {
        init { require(destinationId.isNotBlank()) { "destinationId must not be blank" } }
    }
    data class RequestConfirmation(
        val confirmationId: String,
        val message: ActionText
    ) : ActionResult {
        init { require(confirmationId.isNotBlank()) { "confirmationId must not be blank" } }
    }
    data class RequestInput(val requestId: String, val title: ActionText) : ActionResult {
        init { require(requestId.isNotBlank()) { "requestId must not be blank" } }
    }
    data class PartialSuccess(val completed: Int, val failed: Int) : ActionResult {
        init { require(completed >= 0 && failed >= 0 && completed + failed > 0) }
    }
    data class Deferred(val taskId: String) : ActionResult {
        init { require(taskId.isNotBlank()) { "taskId must not be blank" } }
    }
}

enum class CancellationReason {
    USER_REQUEST, OWNER_CLOSED, PROVIDER_UNREGISTERED, TIMEOUT, SUPERSEDED, HOST_DESTROYED
}

/** Handler contract. Implementations must not retain context snapshots beyond their owner scope. */
interface ActionHandler {
    suspend fun evaluate(context: ActionContextSnapshot): ActionState = ActionState()
    suspend fun execute(request: ActionExecutionRequest): ActionResult
}
