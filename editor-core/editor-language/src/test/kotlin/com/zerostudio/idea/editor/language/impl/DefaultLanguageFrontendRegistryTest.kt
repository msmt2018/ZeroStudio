package com.zerostudio.idea.editor.language.impl

import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageFrontend
import com.zerostudio.idea.editor.language.api.LanguageFrontendCapabilities
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.api.ParserRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DefaultLanguageFrontendRegistryTest {
  @Test
  fun selectsByLanguageCapabilitiesPriorityAndStableId() {
    val registry = DefaultLanguageFrontendRegistry()
    val low = TestFrontend("frontend.low", priority = 1)
    val highB = TestFrontend("frontend.high.b", priority = 10)
    val highA = TestFrontend("frontend.high.a", priority = 10)
    val lexicalOnly = TestFrontend(
      "frontend.lexical",
      frontendCapabilities = LanguageFrontendCapabilities(lexicalTokens = true),
    )
    registry.register(LanguageFrontendRegistration(low.frontend, low.priority))
    registry.register(LanguageFrontendRegistration(highB.frontend, highB.priority))
    registry.register(LanguageFrontendRegistration(highA.frontend, highA.priority))
    registry.register(LanguageFrontendRegistration(lexicalOnly.frontend, lexicalOnly.priority))

    val selected = registry.select(LanguageFrontendSelectionRequest("kotlin"))

    assertEquals(
      listOf("frontend.high.a", "frontend.high.b", "frontend.low"),
      selected.map { it.frontend.id.value },
    )
    registry.close()
  }

  @Test
  fun filtersUnsupportedLanguageAndCapabilities() {
    val registry = DefaultLanguageFrontendRegistry()
    val java = TestFrontend("frontend.java", supportedLanguageIds = setOf("java"))
    val limited = TestFrontend(
      "frontend.limited",
      frontendCapabilities = LanguageFrontendCapabilities(syntaxStructure = false),
    )
    val valid = TestFrontend("frontend.valid")
    listOf(java, limited, valid).forEach {
      registry.register(LanguageFrontendRegistration(it.frontend, it.priority))
    }

    val selected = registry.select(
      LanguageFrontendSelectionRequest(languageId = "kotlin", syntaxStructure = true),
    )

    assertEquals(listOf("frontend.valid"), selected.map { it.frontend.id.value })
    registry.close()
  }

  @Test
  fun unregisterDefersCloseUntilFinalLeaseRelease() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.leased")
    registry.register(LanguageFrontendRegistration(frontend.frontend))
    val lease = registry.acquire(LanguageFrontendSelectionRequest("kotlin")).single()

    assertTrue(registry.unregister(frontend.frontend.id))
    assertEquals(0, frontend.closeCount)
    assertNull(registry.select(LanguageFrontendSelectionRequest("kotlin")).firstOrNull())

    lease.close()
    lease.close()

    assertEquals(1, frontend.closeCount)
    assertTrue(lease.isClosed)
    registry.close()
  }

  @Test
  fun registryCloseRetainsFrontendWhileSessionLeaseExists() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.close")
    registry.register(LanguageFrontendRegistration(frontend.frontend))
    val lease = registry.acquire(LanguageFrontendSelectionRequest("kotlin")).single()

    registry.close()

    assertEquals(0, frontend.closeCount)
    lease.close()
    assertEquals(1, frontend.closeCount)
  }

  @Test
  fun unregisterRacingWithLeaseCloseClosesFrontendExactlyOnce() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.unregister-race")
    assertTrue(registry.register(LanguageFrontendRegistration(frontend.frontend)))
    val lease = registry.acquire(LanguageFrontendSelectionRequest("kotlin")).single()
    val start = CountDownLatch(1)
    val executor = Executors.newFixedThreadPool(2)

    try {
      val unregister = executor.submit<Boolean> {
        check(start.await(5, TimeUnit.SECONDS))
        registry.unregister(frontend.frontend.id)
      }
      val release = executor.submit {
        check(start.await(5, TimeUnit.SECONDS))
        lease.close()
      }

      start.countDown()
      assertTrue(unregister.get(5, TimeUnit.SECONDS))
      release.get(5, TimeUnit.SECONDS)

      assertTrue(lease.isClosed)
      assertEquals(1, frontend.closeCount)
    } finally {
      executor.shutdownNow()
      assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
      registry.close()
    }
  }

  @Test
  fun registryCloseRacingWithLeaseCloseClosesFrontendExactlyOnce() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.registry-close-race")
    assertTrue(registry.register(LanguageFrontendRegistration(frontend.frontend)))
    val lease = registry.acquire(LanguageFrontendSelectionRequest("kotlin")).single()
    val start = CountDownLatch(1)
    val executor = Executors.newFixedThreadPool(2)

    try {
      val closeRegistry = executor.submit {
        check(start.await(5, TimeUnit.SECONDS))
        registry.close()
      }
      val release = executor.submit {
        check(start.await(5, TimeUnit.SECONDS))
        lease.close()
      }

      start.countDown()
      closeRegistry.get(5, TimeUnit.SECONDS)
      release.get(5, TimeUnit.SECONDS)

      assertTrue(lease.isClosed)
      assertEquals(1, frontend.closeCount)
    } finally {
      executor.shutdownNow()
      assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
      registry.close()
    }
  }

  @Test
  fun duplicateRegistrationOfSameFrontendDoesNotCloseActiveInstance() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.duplicate")
    assertTrue(registry.register(LanguageFrontendRegistration(frontend.frontend)))
    assertFalse(registry.register(LanguageFrontendRegistration(frontend.frontend)))

    assertEquals(0, frontend.closeCount)
    registry.close()
    assertEquals(1, frontend.closeCount)
  }

  @Test
  fun retiredFrontendInstanceCannotBeRegisteredAgain() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.retired")
    assertTrue(registry.register(LanguageFrontendRegistration(frontend.frontend)))
    val lease = registry.acquire(LanguageFrontendSelectionRequest("kotlin")).single()

    assertTrue(registry.unregister(frontend.frontend.id))
    assertFalse(registry.register(LanguageFrontendRegistration(frontend.frontend)))
    assertEquals(0, frontend.closeCount)

    lease.close()
    assertEquals(1, frontend.closeCount)
    registry.close()
  }

  @Test
  fun registeringDifferentFrontendWithExistingIdClosesOnlyRejectedInstance() {
    val registry = DefaultLanguageFrontendRegistry()
    val registered = TestFrontend("frontend.same-id")
    val rejected = TestFrontend("frontend.same-id")

    assertTrue(registry.register(LanguageFrontendRegistration(registered.frontend)))
    assertFalse(registry.register(LanguageFrontendRegistration(rejected.frontend)))

    assertEquals(0, registered.closeCount)
    assertEquals(1, rejected.closeCount)
    assertTrue(
      registry.select(LanguageFrontendSelectionRequest("kotlin"))
        .single().frontend === registered.frontend,
    )
    registry.close()
    assertEquals(1, registered.closeCount)
  }

  @Test
  fun retiredFrontendCannotBeRegisteredAgainAfterClose() {
    val registry = DefaultLanguageFrontendRegistry()
    val frontend = TestFrontend("frontend.retired-after-close")
    assertTrue(registry.register(LanguageFrontendRegistration(frontend.frontend)))

    assertTrue(registry.unregister(frontend.frontend.id))
    assertEquals(1, frontend.closeCount)
    assertFalse(registry.register(LanguageFrontendRegistration(frontend.frontend)))
    assertEquals(1, frontend.closeCount)
    registry.close()
  }

  private class TestFrontend(
    frontendId: String,
    val priority: Int = 0,
    supportedLanguageIds: Set<String> = setOf("kotlin"),
    frontendCapabilities: LanguageFrontendCapabilities = LanguageFrontendCapabilities(
      syntaxStructure = true,
      lexicalTokens = true,
      incrementalUpdates = true,
      declarations = true,
      references = true,
      semanticResolution = true,
      documentation = true,
    ),
  ) {
    private val closeCounter = AtomicInteger(0)

    val closeCount: Int
      get() = closeCounter.get()

    val frontend = object : LanguageFrontend {
      override val id = FrontendId(frontendId)
      override val revision = "1"
      override val supportedLanguages = supportedLanguageIds.toSet()
      override val capabilities = frontendCapabilities

      override suspend fun open(
        file: LanguageFile,
        request: ParserRequest,
      ): LanguageStructureSnapshot {
        throw UnsupportedOperationException("Not used by registry selection tests")
      }

      override fun close() {
        closeCounter.incrementAndGet()
      }
    }
  }
}
