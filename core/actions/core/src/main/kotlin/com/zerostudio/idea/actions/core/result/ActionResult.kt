package com.zerostudio.idea.actions.core.result

import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionId
import java.util.Collections

sealed interface ActionResult {
  data class Success(val output: ActionValue? = null) : ActionResult
  data class Failure(val failure: ActionFailure) : ActionResult
  data class Cancelled(val reason: ActionCancellation) : ActionResult
  data class Navigate(val request: NavigationRequest) : ActionResult
  data class ConfirmationRequired(val request: ConfirmationRequest) : ActionResult
  data class InputRequired(val request: InputRequest) : ActionResult
  data class Message(val message: ActionMessage) : ActionResult
  data class PartialSuccess(
    val succeeded: Int,
    val failed: Int,
    val failure: ActionFailure? = null,
  ) : ActionResult {
    init {
      require(succeeded >= 0 && failed >= 0 && succeeded + failed > 0)
      require((failed > 0) == (failure != null))
    }
  }
  data class Deferred(val taskId: String) : ActionResult {
    init { require(taskId.isNotBlank()) }
  }
}

data class ActionFailure(
  val code: String,
  val message: String,
  val retryable: Boolean = false,
  val cause: Throwable? = null,
) {
  init { require(code.isNotBlank() && message.isNotBlank()) }
}

enum class ActionCancellation {
  USER_REQUEST, OWNER_CLOSED, PROVIDER_UNREGISTERED, TIMEOUT, SUPERSEDED, HOST_DESTROYED,
}

class NavigationRequest(
  val destinationId: String,
  arguments: Map<String, ActionValue> = emptyMap(),
  val singleTop: Boolean = false,
) {
  val arguments: Map<String, ActionValue> =
    Collections.unmodifiableMap(LinkedHashMap(arguments))

  init {
    require(destinationId.isNotBlank())
    require(this.arguments.keys.none(String::isBlank))
  }

  override fun equals(other: Any?): Boolean =
    other is NavigationRequest && destinationId == other.destinationId &&
      arguments == other.arguments && singleTop == other.singleTop

  override fun hashCode(): Int = listOf(destinationId, arguments, singleTop).hashCode()

  override fun toString(): String =
    "NavigationRequest(destinationId=" + destinationId + ", arguments=" + arguments +
      ", singleTop=" + singleTop + ")"
}

data class ConfirmationRequest(
  val title: String,
  val message: String,
  val destructive: Boolean = false,
  val continuationToken: String,
) {
  init { require(title.isNotBlank() && message.isNotBlank() && continuationToken.isNotBlank()) }
}

class InputRequest(
  val schemaId: String,
  val title: String,
  fields: Collection<InputField>,
) {
  val fields: List<InputField> = Collections.unmodifiableList(fields.toList())

  init {
    require(schemaId.isNotBlank() && title.isNotBlank() && this.fields.isNotEmpty())
    require(this.fields.map(InputField::id).distinct().size == this.fields.size)
  }

  override fun equals(other: Any?): Boolean =
    other is InputRequest && schemaId == other.schemaId && title == other.title &&
      fields == other.fields

  override fun hashCode(): Int = listOf(schemaId, title, fields).hashCode()

  override fun toString(): String =
    "InputRequest(schemaId=" + schemaId + ", title=" + title + ", fields=" + fields + ")"
}

data class InputField(
  val id: String,
  val label: String,
  val required: Boolean = false,
  val initialValue: ActionValue? = null,
) {
  init { require(id.isNotBlank() && label.isNotBlank()) }
}

data class ActionMessage(
  val text: String,
  val severity: Severity = Severity.INFO,
  val actionId: ActionId? = null,
) {
  init { require(text.isNotBlank()) }
  enum class Severity { INFO, SUCCESS, WARNING, ERROR }
}
