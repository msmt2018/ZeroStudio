package com.zerostudio.idea.flow.event.contracts.settings

import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.SettingKey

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
  /** Stable theme identifier, not a serialized theme definition or display label.
   */
  public val themeId: ResourceId,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
  }
}

/**
 * ConfigurationRejected is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class ConfigurationRejected(
  /** Stable identity of the configuration being loaded or rejected.
   */
  public val configurationId: ResourceId,
  public val failureCode: FailureCode,
  public val revision: ContractRevision?,
) : SettingsEvent {
  init {
  }
}

/**
 * FeatureFlagChanged is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class FeatureFlagChanged(
  /** Stable feature-flag identifier; the event carries its enabled state, not flag policy.
   */
  public val flagId: ResourceId,
  public val enabled: Boolean,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
  }
}

/**
 * ConfigurationLoaded is a Settings-domain contract describing an authoritative cross-module fact.
 * The owning Settings producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. preference/configuration/theme/feature-flag facts keyed by stable identifiers and revisions; setting values are intentionally absent.
 */
public data class ConfigurationLoaded(
  /** Stable identity of the configuration being loaded or rejected.
   */
  public val configurationId: String,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    requireStableId(configurationId, "configurationId")
  }
}

/** A configuration was reset to its repository-owned default state. */
public data class ConfigurationReset(
  public val configurationId: ResourceId,
  public val revision: ContractRevision,
) : SettingsEvent

/** Editor appearance metadata changed; actual theme/font values remain in Settings storage. */
public data class EditorAppearanceChanged(
  public val themeId: ResourceId,
  public val fontRevision: ContractRevision,
  public val revision: ContractRevision,
) : SettingsEvent
