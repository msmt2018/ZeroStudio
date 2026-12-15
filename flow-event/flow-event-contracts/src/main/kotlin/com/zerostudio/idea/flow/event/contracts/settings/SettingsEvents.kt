package com.zerostudio.idea.flow.event.contracts.settings

import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.SettingKey
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Settings facts identify a key and revision, never an untyped or potentially secret value. */
public sealed interface SettingsEvent : Event

public object SettingsTopics {
  public val events: EventTopic<SettingsEvent> =
    EventTopic.of<SettingsEvent>("zerostudio.settings.events")
}

public data class PreferenceChanged(
  public val key: SettingKey,
  public val revision: ContractRevision,
) : SettingsEvent

public data class PreferenceRemoved(
  public val key: SettingKey,
  public val revision: ContractRevision,
) : SettingsEvent

public data class SettingsSnapshotChanged(
  public val revision: ContractRevision,
) : SettingsEvent

public data class ThemeChanged(
  public val themeId: String,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    require(themeId.isNotBlank()) { "themeId must not be blank" }
  }
}

public data class ConfigurationRejected(
  public val configurationId: String,
  public val failureCode: FailureCode,
  public val revision: ContractRevision?,
) : SettingsEvent {
  init {
    require(configurationId.isNotBlank()) { "configurationId must not be blank" }
  }
}

public data class FeatureFlagChanged(
  public val flagId: String,
  public val enabled: Boolean,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    require(flagId.isNotBlank()) { "flagId must not be blank" }
  }
}

public data class ConfigurationLoaded(
  public val configurationId: String,
  public val revision: ContractRevision,
) : SettingsEvent {
  init {
    require(configurationId.isNotBlank()) { "configurationId must not be blank" }
  }
}
