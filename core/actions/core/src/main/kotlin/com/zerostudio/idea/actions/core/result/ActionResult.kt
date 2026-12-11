package com.zerostudio.idea.actions.core.result

import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionId

sealed interface ActionResult {
  data class Success(val output: ActionValue? = null) : ActionResult
  data class Failure(val failure: ActionFailure) : ActionResult
  data class Cancelled(val reason: ActionCancellation) : ActionResult
  data class Navigate(val request: NavigationRequest) : ActionResult
  data class ConfirmationRequired(val request: ConfirmationRequest) : ActionResult
  data class InputRequired(val request: InputRequest) : ActionResult
  data class Message(val message: ActionMessage) : ActionResult
  data class PartialSuccess(val succeeded: Int, val failed: Int, val failure: ActionFailure? = null) : ActionResult {
    init {
      require(succeeded >= 0 && failed >= 0 && succeeded + failed > 0)
      require((failed > 0) == (failure != null))
    }
  }
  data class Deferred(val taskId: String) : ActionResult { init { require(taskId.isNotBlank()) } }
}
data class ActionFailure(val code: String, val message: String, val retryable: Boolean = false, val cause: Throwable? = null) {
  init { require(code.isNotBlank() && message.isNotBlank()) }
}
enum class ActionCancellation {
  USER_REQUEST, OWNER_CLOSED, PROVIDER_UNREGISTERED, TIMEOUT, SUPERSEDED, HOST_DESTROYED,
}
data class NavigationRequest(
  val destinationId: String,
  val arguments: Map<String, ActionValue> = emptyMap(),
  val singleTop: Boolean = false,
) {
  init { require(destinationId.isNotBlank()); require(arguments.keys.none(String::isBlank)) }
}
data class ConfirmationRequest(
  val title: String, val message: String, val destructive: Boolean = false, val continuationToken: String,
) {
  init { require(title.isNotBlank() && message.isNotBlank() && continuationToken.isNotBlank()) }
}
data class InputRequest(val schemaId: String, val title: String, val fields: List<InputField>) {
  init {
    require(schemaId.isNotBlank() && title.isNotBlank() && fields.isNotEmpty())
    require(fields.map(InputField::id).distinct().size == fields.size)
  }
}
data class InputField(val id: String, val label: String, val required: Boolean = false, val initialValue: ActionValue? = null) {
  init { require(id.isNotBlank() && label.isNotBlank()) }
}
data class ActionMessage(val text: String, val severity: Severity = Severity.INFO, val actionId: ActionId? = null) {
  init { require(text.isNotBlank()) }
  enum class Severity { INFO, SUCCESS, WARNING, ERROR }
}
