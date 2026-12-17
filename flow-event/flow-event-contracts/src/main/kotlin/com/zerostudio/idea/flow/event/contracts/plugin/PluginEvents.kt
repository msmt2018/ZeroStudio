package com.zerostudio.idea.flow.event.contracts.plugin

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.CapabilityId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.PluginId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Plugin facts carry stable IDs only, never plugin instances, class loaders, or credentials. */
public sealed interface PluginEvent : Event

/**
 * Stable typed topic definitions for the Plugin contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object PluginTopics {
  public val events: EventTopic<PluginEvent> =
    EventTopic.of<PluginEvent>("zerostudio.plugin.events", schemaVersion = ContractSchemaVersions.PLUGIN)
}

/**
 * Reported transition labels in the Plugin domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class PluginTransition {
  INSTALLED, UNINSTALLED, ENABLED, DISABLED, LOADED, UNLOADED, INITIALIZATION_FAILED,
}

/**
 * PluginLifecycleChanged is a Plugin-domain contract describing an authoritative cross-module fact.
 * The owning Plugin producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. plugin, extension, capability, provider and service lifecycle facts; plugin executable objects and capability secrets are excluded.
 */
public data class PluginLifecycleChanged(
  public val pluginId: PluginId,
  public val transition: PluginTransition,
  public val failureCode: FailureCode? = null,
) : PluginEvent {
  init {
    require(transition == PluginTransition.INITIALIZATION_FAILED == (failureCode != null)) {
      "A failure code is required only when plugin initialization fails"
    }
  }
}

/**
 * Reported transition labels in the Plugin domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ExtensionTransition { REGISTERED, UNREGISTERED, ACTIVATED, DEACTIVATED }

/**
 * ExtensionLifecycleChanged is a Plugin-domain contract describing an authoritative cross-module fact.
 * The owning Plugin producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. plugin, extension, capability, provider and service lifecycle facts; plugin executable objects and capability secrets are excluded.
 */
public data class ExtensionLifecycleChanged(
  public val pluginId: PluginId,
  /** Stable extension identity within its owning plugin; not an extension display name.
   */
  public val extensionId: String,
  public val transition: ExtensionTransition,
) : PluginEvent {
  init {
    requireStableId(extensionId, "extensionId")
  }
}

/**
 * Reported transition labels in the Plugin domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class CapabilityTransition { REGISTERED, REVOKED, CHANGED }

/**
 * CapabilityChanged is a Plugin-domain contract describing an authoritative cross-module fact.
 * The owning Plugin producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. plugin, extension, capability, provider and service lifecycle facts; plugin executable objects and capability secrets are excluded.
 */
public data class CapabilityChanged(
  public val pluginId: PluginId,
  public val capabilityId: CapabilityId,
  public val transition: CapabilityTransition,
) : PluginEvent

/**
 * Reported transition labels in the Plugin domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ProviderTransition { REGISTERED, REMOVED, CONNECTED, DISCONNECTED, FAILED }

/**
 * ProviderLifecycleChanged is a Plugin-domain contract describing an authoritative cross-module fact.
 * The owning Plugin producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. plugin, extension, capability, provider and service lifecycle facts; plugin executable objects and capability secrets are excluded.
 */
public data class ProviderLifecycleChanged(
  public val providerId: ResourceId,
  public val transition: ProviderTransition,
  public val failureCode: FailureCode? = null,
) : PluginEvent {
  init {
    require(transition == ProviderTransition.FAILED == (failureCode != null)) {
      "A failure code is required only for failed providers"
    }
  }
}

/**
 * Reported transition labels in the Plugin domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ServiceTransition { STARTED, STOPPED, RESTARTED, UNAVAILABLE }

/**
 * ServiceLifecycleChanged is a Plugin-domain contract describing an authoritative cross-module fact.
 * The owning Plugin producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. plugin, extension, capability, provider and service lifecycle facts; plugin executable objects and capability secrets are excluded.
 */
public data class ServiceLifecycleChanged(
  public val serviceId: ResourceId,
  public val transition: ServiceTransition,
  public val failureCode: FailureCode? = null,
) : PluginEvent {
  init {
    require(transition == ServiceTransition.UNAVAILABLE == (failureCode != null)) {
      "A failure code is required only for unavailable services"
    }
  }
}
