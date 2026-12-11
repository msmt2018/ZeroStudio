package com.zerostudio.idea.actions.core

import com.zerostudio.idea.actions.core.definition.ActionState
import com.zerostudio.idea.actions.core.definition.ActionStateKey
import com.zerostudio.idea.actions.core.identity.ActionContextId
import com.zerostudio.idea.actions.core.identity.ActionId
import com.zerostudio.idea.actions.core.state.InMemoryActionStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionStateStoreTest {
    @Test
    fun statesAreIsolatedByActionAndContext() {
        val store = InMemoryActionStateStore()
        val action = ActionId("editor.selection.selectAll")
        val first = ActionStateKey(action, ActionContextId("editor.first"))
        val second = ActionStateKey(action, ActionContextId("editor.second"))

        assertTrue(store.update(first, ActionState(enabled = true, revision = 1)))
        assertTrue(store.update(second, ActionState(visible = false, enabled = false, revision = 1)))

        assertTrue(store.find(first)!!.enabled)
        assertFalse(store.find(second)!!.enabled)
        assertEquals(2, store.snapshots.value.states.size)
    }

    @Test
    fun staleEvaluationCannotOverwriteNewerState() {
        val store = InMemoryActionStateStore()
        val key = ActionStateKey(ActionId("editor.undo"), ActionContextId("editor.main"))

        assertTrue(store.update(key, ActionState(enabled = true, revision = 8)))
        assertFalse(store.update(key, ActionState(enabled = false, revision = 7)))
        assertTrue(store.find(key)!!.enabled)
    }

    @Test
    fun contextRemovalDoesNotAffectOtherContexts() {
        val store = InMemoryActionStateStore()
        val action = ActionId("editor.redo")
        val first = ActionContextId("editor.first")
        val second = ActionContextId("editor.second")
        store.update(ActionStateKey(action, first), ActionState(revision = 1))
        store.update(ActionStateKey(action, second), ActionState(revision = 1))

        assertEquals(1, store.removeContext(first))
        assertNull(store.find(ActionStateKey(action, first)))
        assertTrue(store.find(ActionStateKey(action, second)) != null)
    }
}
