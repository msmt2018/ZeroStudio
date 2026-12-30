/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ComposeActivityDiagnosticsTest {

  @Test
  fun recordsHostReadyDurationFromMonotonicClock() {
    var now = 100L
    val diagnostics = ComposeActivityDiagnostics(
      clockNanos = { now },
      activityInstanceId = "test-activity",
    )

    diagnostics.start()
    now = 12_000_100L
    diagnostics.markHostReady()

    val snapshot = diagnostics.snapshot.value
    assertThat(snapshot.activityInstanceId).isEqualTo("test-activity")
    assertThat(snapshot.createdAtElapsedNanos).isEqualTo(100L)
    assertThat(snapshot.hostReadyAtElapsedNanos).isEqualTo(12_000_100L)
    assertThat(snapshot.createToHostReadyMillis).isEqualTo(12L)
    assertThat(snapshot.firstFrameAtElapsedNanos).isNull()
    diagnostics.close()
  }

  @Test
  fun ignoresRepeatedStartAndHostReadyCalls() {
    var now = 1_000_000L
    val diagnostics = ComposeActivityDiagnostics(clockNanos = { now })

    diagnostics.start()
    now += 3_000_000L
    diagnostics.start()
    diagnostics.markHostReady()
    now += 9_000_000L
    diagnostics.markHostReady()

    assertThat(diagnostics.snapshot.value.createdAtElapsedNanos).isEqualTo(1_000_000L)
    assertThat(diagnostics.snapshot.value.createToHostReadyMillis).isEqualTo(3L)
    diagnostics.close()
  }

  @Test
  fun recordsOnlyFailureTypesAndAggregateCounts() {
    val diagnostics = ComposeActivityDiagnostics(clockNanos = { 5_000_000L })
    diagnostics.start()

    diagnostics.recordTaskFailure(IllegalStateException("private message"))
    diagnostics.recordTaskFailure(IllegalArgumentException("another private message"))
    diagnostics.recordResourceReleaseFailure(IllegalStateException("private cleanup detail"))

    val snapshot = diagnostics.snapshot.value
    assertThat(snapshot.taskFailureCount).isEqualTo(2L)
    assertThat(snapshot.resourceReleaseFailureCount).isEqualTo(1L)
    assertThat(snapshot.lastFailureType).isEqualTo(IllegalStateException::class.java.name)
    assertThat(snapshot.lastFailureType).doesNotContain("private")
    diagnostics.close()
  }

  @Test
  fun closeIsIdempotentAndStopsTaskFailureRecording() {
    val diagnostics = ComposeActivityDiagnostics(clockNanos = { 5_000_000L })
    diagnostics.start()
    diagnostics.close()
    diagnostics.close()

    diagnostics.recordTaskFailure(IllegalStateException("ignored"))
    val snapshot = diagnostics.snapshot.value

    assertThat(snapshot.isClosed).isTrue()
    assertThat(snapshot.taskFailureCount).isEqualTo(0L)
  }
}
