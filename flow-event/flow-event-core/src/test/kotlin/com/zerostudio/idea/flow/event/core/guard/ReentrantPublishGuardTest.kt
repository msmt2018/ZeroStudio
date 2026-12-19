package com.zerostudio.idea.flow.event.core.guard

import com.zerostudio.idea.flow.event.core.error.EventReentrantPublishException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReentrantPublishGuardTest {
  @Test
  fun nestedPublicationIsRejectedAtConfiguredDepthAndGuardRecovers() = runBlocking {
    val guard = ReentrantPublishGuard(maximumDepth = 2)

    assertThrows(EventReentrantPublishException::class.java) {
      kotlinx.coroutines.runBlocking {
        guard.guarded {
          guard.guarded {
            guard.guarded { "unreachable" }
          }
        }
      }
    }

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
