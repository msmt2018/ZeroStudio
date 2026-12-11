package com.zerostudio.idea.actions.core.navigation

import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionProviderId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationRegistryTest {
  @Test
  fun registrationIsAtomicAndPublishesOneVersion() {
    val registry = DestinationRegistry()
    val first = destination("editor.home")
    val second = destination("editor.settings")
    val initialVersion = registry.snapshot().version

    registry.registerAll(listOf(first, second))

    assertEquals(initialVersion + 1L, registry.snapshot().version)
    assertEquals(2, registry.snapshot().definitions.size)
  }

  @Test
  fun duplicateInBatchDoesNotPartiallyMutateRegistry() {
    val registry = DestinationRegistry()
    registry.register(destination("editor.home"))
    val before = registry.snapshot()

    assertThrows(IllegalStateException::class.java) {
      registry.registerAll(listOf(destination("editor.settings"), destination("editor.home")))
    }

    assertEquals(before.version, registry.snapshot().version)
    assertEquals(before.definitions.keys, registry.snapshot().definitions.keys)
  }

  @Test
  fun staleRegistrationCannotRemoveReplacement() {
    val registry = DestinationRegistry()
    val first = registry.register(destination("editor.home", factory = "first"))
    first.close()
    val replacement = destination("editor.home", factory = "replacement")
    val second = registry.register(replacement)
    first.close()

    assertEquals("replacement", registry.find(DestinationId("editor.home"))?.factoryKey)
    assertFalse(second.isClosed)
    second.close()
    assertNull(registry.find(DestinationId("editor.home")))
  }

  @Test
  fun destinationArgumentsValidateRequiredTypesAndDefaults() {
    val definition = DestinationDefinition(
      id = DestinationId("editor.openFile"),
      providerId = ActionProviderId("editor.navigation"),
      kind = DestinationKind.COMPOSE_SCREEN,
      factoryKey = "editor.openFile",
      argumentSchema = listOf(
        DestinationArgumentSpec("uri", DestinationArgumentType.TEXT, required = true),
        DestinationArgumentSpec(
          "readOnly",
          DestinationArgumentType.FLAG,
          defaultValue = ActionValue.Flag(false),
        ),
      ),
    )

    assertTrue(definition.validateArguments(DestinationArguments.Empty)!!.contains("uri"))
    val arguments = definition.withDefaults(
      DestinationArguments(mapOf("uri" to ActionValue.Text("file:///workspace/Main.kt")))
    )
    assertEquals(ActionValue.Flag(false), arguments["readOnly"])
    assertNull(definition.validateArguments(arguments))
    assertTrue(
      definition.validateArguments(
        DestinationArguments(mapOf("uri" to ActionValue.Integer(7L)))
      )!!.contains("must be TEXT")
    )
  }

  @Test
  fun registryCloseRejectsFurtherMutation() {
    val registry = DestinationRegistry()
    registry.register(destination("editor.home"))
    registry.close()
    registry.close()

    assertTrue(registry.snapshot().definitions.isEmpty())
    assertThrows(IllegalStateException::class.java) {
      registry.register(destination("editor.settings"))
    }
  }

  private fun destination(
    id: String,
    factory: String = id,
  ) = DestinationDefinition(
    id = DestinationId(id),
    providerId = ActionProviderId("editor.navigation"),
    kind = DestinationKind.COMPOSE_SCREEN,
    factoryKey = factory,
  )
}
