package com.zerostudio.idea.flow.event.contracts.lifecycle

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Platform-neutral lifecycle facts; Android lifecycle objects are never retained in payloads. */
public sealed interface LifecycleEvent : Event

public object LifecycleTopics {
  public val events: EventTopic<LifecycleEvent> =
    EventTopic.of<LifecycleEvent>("zerostudio.lifecycle.events")
}

public enum class ApplicationTransition { STARTED, STOPPING, FOREGROUND, BACKGROUND, CONFIGURATION_CHANGED }

public data class ApplicationLifecycleChanged(
  public val transition: ApplicationTransition,
  public val configurationRevision: EventVersion? = null,
) : LifecycleEvent {
  init {
    require((transition == ApplicationTransition.CONFIGURATION_CHANGED) ==
      (configurationRevision != null)) {
      "A configuration revision is required only for configuration changes"
    }
  }
}

public enum class ResourceTransition { CREATED, DISPOSED, RELEASED, UNAVAILABLE }

public data class ResourceLifecycleChanged(
  public val resourceId: ResourceId,
  public val transition: ResourceTransition,
  public val failureCode: FailureCode? = null,
) : LifecycleEvent {
  init {
    require((transition == ResourceTransition.UNAVAILABLE) == (failureCode != null)) {
      "A failure code is required only for unavailable resources"
    }
  }
}

public enum class ComponentKind { ACTIVITY, FRAGMENT, SERVICE }
public enum class ComponentTransition {
  CREATED, STARTED, RESUMED, PAUSED, STOPPED, DESTROYED, CONNECTED, DISCONNECTED,
}

public data class ComponentLifecycleChanged(
  public val componentId: ResourceId,
  public val kind: ComponentKind,
  public val transition: ComponentTransition,
) : LifecycleEvent

public enum class SystemPressure { NORMAL, MEMORY_PRESSURE, LOW_STORAGE, PROCESS_IMPORTANCE_CHANGED }

public data class SystemPressureChanged(
  public val pressure: SystemPressure,
  public val severity: Int,
) : LifecycleEvent {
  init {
    require(severity in 0..100) { "severity must be between 0 and 100" }
  }
}

public enum class AppMode { NORMAL, SAFE, DEVELOPER }

public data class AppModeChanged(public val mode: AppMode) : LifecycleEvent
