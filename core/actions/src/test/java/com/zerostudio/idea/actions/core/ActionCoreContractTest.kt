package com.zerostudio.idea.actions.core

import com.zerostudio.idea.actions.core.context.ActionContextSnapshot
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.definition.ActionDefinition
import com.zerostudio.idea.actions.core.definition.ActionExecutionRequest
import com.zerostudio.idea.actions.core.definition.ActionHandler
import com.zerostudio.idea.actions.core.definition.ActionResult
import com.zerostudio.idea.actions.core.definition.ActionText
import com.zerostudio.idea.actions.core.identity.ActionContextId
import com.zerostudio.idea.actions.core.identity.ActionId
import com.zerostudio.idea.actions.core.identity.ActionProviderId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.registry.DuplicateActionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionCoreContractTest {
    private val provider = ActionProviderId("editor.selection")

    private fun definition(id: String) = ActionDefinition(
        id = ActionId(id),
        providerId = provider,
        title = ActionText("action.$id", id)
    )

    private val handler = object : ActionHandler {
        override suspend fun execute(request: ActionExecutionRequest): ActionResult =
            ActionResult.Success()
    }

    @Test
    fun identifiersRejectInvalidValuesAndRemainStringBased() {
        assertEquals("editor.selectAll", ActionId("editor.selectAll").value)
        assertThrows(IllegalArgumentException::class.java) { ActionId(" ") }
        assertThrows(IllegalArgumentException::class.java) { ActionProviderId("bad/id") }
    }

    @Test
    fun contextDefensivelyCopiesAttributeMap() {
        val source = linkedMapOf("selection.length" to ActionValue.Integer(3))
        val context = ActionContextSnapshot(applicationId = "zerostudio", contextId = ActionContextId("editor.main"), attributes = source)
        source["selection.length"] = ActionValue.Integer(99)
        assertEquals(ActionValue.Integer(3), context["selection.length"])
        assertThrows(UnsupportedOperationException::class.java) {
            (context.attributes as MutableMap)["new"] = ActionValue.Flag(true)
        }
    }

    @Test
    fun registryRejectsDuplicateIdsAndPublishesImmutableSnapshots() {
        val registry = DefaultActionRegistry()
        registry.register(definition("editor.selectAll"), handler)
        val snapshot = registry.snapshot()

        assertThrows(DuplicateActionException::class.java) {
            registry.register(definition("editor.selectAll"), handler)
        }
        assertNotSame(snapshot, registry.snapshot())
        assertEquals(1, snapshot.actions.size)
        assertThrows(UnsupportedOperationException::class.java) {
            (snapshot.actions as MutableMap).clear()
        }
    }

    @Test
    fun staleRegistrationCannotRemoveAnExplicitReplacement() {
        val registry = DefaultActionRegistry()
        val oldRegistration = registry.register(definition("editor.selectAll"), handler)
        registry.replace(definition("editor.selectAll"), handler)

        oldRegistration.close()

        assertTrue(registry.find(ActionId("editor.selectAll")) != null)
        assertTrue(oldRegistration.isClosed)
    }

    @Test
    fun providerRemovalIsScopedAndAtomic() {
        val registry = DefaultActionRegistry()
        val otherProvider = ActionProviderId("project.files")
        registry.register(definition("editor.selectAll"), handler)
        registry.register(
            ActionDefinition(
                id = ActionId("project.refresh"),
                providerId = otherProvider,
                title = ActionText("project.refresh", "Refresh")
            ),
            handler
        )

        assertEquals(1, registry.unregisterProvider(provider))
        assertNull(registry.find(ActionId("editor.selectAll")))
        assertTrue(registry.find(ActionId("project.refresh")) != null)
    }
}
