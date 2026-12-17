package com.zerostudio.idea.flow.event.contracts.lifecycle

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Platform-neutral lifecycle facts; Android lifecycle objects are never retained in payloads. */
public sealed interface LifecycleEvent : Event

/**
 * Stable typed topic definitions for the Application / Lifecycle contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object LifecycleTopics {
  public val events: EventTopic<LifecycleEvent> =
    EventTopic.of<LifecycleEvent>("zerostudio.lifecycle.events", schemaVersion = ContractSchemaVersions.LIFECYCLE)
}

/**
 * Reported transition labels in the Application / Lifecycle domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ApplicationTransition { STARTED, STOPPING, FOREGROUND, BACKGROUND, CONFIGURATION_CHANGED }

/**
 * ApplicationLifecycleChanged is a Lifecycle-domain contract describing an authoritative cross-module fact.
 * The owning Lifecycle producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. application, resource, component, system-pressure and app-mode facts; platform lifecycle objects are not retained.
 */
public data class ApplicationLifecycleChanged(
  public val transition: ApplicationTransition,
  /** Revision of the application configuration after this configuration-change transition.
   */
  public val configurationRevision: EventVersion? = null,
) : LifecycleEvent {
  init {
    require(transition == ApplicationTransition.CONFIGURATION_CHANGED ==
      (configurationRevision != null)) {
      "A configuration revision is required only for configuration changes"
    }
  }
}

/**
 * Reported transition labels in the Application / Lifecycle domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ResourceTransition { CREATED, DISPOSED, RELEASED, UNAVAILABLE }

/**
 * ResourceLifecycleChanged is a Lifecycle-domain contract describing an authoritative cross-module fact.
 * The owning Lifecycle producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. application, resource, component, system-pressure and app-mode facts; platform lifecycle objects are not retained.
 */
public data class ResourceLifecycleChanged(
  /** Opaque resource identity; resource details remain owned by the subsystem that created it.
   */
  public val resourceId: ResourceId,
  public val transition: ResourceTransition,
  public val failureCode: FailureCode? = null,
) : LifecycleEvent {
  init {
    require(transition == ResourceTransition.UNAVAILABLE == (failureCode != null)) {
      "A failure code is required only for unavailable resources"
    }
  }
}

/**
 * Category labels for the corresponding domain operation or resource in the Application / Lifecycle domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ComponentKind { ACTIVITY, FRAGMENT, SERVICE }
/**
 * Reported transition labels in the Application / Lifecycle domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ComponentTransition {
  CREATED, STARTED, RESUMED, PAUSED, STOPPED, DESTROYED, CONNECTED, DISCONNECTED,
}

/**
 * ComponentLifecycleChanged is a Lifecycle-domain contract describing an authoritative cross-module fact.
 * The owning Lifecycle producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. application, resource, component, system-pressure and app-mode facts; platform lifecycle objects are not retained.
 */
public data class ComponentLifecycleChanged(
  public val componentId: ResourceId,
  public val kind: ComponentKind,
  public val transition: ComponentTransition,
) : LifecycleEvent

/**
 * Finite classification values used by domain event payloads in the Application / Lifecycle domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class SystemPressure { NORMAL, MEMORY_PRESSURE, LOW_STORAGE, PROCESS_IMPORTANCE_CHANGED }

/**
 * SystemPressureChanged is a Lifecycle-domain contract describing an authoritative cross-module fact.
 * The owning Lifecycle producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. application, resource, component, system-pressure and app-mode facts; platform lifecycle objects are not retained.
 */
public data class SystemPressureChanged(
  public val pressure: SystemPressure,
  /** Normalized pressure severity in the inclusive range 0..100. */
  public val severity: Int,
) : LifecycleEvent {
  init {
    require(severity in 0..100) { "severity must be between 0 and 100" }
  }
}

/**
 * Mode values carried by domain state events in the Application / Lifecycle domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class AppMode { NORMAL, SAFE, DEVELOPER }

/**
 * AppModeChanged is a Lifecycle-domain contract describing an authoritative cross-module fact.
 * The owning Lifecycle producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. application, resource, component, system-pressure and app-mode facts; platform lifecycle objects are not retained.
 */
public data class AppModeChanged(public val mode: AppMode) : LifecycleEvent
