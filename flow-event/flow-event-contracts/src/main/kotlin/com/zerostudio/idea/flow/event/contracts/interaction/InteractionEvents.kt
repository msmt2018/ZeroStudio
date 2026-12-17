package com.zerostudio.idea.flow.event.contracts.interaction

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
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
    EventTopic.of<InteractionEvent>("zerostudio.interaction.events", schemaVersion = ContractSchemaVersions.INTERACTION)
}

/**
 * ActionTriggered is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class ActionTriggered(
  /** Stable action identifier emitted by the action owner; it is not a display label.
   */
  public val actionId: String,
  public val windowId: WindowId? = null,
  public val correlationId: CorrelationId? = null,
) : InteractionEvent {
  init {
    requireStableId(actionId, "actionId")
  }
}

/**
 * NavigationRequested is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class NavigationRequested(
  /** Stable route identifier resolved by the navigation owner; route arguments are not embedded.
   */
  public val routeId: String,
  public val windowId: WindowId,
  public val correlationId: CorrelationId? = null,
) : InteractionEvent {
  init {
    requireStableId(routeId, "routeId")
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
  /** Stable dialog identity; dialog text and view references are not embedded.
   */
  public val dialogId: String,
  public val outcome: DialogOutcome,
  public val windowId: WindowId,
) : InteractionEvent {
  init {
    requireStableId(dialogId, "dialogId")
  }
}

/**
 * TabSelected is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class TabSelected(
  public val windowId: WindowId,
  /** Stable identity of the selected tab, not its visible title.
   */
  public val tabId: String,
) : InteractionEvent {
  init {
    requireStableId(tabId, "tabId")
  }
}

/**
 * MenuActionTriggered is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class MenuActionTriggered(
  /** Stable menu identifier; menu contents and UI objects are not embedded.
   */
  public val menuId: String,
  /** Stable action identifier emitted by the action owner; it is not a display label.
   */
  public val actionId: String,
  public val windowId: WindowId,
) : InteractionEvent {
  init {
    requireStableId(menuId, "menuId")
    requireStableId(actionId, "actionId")
  }
}

/** Latest selection is a state snapshot and should normally be held by StateFlow. */
/**
 * SelectionState is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class SelectionState(
  /** Stable identity of the selection owner; it is not an authorization principal.
   */
  public val ownerId: String,
  /** Opaque handle to the selected resource; null exactly when selectedCount is zero.
   */
  public val selection: ResourceId?,
  /** Number of selected resources represented by this state snapshot.
   */
  public val selectedCount: Int,
  /** Revision of this owner's selection state; consumers compare only within the same owner.
   */
  public val revision: EventVersion,
) {
  init {
    requireStableId(ownerId, "ownerId")
    require(selectedCount >= 0) { "selectedCount must be non-negative" }
    require(selectedCount == 0 == (selection == null)) {
      "A selected resource is required when the selection is non-empty"
    }
  }
}
