package com.zerostudio.idea.flow.event.contracts.settings

import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.SettingKey
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Settings facts identify a key and revision, never an untyped or potentially secret value. */
public sealed interface SettingsEvent : Event

/**
 * Stable typed topic definitions for the Settings contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object SettingsTopics {
  public val events: EventTopic<SettingsEvent> =
    EventTopic.of<SettingsEvent>("zerostudio.settings.events")
}

/**
 * PreferenceChanged is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class PreferenceChanged(
  public val key: SettingKey,
  public val revision: ContractRevision,
) : SettingsEvent

/**
 * PreferenceRemoved is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class PreferenceRemoved(
  public val key: SettingKey,
  public val revision: ContractRevision,
) : SettingsEvent

/**
 * SettingsSnapshotChanged is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class SettingsSnapshotChanged(
  public val revision: ContractRevision,
) : SettingsEvent

/**
 * ThemeChanged is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class ThemeChanged(
  public val themeId: String,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    require(themeId.isNotBlank()) { "themeId must not be blank" }
  }
}

/**
 * ConfigurationRejected is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class ConfigurationRejected(
  public val configurationId: String,
  public val failureCode: FailureCode,
  public val revision: ContractRevision?,
) : SettingsEvent {
  init {
    require(configurationId.isNotBlank()) { "configurationId must not be blank" }
  }
}

/**
 * FeatureFlagChanged is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class FeatureFlagChanged(
  public val flagId: String,
  public val enabled: Boolean,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    require(flagId.isNotBlank()) { "flagId must not be blank" }
  }
}

/**
 * ConfigurationLoaded is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class ConfigurationLoaded(
  public val configurationId: String,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    require(configurationId.isNotBlank()) { "configurationId must not be blank" }
  }
}
