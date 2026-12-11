package com.zerostudio.idea.actions.core.state

import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import java.util.Collections

class ActionStateSnapshot internal constructor(
  val version: Long,
  states: Map<ActionStateKey, ActionState>,
) {
  val states: Map<ActionStateKey, ActionState> =
    Collections.unmodifiableMap(LinkedHashMap(states))

  init { require(version >= 0L) }

  operator fun get(key: ActionStateKey): ActionState? = states[key]

  fun forContext(contextId: ActionContextId): Map<ActionId, ActionState> =
    Collections.unmodifiableMap(
      states.entries
        .asSequence()
        .filter { it.key.contextId == contextId }
        .associate { it.key.actionId to it.value }
    )

  companion object { fun empty() = ActionStateSnapshot(0L, emptyMap()) }
}
