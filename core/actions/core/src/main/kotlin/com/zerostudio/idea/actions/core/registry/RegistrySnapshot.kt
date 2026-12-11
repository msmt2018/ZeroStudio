package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.Collections

data class RegisteredAction(
  val definition: ActionDefinition,
  val handler: ActionHandler,
)

class RegistrySnapshot internal constructor(
  val version: Long,
  entries: Map<ActionId, RegisteredAction>,
) {
  val entries: Map<ActionId, RegisteredAction> =
    Collections.unmodifiableMap(LinkedHashMap(entries))
  val actions: List<RegisteredAction> =
    Collections.unmodifiableList(this.entries.values.sortedWith(
      compareBy<RegisteredAction> { it.definition.order }
        .thenByDescending { it.definition.priority }
        .thenBy { it.definition.id.value }
    ))

  init { require(version >= 0L) }

  operator fun get(id: ActionId): RegisteredAction? = entries[id]

  fun query(query: ActionQuery = ActionQuery.All): List<RegisteredAction> = actions.filter { action ->
    val definition = action.definition
    (query.providerIds.isEmpty() || definition.providerId in query.providerIds) &&
      (query.groupIds.isEmpty() || definition.groupId in query.groupIds) &&
      (query.surface == null || query.surface in definition.surfaces) &&
      (query.includeWithoutSurface || definition.surfaces.isNotEmpty()) &&
      query.normalizedText.let { text ->
        text == null || definition.title.contains(text, true) ||
          definition.subtitle?.contains(text, true) == true ||
          definition.description?.contains(text, true) == true ||
          definition.keywords.any { it.contains(text, true) }
      }
  }

  fun byProvider(providerId: ActionProviderId): List<RegisteredAction> =
    actions.filter { it.definition.providerId == providerId }

  companion object { fun empty() = RegistrySnapshot(0L, emptyMap()) }
}
