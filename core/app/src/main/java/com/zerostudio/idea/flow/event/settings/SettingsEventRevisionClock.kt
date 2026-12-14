package com.zerostudio.idea.flow.event.settings

import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.SettingKey
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceChanged
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceRemoved
import com.zerostudio.idea.flow.event.contracts.settings.SettingsSnapshotChanged
import java.util.concurrent.atomic.AtomicLong

internal class SettingsEventRevisionClock {
  private val revision = AtomicLong()

  fun preferenceChanged(key: String): PreferenceChanged =
    PreferenceChanged(SettingKey(key), ContractRevision(nextRevision()))

  fun preferenceRemoved(key: String): PreferenceRemoved =
    PreferenceRemoved(SettingKey(key), ContractRevision(nextRevision()))

  fun snapshotChanged(): SettingsSnapshotChanged =
    SettingsSnapshotChanged(ContractRevision(nextRevision()))

  private fun nextRevision(): Long = revision.updateAndGet { current -> Math.addExact(current, 1L) }
}
