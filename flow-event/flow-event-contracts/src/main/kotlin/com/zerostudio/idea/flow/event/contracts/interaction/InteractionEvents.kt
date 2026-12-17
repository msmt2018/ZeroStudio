package com.zerostudio.idea.flow.event.contracts.interaction

import com.zerostudio.idea.flow.event.contracts.common.WindowId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Cross-module IDE interaction facts; local widget callbacks remain local. */
public sealed interface InteractionEvent : Event

/**
 * Stable typed topic definitions for the IDE Interaction contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object InteractionTopics {
  public val events: EventTopic<InteractionEvent> =
    EventTopic.of<InteractionEvent>("zerostudio.interaction.events")
}

/**
 * ActionTriggered is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class ActionTriggered(
  public val actionId: String,
  public val windowId: WindowId? = null,
  public val correlationId: CorrelationId? = null,
) : InteractionEvent {
  init {
    require(actionId.isNotBlank()) { "actionId must not be blank" }
  }
}

/**
 * NavigationRequested is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class NavigationRequested(
  public val routeId: String,
  public val windowId: WindowId,
  public val correlationId: CorrelationId? = null,
) : InteractionEvent {
  init {
    require(routeId.isNotBlank()) { "routeId must not be blank" }
  }
}

/**
 * Reported transition labels in the IDE Interaction domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class WindowTransition { CREATED, CLOSED, FOCUSED, BLURRED, RESIZED }

/**
 * WindowTransitioned is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class WindowTransitioned(
  public val windowId: WindowId,
  public val transition: WindowTransition,
) : InteractionEvent

/**
 * Terminal outcomes reported by the owning operation in the IDE Interaction domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class DialogOutcome { OPENED, CLOSED, CONFIRMED, CANCELLED, DISMISSED }

/**
 * DialogCompleted is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class DialogCompleted(
  public val dialogId: String,
  public val outcome: DialogOutcome,
  public val windowId: WindowId,
) : InteractionEvent {
  init {
    require(dialogId.isNotBlank()) { "dialogId must not be blank" }
  }
}

/**
 * TabSelected is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class TabSelected(
  public val windowId: WindowId,
  public val tabId: String,
) : InteractionEvent {
  init {
    require(tabId.isNotBlank()) { "tabId must not be blank" }
  }
}

/**
 * MenuActionTriggered is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class MenuActionTriggered(
  public val menuId: String,
  public val actionId: String,
  public val windowId: WindowId,
) : InteractionEvent {
  init {
    require(menuId.isNotBlank()) { "menuId must not be blank" }
    require(actionId.isNotBlank()) { "actionId must not be blank" }
  }
}

/** Latest selection is a state snapshot and should normally be held by StateFlow. */
/**
 * SelectionState is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class SelectionState(
  public val ownerId: String,
  public val selection: ResourceId?,
  public val selectedCount: Int,
  public val revision: EventVersion,
) {
  init {
    require(ownerId.isNotBlank()) { "ownerId must not be blank" }
    require(selectedCount >= 0) { "selectedCount must be non-negative" }
    require(selectedCount == 0 == (selection == null)) {
      "A selected resource is required when the selection is non-empty"
    }
  }
}
