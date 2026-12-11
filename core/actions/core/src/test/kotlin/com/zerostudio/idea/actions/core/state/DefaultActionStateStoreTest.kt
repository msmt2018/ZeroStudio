package com.zerostudio.idea.actions.core.state

import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionRevision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultActionStateStoreTest {
  @Test
  fun isolatesSameActionAcrossIndependentContexts() {
    val store = DefaultActionStateStore()
    val actionId = ActionId("editor.undo")
    val first = ActionStateKey(actionId, ActionContextId("editor.one"))
    val second = ActionStateKey(actionId, ActionContextId("editor.two"))

    store.put(first, ActionState(enabled = true, revision = ActionRevision(1)))
    store.put(second, ActionState(enabled = false, disabledReason = "No undo history"))

    assertTrue(store.get(first)?.enabled == true)
    assertFalse(store.get(second)?.enabled == true)
    assertEquals(2, store.snapshots.value.forContext(first.contextId).size + store.snapshots.value.forContext(second.contextId).size)
  }

  @Test
  fun contextRemovalDoesNotAffectOtherSessions() {
    val store = DefaultActionStateStore()
    val actionId = ActionId("editor.copy")
    val first = ActionStateKey(actionId, ActionContextId("editor.one"))
    val second = ActionStateKey(actionId, ActionContextId("editor.two"))
    store.put(first, ActionState())
    store.put(second, ActionState())

    assertEquals(1, store.removeContext(first.contextId))
    assertNull(store.get(first))
    assertTrue(store.get(second) != null)
  }

  @Test
  fun olderContextRevisionCannotOverwriteNewerEvaluation() {
    val store = DefaultActionStateStore()
    val key = ActionStateKey(ActionId("editor.undo"), ActionContextId("editor.one"))

    store.put(key, ActionState(enabled = true, revision = ActionRevision(12L)))
    store.put(
      key,
      ActionState(enabled = false, disabledReason = "stale result", revision = ActionRevision(11L)),
    )

    assertTrue(store.get(key)?.enabled == true)
    assertEquals(ActionRevision(12L), store.get(key)?.revision)
  }

  @Test
  fun identicalWritesDoNotAdvanceSnapshotVersion() {
    val store = DefaultActionStateStore()
    val key = ActionStateKey(ActionId("editor.undo"), ActionContextId("editor.one"))
    val state = ActionState()
    store.put(key, state)
    val version = store.snapshots.value.version
    store.put(key, state)
    assertEquals(version, store.snapshots.value.version)
  }

  @Test
  fun removalIsIdempotentAndActionRemovalIsGlobalAcrossContexts() {
    val store = DefaultActionStateStore()
    val id = ActionId("editor.redo")
    store.put(ActionStateKey(id, ActionContextId("editor.one")), ActionState())
    store.put(ActionStateKey(id, ActionContextId("editor.two")), ActionState())

    assertEquals(2, store.removeAction(id))
    assertFalse(store.remove(ActionStateKey(id, ActionContextId("editor.one"))))
    assertTrue(store.snapshots.value.states.isEmpty())
  }
}
