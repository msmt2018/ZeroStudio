/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivityTaskSchedulerTest {

  @Test
  fun startedTaskIsCancelledOnStopAndRestartedOnNextStart() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val owner = TestLifecycleOwner()
      val scheduler = ActivityTaskScheduler(owner.lifecycle) { throw it }
      var starts = 0

      val job = scheduler.launchStarted {
        starts += 1
        awaitCancellation()
      }

      owner.lifecycle.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertThat(starts).isEqualTo(1)

      owner.lifecycle.currentState = Lifecycle.State.CREATED
      runCurrent()
      assertThat(starts).isEqualTo(1)

      owner.lifecycle.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertThat(starts).isEqualTo(2)

      scheduler.close()
      scheduler.close()
      runCurrent()

      assertThat(scheduler.isClosed).isTrue()
      assertThat(job.isCancelled).isTrue()
    } finally {
      Dispatchers.resetMain()
    }
  }

  private class TestLifecycleOwner : LifecycleOwner {
    override val lifecycle: LifecycleRegistry = LifecycleRegistry(this)
  }
}
