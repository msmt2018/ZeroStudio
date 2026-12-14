package com.zerostudio.idea.flow.event.runtime.resource

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceLeaseRegistryTest {
  @Test
  fun registryReleasesInReverseOrderAndDirectReleaseIsIdempotent() = runBlocking {
    val registry = ResourceLeaseRegistry()
    val releaseOrder = mutableListOf<String>()
    val first = registry.register("first") { releaseOrder.add("first") }
    val second = registry.register("second") { releaseOrder.add("second") }
    val third = registry.register("third") { releaseOrder.add("third") }

    third.release()
    third.release()
    registry.close()
    registry.close()

    assertEquals(listOf("third", "second", "first"), releaseOrder)
    assertEquals(ResourceLeaseState.RELEASED, first.state)
    assertEquals(ResourceLeaseState.RELEASED, second.state)
    assertEquals(ResourceLeaseState.RELEASED, third.state)
    assertEquals(0, registry.size)
  }

  @Test
  fun concurrentReleaseExecutesResourceActionOnlyOnce() = runBlocking {
    val registry = ResourceLeaseRegistry()
    val releaseCount = AtomicInteger()
    val lease = registry.register("connection") { releaseCount.incrementAndGet() }

    List(4) { async { lease.release() } }.awaitAll()

    assertEquals(1, releaseCount.get())
    assertEquals(ResourceLeaseState.RELEASED, lease.state)
    assertEquals(0, registry.size)
    registry.close()
  }

  @Test
  fun duplicateRegistrationReleasesTheRejectedResource() = runBlocking {
    val registry = ResourceLeaseRegistry()
    val releaseCount = AtomicInteger()
    registry.register("duplicate") {}

    try {
      registry.register("duplicate") { releaseCount.incrementAndGet() }
      throw AssertionError("Expected duplicate resource lease registration to fail")
    } catch (failure: IllegalStateException) {
      assertTrue(failure.message.orEmpty().contains("already in use"))
    }

    assertEquals(1, releaseCount.get())
    registry.close()
  }

  @Test
  fun registrationAfterCloseReleasesTheOfferedResourceAndFails() = runBlocking {
    val registry = ResourceLeaseRegistry()
    val releaseCount = AtomicInteger()
    registry.close()

    try {
      registry.register("late") { releaseCount.incrementAndGet() }
      throw AssertionError("Expected registration after close to fail")
    } catch (failure: IllegalStateException) {
      assertTrue(failure.message.orEmpty().contains("closing"))
    }

    assertEquals(1, releaseCount.get())
    assertEquals(0, registry.size)
  }

  @Test
  fun closeContinuesAfterReleaseFailureAndSurfacesFailureToAllCallers() = runBlocking {
    val registry = ResourceLeaseRegistry()
    val successfulReleaseCount = AtomicInteger()
    val releaseFailure = IllegalStateException("release failed")
    val unavailable = registry.register("unavailable") { throw releaseFailure }
    registry.register("healthy") { successfulReleaseCount.incrementAndGet() }

    try {
      registry.close()
      throw AssertionError("Expected lease release failure to be propagated")
    } catch (failure: IllegalStateException) {
      assertEquals("release failed", failure.message)
    }

    assertEquals(1, successfulReleaseCount.get())
    assertEquals(ResourceLeaseState.UNAVAILABLE, unavailable.state)
    assertEquals(0, registry.size)
    try {
      registry.close()
      throw AssertionError("Expected repeated close to preserve the failure")
    } catch (failure: IllegalStateException) {
      assertEquals("release failed", failure.message)
    }
  }
}
