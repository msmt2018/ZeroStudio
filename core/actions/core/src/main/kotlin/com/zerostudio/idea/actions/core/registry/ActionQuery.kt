package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import java.util.Collections

class ActionQuery(
  providerIds: Set<ActionProviderId> = emptySet(),
  groupIds: Set<ActionGroupId> = emptySet(),
  val surface: ActionSurface? = null,
  val text: String? = null,
  val includeWithoutSurface: Boolean = false,
) {
  val providerIds: Set<ActionProviderId> = Collections.unmodifiableSet(providerIds.toSet())
  val groupIds: Set<ActionGroupId> = Collections.unmodifiableSet(groupIds.toSet())
  val normalizedText: String? = text?.trim()?.lowercase()?.takeIf(String::isNotEmpty)

  init { require(text == null || text.isNotBlank()) }

  companion object { val All = ActionQuery() }
}
