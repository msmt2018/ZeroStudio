/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import com.google.common.truth.Truth.assertThat
import java.io.Closeable
import org.junit.Test

class ActivityResourceScopeTest {

  @Test
  fun closesResourcesInReverseOrderAndOnlyOnce() {
    val scope = ActivityResourceScope()
    val closed = mutableListOf<Int>()

    scope.own(Closeable { closed += 1 })
    scope.own(Closeable { closed += 2 })
    scope.register { closed += 3 }

    scope.close()
    scope.close()

    assertThat(closed).containsExactly(3, 2, 1).inOrder()
    assertThat(scope.isClosed).isTrue()
  }

  @Test
  fun cleanupHandleCanBeClosedBeforeScope() {
    val scope = ActivityResourceScope()
    var closeCount = 0
    val handle = scope.register { closeCount += 1 }

    handle.close()
    scope.close()

    assertThat(closeCount).isEqualTo(1)
  }

  @Test
  fun resourceRegisteredAfterCloseIsImmediatelyClosedAndRejected() {
    val scope = ActivityResourceScope()
    scope.close()
    var closeCount = 0

    val failure = runCatching {
      scope.own(Closeable { closeCount += 1 })
    }.exceptionOrNull()

    assertThat(closeCount).isEqualTo(1)
    assertThat(failure).isInstanceOf(IllegalStateException::class.java)
  }
}
