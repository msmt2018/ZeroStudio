package com.zerostudio.idea.editor.language.core.impl

import com.zerostudio.idea.editor.language.core.api.CapabilityDescriptor
import com.zerostudio.idea.editor.language.core.api.CapabilityId
import com.zerostudio.idea.editor.language.core.api.PlatformDisposable
import com.zerostudio.idea.editor.language.core.api.PlatformRevision
import com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy
import com.zerostudio.idea.editor.language.core.api.ProviderId
import com.zerostudio.idea.editor.language.core.api.ProviderScope
import com.zerostudio.idea.editor.language.core.api.ProviderDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DefaultPlatformProviderRegistryTest {
  private val capability = CapabilityDescriptor(
    id = CapabilityId("syntax.structure"),
    compositionPolicy = ProviderCompositionPolicy.MERGE,
  )

  @Test
  fun selectsCompatibleProvidersByPriorityThenStableId() {
    val registry = DefaultPlatformProviderRegistry()
    val low = TestProvider("provider.low", priority = 1)
    val highB = TestProvider("provider.high.b", priority = 10)
    val highA = TestProvider("provider.high.a", priority = 10)
    registry.register(low)
    registry.register(highB)
    registry.register(highA)

    val selected = registry.select(
      ProviderSelectionRequest(
        languageId = "kotlin",
        capability = capability,
        scope = ProviderScope.DOCUMENT,
      ),
    )

    assertEquals(
      listOf("provider.high.a", "provider.high.b", "provider.low"),
      selected.map { it.provider.descriptor.id.value },
    )
    assertTrue(selected.all { it.registryGeneration == registry.generation })
    registry.dispose()
  }

  @Test
  fun filtersLanguageCapabilityAvailabilityAndContext() {
    val registry = DefaultPlatformProviderRegistry()
    registry.register(TestProvider("provider.java", languages = setOf("java")))
    registry.register(TestProvider("provider.disabled", enabled = false))
    registry.register(TestProvider("provider.context", requiredContext = setOf("project")))
    registry.register(TestProvider("provider.valid"))

    val selected = registry.select(
      ProviderSelectionRequest(
        languageId = "kotlin",
        capability = capability,
        scope = ProviderScope.DOCUMENT,
      ),
    )

    assertEquals(listOf("provider.valid"), selected.map { it.provider.descriptor.id.value })
    registry.dispose()
  }

  @Test
  fun authoritativePolicyReturnsOnlyHighestRankedProvider() {
    val registry = DefaultPlatformProviderRegistry()
    registry.register(TestProvider("provider.first", priority = 1))
    registry.register(TestProvider("provider.second", priority = 5))
    val request = ProviderSelectionRequest(
      languageId = "kotlin",
      capability = CapabilityDescriptor(
        id = capability.id,
        compositionPolicy = ProviderCompositionPolicy.AUTHORITATIVE_SINGLE,
      ),
      scope = ProviderScope.DOCUMENT,
    )

    val selected = registry.select(request)

    assertEquals(1, selected.size)
    assertEquals("provider.second", selected.single().provider.descriptor.id.value)
    registry.dispose()
  }

  @Test
  fun unregisterDisposesProviderAndIncrementsGeneration() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.test")
    assertTrue(registry.register(provider))
    val before = registry.generation

    assertTrue(registry.unregister(provider.descriptor.id))

    assertEquals(before + 1L, registry.generation)
    assertEquals(1, provider.disposeCount)
    assertNull(registry.find(provider.descriptor.id))
    registry.dispose()
  }

  @Test
  fun activeLeaseDefersDisposalAfterUnregister() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.leased")
    assertTrue(registry.register(provider))
    val lease = registry.acquire(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.DOCUMENT),
    ).single()

    assertTrue(registry.unregister(provider.descriptor.id))
    assertEquals(0, provider.disposeCount)
    assertTrue(registry.find(provider.descriptor.id) == null)

    lease.close()
    lease.close()

    assertEquals(1, provider.disposeCount)
    assertTrue(lease.isClosed)
    registry.dispose()
  }

  @Test
  fun registryDisposalDefersLeasedProvidersUntilLeaseRelease() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.registry-dispose")
    registry.register(provider)
    val lease = registry.acquire(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.DOCUMENT),
    ).single()

    registry.dispose()

    assertEquals(0, provider.disposeCount)
    lease.close()
    assertEquals(1, provider.disposeCount)
  }

  @Test
  fun duplicateRegistrationOfSameInstanceDoesNotDisposeRegisteredProvider() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.duplicate")
    assertTrue(registry.register(provider))

    assertFalse(registry.register(provider))

    assertEquals(0, provider.disposeCount)
    registry.dispose()
    assertEquals(1, provider.disposeCount)
  }

  @Test
  fun requiredCapabilitiesAreCheckedDuringSelection() {
    val registry = DefaultPlatformProviderRegistry()
    val required = CapabilityId("syntax.tokens")
    val insufficient = TestProvider("provider.insufficient")
    val capable = TestProvider(
      "provider.capable",
      capabilities = setOf(capability.id, required),
    )
    registry.register(insufficient)
    registry.register(capable)

    val request = ProviderSelectionRequest(
      languageId = "kotlin",
      capability = CapabilityDescriptor(
        id = capability.id,
        compositionPolicy = ProviderCompositionPolicy.MERGE,
        requiredCapabilities = setOf(required),
      ),
      scope = ProviderScope.DOCUMENT,
    )

    assertEquals(listOf("provider.capable"), registry.select(request).map {
      it.provider.descriptor.id.value
    })
    registry.dispose()
  }

  @Test
  fun retiredProviderInstanceCannotBeRegisteredAgainWhileLeaseExists() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.retired")
    assertTrue(registry.register(provider))
    val lease = registry.acquire(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.DOCUMENT),
    ).single()

    assertTrue(registry.unregister(provider.descriptor.id))
    assertFalse(registry.register(provider))
    assertEquals(0, provider.disposeCount)

    lease.close()
    assertEquals(1, provider.disposeCount)
    assertFalse(registry.register(provider))
    assertEquals(1, provider.disposeCount)
    registry.dispose()
  }

  @Test
  fun registeringDifferentInstanceWithExistingIdDisposesOnlyRejectedInstance() {
    val registry = DefaultPlatformProviderRegistry()
    val registered = TestProvider("provider.same-id")
    val rejected = TestProvider("provider.same-id")

    assertTrue(registry.register(registered))
    assertFalse(registry.register(rejected))

    assertEquals(0, registered.disposeCount)
    assertEquals(1, rejected.disposeCount)
    assertSame(registered, registry.find(registered.descriptor.id))
    registry.dispose()
    assertEquals(1, registered.disposeCount)
  }

  @Test
  fun globalProviderCanServeDocumentButDocumentProviderCannotServeProject() {
    val registry = DefaultPlatformProviderRegistry()
    val global = TestProvider("provider.global", scope = ProviderScope.GLOBAL)
    val document = TestProvider("provider.document", scope = ProviderScope.DOCUMENT)
    registry.register(global)
    registry.register(document)

    val documentSelection = registry.select(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.DOCUMENT),
    )
    val projectSelection = registry.select(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.PROJECT),
    )

    assertEquals(2, documentSelection.size)
    assertEquals(listOf("provider.global"), projectSelection.map { it.provider.descriptor.id.value })
    registry.dispose()
  }

  @Test
  fun resourceScopeDoesNotDisposeSameIdentityTwiceWhenRegisteredTwice() {
    val scope = DefaultPlatformResourceScope()
    var disposeCount = 0
    val resource = PlatformDisposable { disposeCount++ }

    assertTrue(scope.register(resource))
    assertFalse(scope.register(resource))
    scope.dispose()

    assertEquals(1, disposeCount)
  }

  @Test
  fun resourceScopeContinuesAfterSelfSuppressionCandidate() {
    val scope = DefaultPlatformResourceScope()
    val sharedFailure = IllegalStateException("shared")
    var attempts = 0
    scope.register(PlatformDisposable {
      attempts++
      throw sharedFailure
    })
    scope.register(PlatformDisposable {
      attempts++
      throw sharedFailure
    })

    val failure = org.junit.Assert.assertThrows(IllegalStateException::class.java) {
      scope.dispose()
    }

    assertEquals(2, attempts)
    assertSame(sharedFailure, failure.cause)
    assertEquals(0, sharedFailure.suppressed.size)
  }

  @Test
  fun resourceScopeDoesNotDisposePreviouslyOwnedResourceAgainAfterScopeDisposal() {
    val scope = DefaultPlatformResourceScope()
    var disposeCount = 0
    val resource = PlatformDisposable { disposeCount++ }

    assertTrue(scope.register(resource))
    scope.dispose()
    assertEquals(1, disposeCount)

    assertFalse(scope.register(resource))
    assertEquals(1, disposeCount)
  }

  @Test
  fun resourceScopeDisposesNewResourcesRegisteredAfterDisposalExactlyOnce() {
    val scope = DefaultPlatformResourceScope()
    scope.dispose()
    var disposeCount = 0
    val resource = PlatformDisposable { disposeCount++ }

    assertFalse(scope.register(resource))
    assertFalse(scope.register(resource))
    assertEquals(1, disposeCount)
  }

  @Test
  fun resourceScopeDisposesInReverseOrderExactlyOnce() {
    val scope = DefaultPlatformResourceScope()
    val disposed = mutableListOf<Int>()
    val first = PlatformDisposable { disposed += 1 }
    val second = PlatformDisposable { disposed += 2 }
    scope.register(first)
    scope.register(second)

    scope.dispose()
    scope.dispose()

    assertEquals(listOf(2, 1), disposed)
    assertTrue(scope.isDisposed)
    assertFalse(scope.detach(first))
  }

  @Test
  fun unregisterRacingWithLeaseCloseDisposesProviderExactlyOnce() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.unregister-race")
    assertTrue(registry.register(provider))
    val lease = registry.acquire(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.DOCUMENT),
    ).single()
    val start = CountDownLatch(1)
    val executor = Executors.newFixedThreadPool(2)

    try {
      val unregister = executor.submit<Boolean> {
        start.await()
        registry.unregister(provider.descriptor.id)
      }
      val release = executor.submit<Unit> {
        start.await()
        lease.close()
      }
      start.countDown()

      assertTrue(unregister.get(5, TimeUnit.SECONDS))
      release.get(5, TimeUnit.SECONDS)
      assertEquals(1, provider.disposeCount)
      assertTrue(lease.isClosed)
    } finally {
      executor.shutdownNow()
    }
  }

  @Test
  fun registryDisposeRacingWithLeaseCloseDisposesProviderExactlyOnce() {
    val registry = DefaultPlatformProviderRegistry()
    val provider = TestProvider("provider.dispose-race")
    assertTrue(registry.register(provider))
    val lease = registry.acquire(
      ProviderSelectionRequest("kotlin", capability, ProviderScope.DOCUMENT),
    ).single()
    val start = CountDownLatch(1)
    val executor = Executors.newFixedThreadPool(2)

    try {
      val dispose = executor.submit<Unit> {
        start.await()
        registry.dispose()
      }
      val release = executor.submit<Unit> {
        start.await()
        lease.close()
      }
      start.countDown()

      dispose.get(5, TimeUnit.SECONDS)
      release.get(5, TimeUnit.SECONDS)
      assertEquals(1, provider.disposeCount)
      assertTrue(lease.isClosed)
    } finally {
      executor.shutdownNow()
    }
  }

  @Test
  fun concurrentResourceScopeDisposeRunsEachDisposerExactlyOnce() {
    val scope = DefaultPlatformResourceScope()
    val disposeCount = java.util.concurrent.atomic.AtomicInteger()
    repeat(32) {
      assertTrue(scope.register(PlatformDisposable { disposeCount.incrementAndGet() }))
    }
    val start = CountDownLatch(1)
    val executor = Executors.newFixedThreadPool(8)

    try {
      val disposals = List(8) {
        executor.submit<Unit> {
          start.await()
          scope.dispose()
        }
      }
      start.countDown()
      disposals.forEach { it.get(5, TimeUnit.SECONDS) }
      assertEquals(32, disposeCount.get())
      assertTrue(scope.isDisposed)
    } finally {
      executor.shutdownNow()
    }
  }

  private class TestProvider(
    id: String,
    priority: Int = 0,
    languages: Set<String> = setOf("kotlin"),
    enabled: Boolean = true,
    requiredContext: Set<String> = emptySet(),
    scope: ProviderScope = ProviderScope.DOCUMENT,
    capabilities: Set<CapabilityId> = setOf(CapabilityId("syntax.structure")),
  ) : RegisteredPlatformProvider {
    var disposeCount: Int = 0
      private set

    override val descriptor = ProviderDescriptor(
      id = ProviderId(id),
      revision = PlatformRevision("1"),
      priority = priority,
      scope = scope,
      availability = if (enabled) {
        com.zerostudio.idea.editor.language.core.api.ProviderAvailability.ENABLED
      } else {
        com.zerostudio.idea.editor.language.core.api.ProviderAvailability.DISABLED
      },
      supportedLanguageIds = languages,
      capabilities = capabilities,
      requiredContextKeys = requiredContext,
    )

    override fun dispose() {
      disposeCount++
    }
  }
}
