package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import kotlinx.coroutines.flow.StateFlow

enum class RegistrationMode { REJECT_DUPLICATE, REPLACE_EXISTING }
interface ActionRegistration : AutoCloseable {
  val actionId: ActionId
  val providerId: ActionProviderId
  val isClosed: Boolean
  override fun close()
}
interface ActionRegistry : AutoCloseable {
  val snapshots: StateFlow<RegistrySnapshot>
  fun register(handler: ActionHandler, mode: RegistrationMode = RegistrationMode.REJECT_DUPLICATE): ActionRegistration
  fun unregister(actionId: ActionId): Boolean
  fun unregisterProvider(providerId: ActionProviderId): Int
  fun find(actionId: ActionId): ActionHandler?
  fun query(query: ActionQuery = ActionQuery.All): List<ActionHandler>
  override fun close()
}
