package com.zerostudio.idea.flow.event.contracts.preview

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ComponentId
import com.zerostudio.idea.flow.event.contracts.common.PreviewId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Preview and design facts use stable IDs and never retain renderer or WebView objects. */
public sealed interface PreviewEvent : Event

/**
 * Stable typed topic definitions for the Preview / Design contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object PreviewTopics {
  public val events: EventTopic<PreviewEvent> =
    EventTopic.of<PreviewEvent>("zerostudio.preview.events", schemaVersion = ContractSchemaVersions.PREVIEW)
}

/**
 * Reported lifecycle or progress states in the Preview / Design domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class PreviewStatus { STARTED, UPDATED, STOPPED, FAILED, RELOADED }

/**
 * PreviewLifecycleChanged is a Preview-domain contract describing an authoritative cross-module fact.
 * The owning Preview producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preview navigation, resource and design-state facts; renderer/WebView instances and document content are excluded.
 */
public data class PreviewLifecycleChanged(
  public val previewId: PreviewId,
  public val status: PreviewStatus,
  public val failureCode: FailureCode? = null,
) : PreviewEvent {
  init {
    require(status == PreviewStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed previews"
    }
  }
}

/**
 * Terminal outcomes reported by the owning operation in the Preview / Design domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class NavigationOutcome { LOADED, FAILED }

/**
 * WebViewNavigationFinished is a Preview-domain contract describing an authoritative cross-module fact.
 * The owning Preview producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preview navigation, resource and design-state facts; renderer/WebView instances and document content are excluded.
 */
public data class WebViewNavigationFinished(
  public val previewId: PreviewId,
  /** Stable navigation identity within the preview; URL and response body are not embedded.
   */
  public val navigationId: String,
  public val outcome: NavigationOutcome,
  public val failureCode: FailureCode? = null,
) : PreviewEvent {
  init {
    requireStableId(navigationId, "navigationId")
    require(outcome == NavigationOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed navigation"
    }
  }
}

/**
 * DesignComponentSelected is a Preview-domain contract describing an authoritative cross-module fact.
 * The owning Preview producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preview navigation, resource and design-state facts; renderer/WebView instances and document content are excluded.
 */
public data class DesignComponentSelected(
  public val previewId: PreviewId,
  public val componentId: ResourceId?,
  /** Revision of the preview/design state represented by this event.
   */
  public val revision: EventVersion,
) : PreviewEvent

/**
 * PreviewResourceChanged is a Preview-domain contract describing an authoritative cross-module fact.
 * The owning Preview producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preview navigation, resource and design-state facts; renderer/WebView instances and document content are excluded.
 */
public data class PreviewResourceChanged(
  public val previewId: PreviewId,
  public val resourceId: ResourceId,
  public val available: Boolean,
  public val failureCode: FailureCode? = null,
) : PreviewEvent {
  init {
    require(available == (failureCode == null)) {
      "A failure code is required only for unavailable preview resources"
    }
  }
}

/**
 * Mode values carried by domain state events in the Preview / Design domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class DesignMode { ENABLED, DISABLED }

/**
 * DesignModeChanged is a Preview-domain contract describing an authoritative cross-module fact.
 * The owning Preview producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preview navigation, resource and design-state facts; renderer/WebView instances and document content are excluded.
 */
public data class DesignModeChanged(
  public val previewId: PreviewId,
  public val mode: DesignMode,
  /** Revision of the preview/design state represented by this event.
   */
  public val revision: EventVersion,
) : PreviewEvent

/**
 * ComponentPropertyChanged is a Preview-domain contract describing an authoritative cross-module fact.
 * The owning Preview producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preview navigation, resource and design-state facts; renderer/WebView instances and document content are excluded.
 */
public data class ComponentPropertyChanged(
  public val previewId: PreviewId,
  public val componentId: ComponentId,
  /** Stable design-property key; property values and component source are not embedded.
   */
  public val propertyKey: String,
  /** Revision of the preview/design state represented by this event.
   */
  public val revision: EventVersion,
) : PreviewEvent {
  init {
    requireStableId(propertyKey, "propertyKey")
  }
}
