package com.zerostudio.idea.flow.event.contracts.interaction

import com.zerostudio.idea.flow.event.contracts.common.ActionId
import com.zerostudio.idea.flow.event.contracts.common.ComponentId
import com.zerostudio.idea.flow.event.contracts.common.RouteId
import com.zerostudio.idea.flow.event.contracts.common.WindowId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.core.model.EventVersion

/**
 * ActionTriggered is a Interaction-domain contract describing an authoritative cross-module fact.
 * The owning Interaction producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. cross-module action, navigation, window, dialog, tab, menu and selection facts; widget-local callbacks remain local.
 */
public data class ActionTriggered(
  /** Stable action identifier emitted by the action owner; it is not a display label.
   */
  public val actionId: ActionId,
  public val windowId: WindowId? = null,
  public val correlationId: CorrelationId? = null,
) : InteractionEvent {
  init {
    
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
  public val routeId: RouteId,
  public val windowId: WindowId,
  public val correlationId: CorrelationId? = null,
) : InteractionEvent {
  init {
    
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
  public val dialogId: ResourceId,
  public val outcome: DialogOutcome,
  public val windowId: WindowId,
) : InteractionEvent {
  init {
    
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
  public val tabId: ResourceId,
) : InteractionEvent {
  init {
    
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
  public val menuId: ResourceId,
  /** Stable action identifier emitted by the action owner; it is not a display label.
   */
  public val actionId: String,
  public val windowId: WindowId,
) : InteractionEvent {
  init {
    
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
  public val ownerId: ResourceId,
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
    
    require(selectedCount >= 0) { "selectedCount must be non-negative" }
    require(selectedCount == 0 == (selection == null)) {
      "A selected resource is required when the selection is non-empty"
    }
  }
}

/** Lifecycle transitions for a tab within one window. */
public enum class TabTransition { CREATED, CLOSED, MOVED, PINNED, UNPINNED }

/** A stable tab lifecycle fact; titles and UI handles are excluded. */
public data class TabLifecycleChanged(
  public val windowId: WindowId,
  public val tabId: ResourceId,
  public val transition: TabTransition,
) : InteractionEvent

/** Lifecycle transitions for dockable panels. */
public enum class PanelTransition { OPENED, CLOSED, RESIZED, DOCKED, FLOATED }

/** A panel lifecycle fact without geometry or view references. */
public data class PanelLifecycleChanged(
  public val windowId: WindowId,
  public val panelId: ResourceId,
  public val transition: PanelTransition,
) : InteractionEvent

/** Focus target transition; the component identifier is opaque and bounded. */
public data class FocusTransitioned(
  public val windowId: WindowId,
  public val targetComponentId: ComponentId,
  public val focused: Boolean,
) : InteractionEvent

/** Toolbar action fact; labels and view references are excluded. */
public data class ToolbarActionTriggered(
  public val windowId: WindowId,
  public val toolbarId: ResourceId,
  public val actionId: ActionId,
) : InteractionEvent
