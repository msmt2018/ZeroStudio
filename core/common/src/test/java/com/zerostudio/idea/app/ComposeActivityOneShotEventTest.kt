/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ComposeActivityOneShotEventTest {

  @Test
  fun consumeReturnsPayloadOnlyOnce() {
    val event = ComposeActivityOneShotEvent(sequence = 1L, payload = "navigate")

    assertThat(event.consume()).isEqualTo("navigate")
    assertThat(event.isConsumed).isTrue()
    assertThat(event.consume()).isNull()
  }

  @Test
  fun consumeResultDistinguishesUnconsumedNullFromAlreadyConsumed() {
    val event = ComposeActivityOneShotEvent<String?>(sequence = 2L, payload = null)

    val first = event.consumeResult()
    assertThat(first).isNotNull()
    assertThat(first!!.getOrNull()).isNull()
    assertThat(event.consumeResult()).isNull()
  }

  @Test
  fun sequenceIsPreserved() {
    val event = ComposeActivityOneShotEvent(sequence = 42L, payload = Unit)

    assertThat(event.sequence).isEqualTo(42L)
  }
}
