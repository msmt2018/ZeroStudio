/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.os.Bundle
import androidx.appcompat.R as AppCompatR
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import com.google.common.truth.Truth.assertThat
import java.io.Closeable
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposeBaseActivityLifecycleTest {

  @Before
  fun resetProbe() {
    LifecycleProbe.reset()
  }

  @Test
  fun resumeHookRunsAfterThePlatformResumeCallback() {
    val controller = Robolectric.buildActivity(ProbeComposeActivity::class.java)
    val activity = controller.setup().get()
    activity.registerCleanupProbe()

    assertThat(LifecycleProbe.hostCreatedCount).isEqualTo(1)
    assertThat(LifecycleProbe.hostCreatedLifecycleState).isEqualTo(Lifecycle.State.INITIALIZED)
    assertThat(LifecycleProbe.resumeCount).isEqualTo(1)
    assertThat(LifecycleProbe.resumeObservedResumedState).isTrue()

    controller.pause().stop().destroy()
    assertThat(LifecycleProbe.cleanupCount).isEqualTo(1)
  }

  @Test
  fun activityResourcesAreClosedExactlyOnceWhenActivityIsDestroyed() {
    val controller = Robolectric.buildActivity(ProbeComposeActivity::class.java)
    val activity = controller.setup().get()
    activity.registerCleanupProbe()

    controller.pause().stop().destroy()

    assertThat(LifecycleProbe.cleanupCount).isEqualTo(1)
  }

  @Test
  fun recreatedActivityReceivesItsOwnResumeAndCleanupLifecycle() {
    val firstController = Robolectric.buildActivity(ProbeComposeActivity::class.java)
    val firstActivity = firstController.setup().get()
    firstActivity.registerCleanupProbe()

    val state = Bundle()
    firstController.saveInstanceState(state).pause().stop().destroy()

    val secondController = Robolectric.buildActivity(ProbeComposeActivity::class.java)
    val secondActivity = secondController.create(state).start().resume().visible().get()
    secondActivity.registerCleanupProbe()

    assertThat(LifecycleProbe.resumeCount).isEqualTo(2)
    assertThat(LifecycleProbe.cleanupCount).isEqualTo(1)

    secondController.pause().stop().destroy()

    assertThat(LifecycleProbe.cleanupCount).isEqualTo(2)
  }

  class ProbeComposeActivity : ComposeBaseActivity() {

    override fun onBeforeSuperOnCreate(savedInstanceState: Bundle?) {
      setTheme(AppCompatR.style.Theme_AppCompat)
    }

    override fun onComposeHostCreated(savedInstanceState: Bundle?) {
      LifecycleProbe.hostCreatedCount += 1
      LifecycleProbe.hostCreatedLifecycleState = lifecycle.currentState
    }

    override fun onActivityResumed() {
      LifecycleProbe.resumeCount += 1
      LifecycleProbe.resumeObservedResumedState = lifecycle.currentState == Lifecycle.State.RESUMED
    }

    fun registerCleanupProbe() {
      ownActivityResource(
        Closeable {
          LifecycleProbe.cleanupCount += 1
        },
      )
    }

    @Composable
    override fun ScreenContent() {
      Box(modifier = Modifier.fillMaxSize())
    }
  }

  private object LifecycleProbe {
    var resumeCount = 0
    var cleanupCount = 0
    var hostCreatedCount = 0
    var hostCreatedLifecycleState: Lifecycle.State? = null
    var resumeObservedResumedState = false

    fun reset() {
      resumeCount = 0
      cleanupCount = 0
      hostCreatedCount = 0
      hostCreatedLifecycleState = null
      resumeObservedResumedState = false
    }
  }
}
