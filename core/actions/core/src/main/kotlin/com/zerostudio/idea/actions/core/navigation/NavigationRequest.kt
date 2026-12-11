package com.zerostudio.idea.actions.core.navigation

import com.zerostudio.idea.actions.core.context.ActionValue
import java.util.Collections

class DestinationArguments(values: Map<String, ActionValue> = emptyMap()) {
  val values: Map<String, ActionValue> = Collections.unmodifiableMap(LinkedHashMap(values))

  init { require(this.values.keys.none(String::isBlank)) }

  operator fun get(key: String): ActionValue? = values[key]

  override fun equals(other: Any?): Boolean =
    other is DestinationArguments && values == other.values

  override fun hashCode(): Int = values.hashCode()
  override fun toString(): String = "DestinationArguments(values=$values)"

  companion object {
    val Empty = DestinationArguments()
  }
}

enum class NavigationLaunchMode {
  STANDARD,
  SINGLE_TOP,
  REPLACE_TOP,
}

/** Typed navigation intent returned by an ActionHandler or issued by a Host. */
class NavigationRequest(
  val destinationId: DestinationId,
  val arguments: DestinationArguments = DestinationArguments.Empty,
  val launchMode: NavigationLaunchMode = NavigationLaunchMode.STANDARD,
) {
  override fun equals(other: Any?): Boolean =
    other is NavigationRequest && destinationId == other.destinationId &&
      arguments == other.arguments && launchMode == other.launchMode

  override fun hashCode(): Int = listOf(destinationId, arguments, launchMode).hashCode()

  override fun toString(): String =
    "NavigationRequest(destinationId=$destinationId, arguments=$arguments, launchMode=$launchMode)"
}
