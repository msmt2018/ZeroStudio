package com.zerostudio.idea.editorcore.actions

import androidx.compose.ui.geometry.Rect
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionDocumentSnapshot
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSelectionAnchorSnapshotTest {
  @Test
  fun anchorMatchesOnlyItsExactContextAndDirectionalSelection() {
    val context = context(revision = 7L, anchor = 18L, active = 42L)
    val anchor = anchor(context)

    assertTrue(anchor.matches(context))
    assertFalse(anchor.matches(context(revision = 8L, anchor = 18L, active = 42L)))
    assertFalse(anchor.matches(context(revision = 7L, anchor = 18L, active = 43L)))
    assertFalse(anchor.matches(context(revision = 7L, anchor = 42L, active = 18L)))
    assertFalse(anchor.matches(context(revision = 7L, anchor = 18L, active = 42L, version = 6L)))
  }

  @Test
  fun collapsedSelectionNeverDisplaysFloatingToolbar() {
    val context = context(revision = 3L, anchor = 24L, active = 24L)
    assertFalse(anchor(context).matches(context))
  }

  @Test
  fun anchorPublisherRejectsAnOlderContextRevision() {
    val state = EditorSelectionAnchorState()
    val newer = context(revision = 9L, anchor = 18L, active = 42L)
    val older = context(revision = 8L, anchor = 18L, active = 42L)

    state.publish(newer, Rect(20f, 30f, 120f, 54f))
    state.publish(older, Rect(5f, 6f, 80f, 24f))

    assertEquals(ActionRevision(9L), state.snapshots.value?.contextRevision)
    assertEquals(Rect(20f, 30f, 120f, 54f), state.snapshots.value?.boundsInRoot)
  }

  @Test
  fun publishingCollapsedSelectionClearsTheCurrentAnchor() {
    val state = EditorSelectionAnchorState()
    state.publish(
      context(revision = 10L, anchor = 18L, active = 42L),
      Rect(20f, 30f, 120f, 54f),
    )
    state.publish(
      context(revision = 11L, anchor = 42L, active = 42L),
      Rect(20f, 30f, 120f, 54f),
    )

    assertNull(state.snapshots.value)
  }

  private fun anchor(context: ActionContext) = EditorSelectionAnchorSnapshot(
    editorSessionId = requireNotNull(context.editorSessionId),
    contextId = context.id,
    contextRevision = context.revision,
    documentId = requireNotNull(context.document).documentId,
    documentVersion = requireNotNull(context.document).version,
    anchorByteOffset = requireNotNull(context.selection).anchorByteOffset,
    activeByteOffset = requireNotNull(context.selection).activeByteOffset,
    boundsInRoot = Rect(10f, 20f, 110f, 44f),
  )

  private fun context(
    revision: Long,
    anchor: Long,
    active: Long,
    version: Long = 5L,
  ) = ActionContext(
    id = ActionContextId("editor-session-context"),
    revision = ActionRevision(revision),
    editorSessionId = "editor-session",
    document = ActionDocumentSnapshot(
      documentId = "document",
      version = version,
      byteLength = 256L,
      lineCount = 8L,
      isReadOnly = false,
    ),
    selection = ActionSelectionSnapshot(
      documentId = "document",
      documentVersion = version,
      anchorByteOffset = anchor,
      activeByteOffset = active,
    ),
  )
}
