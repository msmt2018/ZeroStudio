package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionProviderId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionDynamicGroupRegistryTest {
  @Test
  fun registrationPublishesImmutableVersionedSnapshots() {
    val registry = ActionDynamicGroupRegistry()
    val provider = provider("editor.dynamic")
    val initialVersion = registry.snapshot().version

    val registration = registry.register(provider)
    val registered = registry.snapshot()

    assertEquals(initialVersion + 1L, registered.version)
    assertEquals(provider, registered[provider.providerId])
    assertThrows(UnsupportedOperationException::class.java) {
      (registered.providers as MutableMap)[ActionProviderId("other.dynamic")] = provider
    }

    registration.close()
    assertEquals(initialVersion + 2L, registry.snapshot().version)
    assertNull(registry.snapshot()[provider.providerId])
  }

  @Test
  fun staleRegistrationCannotRemoveNewProviderGeneration() {
    val registry = ActionDynamicGroupRegistry()
    val firstProvider = provider("editor.dynamic")
    val first = registry.register(firstProvider)
    first.close()

    val replacement = provider("editor.dynamic")
    val second = registry.register(replacement)
    first.close()

    assertEquals(replacement, registry.snapshot()[replacement.providerId])
    assertNotNull(registry.snapshot()[replacement.providerId])
    second.close()
    assertNull(registry.snapshot()[replacement.providerId])
  }

  @Test
  fun duplicateRegistrationAndWritesAfterCloseAreRejected() {
    val registry = ActionDynamicGroupRegistry()
    val provider = provider("editor.dynamic")
    registry.register(provider)

    assertThrows(IllegalStateException::class.java) { registry.register(provider) }
    registry.close()
    registry.close()

    assertTrue(registry.snapshot().providers.isEmpty())
    assertThrows(IllegalStateException::class.java) { registry.register(provider) }
    assertThrows(IllegalStateException::class.java) { registry.unregister(provider.providerId) }
  }

  private fun provider(id: String) = object : ActionDynamicGroupProvider {
    override val providerId = ActionProviderId(id)
    override suspend fun resolve(
      request: ActionDynamicGroupRequest,
      context: com.zerostudio.idea.actions.core.context.ActionContext,
    ) = ActionDynamicGroupResult(emptyList())
  }
}
