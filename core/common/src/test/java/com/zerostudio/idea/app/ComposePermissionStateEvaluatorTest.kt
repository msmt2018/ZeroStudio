/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ComposePermissionStateEvaluatorTest {

  @Test
  fun firstDenialRemainsRequestableWhenRationaleIsNotYetShown() {
    assertThat(
      ComposePermissionStateEvaluator.deniedStatus(
        shouldShowRationale = false,
        previousDenials = 0,
      )
    ).isEqualTo(ComposePermissionStatus.DENIED_CAN_ASK_AGAIN)
  }

  @Test
  fun rationaleMeansPermissionCanBeRequestedAgain() {
    assertThat(
      ComposePermissionStateEvaluator.deniedStatus(
        shouldShowRationale = true,
        previousDenials = 3,
      )
    ).isEqualTo(ComposePermissionStatus.DENIED_CAN_ASK_AGAIN)
  }

  @Test
  fun previousDenialWithoutRationaleMeansPermanentDenial() {
    assertThat(
      ComposePermissionStateEvaluator.deniedStatus(
        shouldShowRationale = false,
        previousDenials = 1,
      )
    ).isEqualTo(ComposePermissionStatus.DENIED_PERMANENTLY)
  }
}
