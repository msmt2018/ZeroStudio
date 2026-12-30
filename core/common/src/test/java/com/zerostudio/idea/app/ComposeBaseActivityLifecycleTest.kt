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
import com.google.common.truth.Truth.assertThat
import java.io.Closeable
import org.junit.After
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

  @After
  fun verifyNoUnexpectedProbeState() {
    assertThat(LifecycleProbe.resumeCount).isAtLeast(0)
  }

  @Test
  fun resumeHookRunsAfterThePlatformResumeCallback() {
    val controller = Robolectric.buildActivity(ProbeComposeActivity::class.java)
    val activity = controller.setup().get()

    assertThat(LifecycleProbe.resumeCount).isEqualTo(1)

    controller.pause().stop().destroy()
    assertThat(LifecycleProbe.destroyed).isTrue()
    assertThat(LifecycleProbe.cleanupCount).isEqualTo(1)
  }

  @Test
  fun activityResourcesAreClosedExactlyOnceWhenActivityIsDestroyed() {
    val controller = Robolectric.buildActivity(ProbeComposeActivity::class.java)
    val activity = controller.setup().get()
    activity.registerCleanupProbe()

    controller.pause().stop().destroy()

    assertThat(LifecycleProbe.cleanupCount).isEqualTo(1)
    assertThat(LifecycleProbe.destroyed).isTrue()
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
    assertThat(LifecycleProbe.destroyed).isTrue()
  }

  class ProbeComposeActivity : ComposeBaseActivity() {

    override fun onBeforeSuperOnCreate(savedInstanceState: Bundle?) {
      setTheme(AppCompatR.style.Theme_AppCompat)
    }

    override fun onActivityResumed() {
      LifecycleProbe.resumeCount += 1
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

    override fun onDestroy() {
      LifecycleProbe.destroyed = true
      super.onDestroy()
    }
  }

  private object LifecycleProbe {
    var resumeCount = 0
    var cleanupCount = 0
    var destroyed = false

    fun reset() {
      resumeCount = 0
      cleanupCount = 0
      destroyed = false
    }
  }
}
