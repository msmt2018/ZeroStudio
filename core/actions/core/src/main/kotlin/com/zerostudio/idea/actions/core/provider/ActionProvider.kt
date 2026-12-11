package com.zerostudio.idea.actions.core.provider

import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionProviderId

/**
 * Feature-owned source of immutable action handlers.
 *
 * A provider must return a stable, complete registration set. It must not retain an Android
 * Activity, Fragment, View, Menu, Drawable, or Compose object in its handlers.
 */
interface ActionProvider {
  val id: ActionProviderId
  fun actions(): Collection<ActionHandler>
}
