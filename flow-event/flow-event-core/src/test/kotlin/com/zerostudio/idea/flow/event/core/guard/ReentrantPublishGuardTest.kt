package com.zerostudio.idea.flow.event.core.guard

import com.zerostudio.idea.flow.event.core.error.EventReentrantPublishException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ReentrantPublishGuardTest {
  @Test
  fun nestedPublicationIsRejectedAtConfiguredDepthAndGuardRecovers() = runBlocking {
    val guard = ReentrantPublishGuard(maximumDepth = 2)

    val failure = try {
      guard.guarded {
        guard.guarded {
          guard.guarded { "unreachable" }
        }
      }
      null
    } catch (expected: EventReentrantPublishException) {
      expected
    }

    assertNotNull(failure)
    assertEquals(2, failure?.maximumDepth)
    assertEquals("recovered", guard.guarded { "recovered" })
  }

  @Test
  fun independentCoroutinesStartWithIndependentDepth() = runBlocking {
    val guard = ReentrantPublishGuard(maximumDepth = 1)
    val first = async { guard.guarded { "first" } }
    val second = async { guard.guarded { "second" } }

    assertEquals("first", first.await())
    assertEquals("second", second.await())
  }
}
