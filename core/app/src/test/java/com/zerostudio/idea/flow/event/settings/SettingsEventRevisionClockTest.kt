package com.zerostudio.idea.flow.event.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsEventRevisionClockTest {
  @Test
  fun settingsEventsReceiveIncreasingRevisions() {
    val clock = SettingsEventRevisionClock()

    val changed = clock.preferenceChanged("editor.font-size")
    val removed = clock.preferenceRemoved("editor.font-size")
    val snapshot = clock.snapshotChanged()

    assertEquals("editor.font-size", changed.key.value)
    assertEquals(1L, changed.revision.value)
    assertEquals("editor.font-size", removed.key.value)
    assertEquals(2L, removed.revision.value)
    assertEquals(3L, snapshot.revision.value)
  }

  @Test
  fun rejectsInvalidPreferenceKeysBeforeAllocatingARevision() {
    val clock = SettingsEventRevisionClock()

    try {
      clock.preferenceChanged("")
      throw AssertionError("Expected an empty key to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertEquals("SettingKey must not be blank", expected.message)
    }

    assertEquals(1L, clock.preferenceChanged("valid.key").revision.value)
  }
}
