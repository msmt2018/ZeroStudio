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
import org.junit.Assert.assertTrue
import org.junit.Test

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

  private class TestProvider(
    id: String,
    priority: Int = 0,
    languages: Set<String> = setOf("kotlin"),
    enabled: Boolean = true,
    requiredContext: Set<String> = emptySet(),
  ) : RegisteredPlatformProvider {
    var disposeCount: Int = 0
      private set

    override val descriptor = ProviderDescriptor(
      id = ProviderId(id),
      revision = PlatformRevision("1"),
      priority = priority,
      availability = if (enabled) {
        com.zerostudio.idea.editor.language.core.api.ProviderAvailability.ENABLED
      } else {
        com.zerostudio.idea.editor.language.core.api.ProviderAvailability.DISABLED
      },
      supportedLanguageIds = languages,
      capabilities = setOf(CapabilityId("syntax.structure")),
      requiredContextKeys = requiredContext,
    )

    override fun dispose() {
      disposeCount++
    }
  }
}
