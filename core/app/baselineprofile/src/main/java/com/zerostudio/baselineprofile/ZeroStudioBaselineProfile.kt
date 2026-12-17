package com.zerostudio.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Captures the actual ZeroStudio launcher path on a configured physical device.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class ZeroStudioBaselineProfile {

  @get:Rule
  val baselineProfileRule = BaselineProfileRule()

  @Test
  fun startup() {
    val targetPackage =
      InstrumentationRegistry.getArguments().getString("targetAppId")
        ?: error("targetAppId instrumentation argument was not supplied")

    baselineProfileRule.collect(
      packageName = targetPackage,
      includeInStartupProfile = true,
    ) {
      pressHome()
      startActivityAndWait()
      device.waitForIdle()
    }
  }
}
