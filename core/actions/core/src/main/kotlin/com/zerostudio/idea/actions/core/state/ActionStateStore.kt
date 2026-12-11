package com.zerostudio.idea.actions.core.state

import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import kotlinx.coroutines.flow.StateFlow

interface ActionStateStore : AutoCloseable {
  val snapshots: StateFlow<ActionStateSnapshot>
  fun get(key: ActionStateKey): ActionState?
  fun put(key: ActionStateKey, state: ActionState): ActionState?
  fun remove(key: ActionStateKey): Boolean
  fun removeContext(contextId: ActionContextId): Int
  fun removeAction(actionId: ActionId): Int
  fun clear()
  override fun close()
}
