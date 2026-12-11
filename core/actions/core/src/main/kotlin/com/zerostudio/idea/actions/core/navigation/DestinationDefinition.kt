package com.zerostudio.idea.actions.core.navigation

import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.Collections
import java.util.LinkedHashMap

@JvmInline
value class DestinationId private constructor(val value: String) {
  companion object {
    operator fun invoke(value: String): DestinationId {
      require(value.matches(Regex("[a-z][a-z0-9]*(?:[._-][A-Za-z0-9]+)*"))) {
        "Invalid DestinationId: $value"
      }
      return DestinationId(value)
    }
  }
  override fun toString(): String = value
}

enum class DestinationKind {
  ACTIVITY,
  FRAGMENT,
  VIEW,
  COMPOSE_SCREEN,
  DIALOG,
  BOTTOM_SHEET,
  SIDE_PANEL,
  EXTERNAL,
}

enum class DestinationInstancePolicy { MULTIPLE, SINGLE_INSTANCE }
enum class DestinationRestorePolicy { RESTORE, RECREATE, NEVER }
enum class DestinationArgumentType { TEXT, FLAG, INTEGER, DECIMAL, TEXT_LIST }

data class DestinationArgumentSpec(
  val key: String,
  val type: DestinationArgumentType,
  val required: Boolean = false,
  val defaultValue: ActionValue? = null,
) {
  init {
    require(key.isNotBlank())
    require(defaultValue == null || defaultValue.matches(type)) {
      "Default value for destination argument '${key}' does not match $type"
    }
  }
}

private fun ActionValue.matches(type: DestinationArgumentType): Boolean = when (type) {
  DestinationArgumentType.TEXT -> this is ActionValue.Text
  DestinationArgumentType.FLAG -> this is ActionValue.Flag
  DestinationArgumentType.INTEGER -> this is ActionValue.Integer
  DestinationArgumentType.DECIMAL -> this is ActionValue.Decimal
  DestinationArgumentType.TEXT_LIST -> this is ActionValue.TextList
}

/** Framework-independent destination metadata; factoryKey is interpreted only by a Host adapter. */
class DestinationDefinition(
  val id: DestinationId,
  val providerId: ActionProviderId,
  val kind: DestinationKind,
  val factoryKey: String,
  val title: String? = null,
  argumentSchema: Collection<DestinationArgumentSpec> = emptyList(),
  val instancePolicy: DestinationInstancePolicy = DestinationInstancePolicy.MULTIPLE,
  val restorePolicy: DestinationRestorePolicy = DestinationRestorePolicy.RESTORE,
) {
  val argumentSchema: List<DestinationArgumentSpec> =
    Collections.unmodifiableList(argumentSchema.toList())
  private val argumentSpecs = this.argumentSchema.associateBy(DestinationArgumentSpec::key)

  init {
    require(factoryKey.isNotBlank())
    require(title == null || title.isNotBlank())
    require(this.argumentSchema.map(DestinationArgumentSpec::key).distinct().size == this.argumentSchema.size) {
      "Destination argument keys must be unique"
    }
  }

  fun validateArguments(arguments: DestinationArguments): String? {
    val unknown = arguments.values.keys - argumentSpecs.keys
    if (unknown.isNotEmpty()) return "Unknown destination arguments: " + unknown.sorted().joinToString()
    for (spec in argumentSchema) {
      val value = arguments[spec.key] ?: spec.defaultValue
      if (value == null && spec.required) return "Required destination argument '${spec.key}' is missing"
      if (value != null && !value.matches(spec.type)) {
        return "Destination argument '${spec.key}' must be ${spec.type}"
      }
    }
    return null
  }

  fun withDefaults(arguments: DestinationArguments): DestinationArguments {
    val validationError = validateArguments(arguments)
    require(validationError == null) { validationError ?: "Invalid destination arguments" }
    val merged = LinkedHashMap(arguments.values)
    argumentSchema.forEach { spec ->
      if (spec.key !in merged && spec.defaultValue != null) {
        merged[spec.key] = spec.defaultValue
      }
    }
    return DestinationArguments(merged)
  }

  override fun equals(other: Any?): Boolean =
    other is DestinationDefinition && id == other.id && providerId == other.providerId &&
      kind == other.kind && factoryKey == other.factoryKey && title == other.title &&
      argumentSchema == other.argumentSchema && instancePolicy == other.instancePolicy &&
      restorePolicy == other.restorePolicy

  override fun hashCode(): Int =
    listOf(id, providerId, kind, factoryKey, title, argumentSchema, instancePolicy, restorePolicy).hashCode()
}
