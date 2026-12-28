package com.zerostudio.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures cold-start TTID with and without profile-guided compilation.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class ZeroStudioStartupBenchmark {

  @get:Rule
  val benchmarkRule = MacrobenchmarkRule()

  @Test
  fun coldStartupWithoutProfile() = measure(CompilationMode.None(), StartupMode.COLD)

  @Test
  fun coldStartupWithBaselineProfile() =
    measure(CompilationMode.Partial(BaselineProfileMode.Require), StartupMode.COLD)

  @Test
  fun warmStartupWithoutProfile() = measure(CompilationMode.None(), StartupMode.WARM)

  private fun measure(compilationMode: CompilationMode, startupMode: StartupMode) {
    val targetPackage =
      InstrumentationRegistry.getArguments().getString("targetAppId")
        ?: error("targetAppId instrumentation argument was not supplied")

    benchmarkRule.measureRepeated(
      packageName = targetPackage,
      metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
      compilationMode = compilationMode,
      startupMode = startupMode,
      iterations = 10,
      setupBlock = { pressHome() },
      measureBlock = { startActivityAndWait() },
    )
  }
}
