package com.zerostudio.idea.editor.document.io.save

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SaveOperationRegistryTest {
  @Test fun sameTargetOperationsAreSerialized() = runBlocking {
    val registry = SaveOperationRegistry()
    val active = AtomicInteger()
    val maximum = AtomicInteger()
    val tasks = List(8) {
      async {
        registry.withTarget("file:///same") {
          val now = active.incrementAndGet()
          maximum.updateAndGet { old -> maxOf(old, now) }
          delay(5)
          active.decrementAndGet()
        }
      }
    }
    tasks.forEach { it.await() }
    assertEquals(1, maximum.get())
    assertEquals(0, registry.activeTargetCount())
  }
}