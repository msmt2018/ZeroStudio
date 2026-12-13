package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.platform.LocalInspectionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditorComposeFrameClockEffectTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun requestIsDeliveredAtComposeFrameBoundary() {
    val queue = EditorComposeFrameRequestQueue()
    val delivered = mutableListOf<Pair<Long, Long>>()

    composeRule.setContent {
      EditorComposeFrameClockEffect(queue) { generation, frameTimeNanos ->
        delivered += generation to frameTimeNanos
      }
    }

    composeRule.runOnIdle {
      assertTrue(queue.requestFrame(1L))
    }
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.waitForIdle()

    composeRule.runOnIdle {
      assertEquals(1, delivered.size)
      assertEquals(1L, delivered.single().first)
      assertTrue(delivered.single().second > 0L)
    }
  }

  @Test
  fun conflatedQueueRetainsLatestPendingGeneration() {
    val queue = EditorComposeFrameRequestQueue()
    assertTrue(queue.requestFrame(1L))
    assertTrue(queue.requestFrame(2L))
    assertTrue(queue.requestFrame(3L))

    kotlinx.coroutines.runBlocking {
      assertEquals(3L, queue.receiveRequest())
    }
    queue.close()
    assertFalse(queue.requestFrame(4L))
  }

  @Test
  fun callbackFailureIsReportedAndNextRequestStillDispatches() {
    val queue = EditorComposeFrameRequestQueue()
    val reported = mutableListOf<Exception>()
    val delivered = mutableListOf<Long>()

    composeRule.setContent {
      EditorComposeFrameClockEffect(
        queue = queue,
        onFrame = { generation, _ ->
          if (generation == 1L) throw IllegalStateException("frame callback failed")
          delivered += generation
        },
        onFrameFailure = reported::add,
      )
    }

    composeRule.runOnIdle {
      queue.requestFrame(1L)
    }
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.waitForIdle()

    composeRule.runOnIdle {
      queue.requestFrame(2L)
    }
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.waitForIdle()

    composeRule.runOnIdle {
      assertEquals("frame callback failed", reported.single().message)
      assertEquals(listOf(2L), delivered)
    }
  }
}
