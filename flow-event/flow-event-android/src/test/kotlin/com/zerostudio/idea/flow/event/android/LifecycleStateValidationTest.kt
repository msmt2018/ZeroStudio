package com.zerostudio.idea.flow.event.android

import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertThrows
import org.junit.Test

class LifecycleStateValidationTest {
  @Test
  fun acceptsOnlyRepeatableActiveStates() {
    Lifecycle.State.CREATED.requireValidMinActiveState()
    Lifecycle.State.STARTED.requireValidMinActiveState()
    Lifecycle.State.RESUMED.requireValidMinActiveState()
  }

  @Test
  fun rejectsInitializedAndDestroyedStatesBeforeStartingWork() {
    assertThrows(IllegalArgumentException::class.java) {
      Lifecycle.State.INITIALIZED.requireValidMinActiveState()
    }
    assertThrows(IllegalArgumentException::class.java) {
      Lifecycle.State.DESTROYED.requireValidMinActiveState()
    }
  }
}
