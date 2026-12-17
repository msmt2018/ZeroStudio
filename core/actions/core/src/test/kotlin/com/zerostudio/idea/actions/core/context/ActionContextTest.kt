package com.zerostudio.idea.actions.core.context

import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionContextTest {
  @Test
  fun selectionRetainsCanonicalLongByteOffsetsAndDirection() {
    val start = Int.MAX_VALUE.toLong() + 128L
    val context = context(
      document = document(byteLength = start + 64L),
      selection = ActionSelectionSnapshot(
        documentId = "document-1",
        documentVersion = 12L,
        anchorByteOffset = start + 64L,
        activeByteOffset = start,
      ),
    )

    val selection = requireNotNull(context.selection)
    assertEquals(start, selection.startByteOffset)
    assertEquals(start + 64L, selection.endByteOffset)
    assertEquals(64L, selection.selectedByteLength)
    assertTrue(selection.isReversed)
    assertFalse(selection.isEmpty)
  }

  @Test
  fun collapsedSelectionIsRepresentedWithoutSelectedTextPayload() {
    val context = context(
      document = document(byteLength = 32L),
      selection = ActionSelectionSnapshot(
        documentId = "document-1",
        documentVersion = 12L,
        anchorByteOffset = 16L,
        activeByteOffset = 16L,
      ),
    )

    assertTrue(requireNotNull(context.selection).isEmpty)
    assertEquals(0L, context.selection?.selectedByteLength)
  }

  @Test(expected = IllegalArgumentException::class)
  fun selectionRequiresDocumentSnapshot() {
    context(
      document = null,
      selection = ActionSelectionSnapshot("document-1", 12L, 0L, 0L),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun selectionMustMatchDocumentVersion() {
    context(
      document = document(version = 12L, byteLength = 32L),
      selection = ActionSelectionSnapshot("document-1", 11L, 0L, 1L),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun selectionMustMatchDocumentIdentity() {
    context(
      document = document(byteLength = 32L),
      selection = ActionSelectionSnapshot("other-document", 12L, 0L, 1L),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun selectionMustNotExceedDocumentByteLength() {
    context(
      document = document(byteLength = 32L),
      selection = ActionSelectionSnapshot("document-1", 12L, 8L, 33L),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun documentSnapshotRejectsZeroLogicalLines() {
    ActionDocumentSnapshot(
      documentId = "document-1",
      version = 1L,
      byteLength = 0L,
      lineCount = 0L,
      isReadOnly = false,
    )
  }

  @Test
  fun contextDefensivelyCopiesAttributesAndTextLists() {
    val sourceValues = mutableListOf("editor", "selection")
    val sourceAttributes = linkedMapOf<String, ActionValue>(
      "scopes" to ActionValue.TextList.copyOf(sourceValues),
    )
    val context = context(attributes = sourceAttributes)

    sourceValues += "mutated"
    sourceAttributes["scopes"] = ActionValue.Text("replaced")

    val scopes = context.attribute("scopes") as ActionValue.TextList
    assertEquals(listOf("editor", "selection"), scopes.values)
  }

  @Test
  fun semanticSlotsAreTypedImmutableAndBoundToTheDocument() {
    val slots = ActionSemanticContext.of(
      ActionSemanticSlot.SelectionRange(
        documentId = "document-1",
        documentVersion = 12L,
        startByteOffset = 4L,
        endByteOffset = 16L,
        startLine = 2L,
        endLine = 3L,
      ),
      ActionSemanticSlot.DiagnosticError(
        code = "KOTLIN_UNRESOLVED_REFERENCE",
        message = "Unresolved reference",
        severity = ActionSemanticSlot.DiagnosticError.Severity.ERROR,
        startByteOffset = 4L,
        endByteOffset = 16L,
      ),
      ActionSemanticSlot.AstNodeType("kotlin", "call_expression"),
      ActionSemanticSlot.GitDiffHunk(
        baseRevision = "base",
        targetRevision = "head",
        oldStartLine = 10L,
        oldLineCount = 2L,
        newStartLine = 10L,
        newLineCount = 3L,
        changeType = ActionSemanticSlot.GitDiffHunk.ChangeType.MODIFIED,
        filePath = "src/Main.kt",
      ),
    )
    val context = context(
      document = document(byteLength = 32L),
      semantic = slots,
    )

    assertEquals(4, context.semantic.slots.size)
    assertEquals(
      "call_expression",
      context.semantic.slot<ActionSemanticSlot.AstNodeType>(ActionSemanticSlotKey.AST_NODE_TYPE)?.nodeType,
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun semanticSelectionRangeMustMatchDocumentVersion() {
    context(
      document = document(version = 12L, byteLength = 32L),
      semantic = ActionSemanticContext.of(
        ActionSemanticSlot.SelectionRange("document-1", 11L, 0L, 1L),
      ),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun semanticDiagnosticRangeMustFitDocument() {
    context(
      document = document(byteLength = 32L),
      semantic = ActionSemanticContext.of(
        ActionSemanticSlot.DiagnosticError(
          code = "E",
          message = "Error",
          severity = ActionSemanticSlot.DiagnosticError.Severity.ERROR,
          startByteOffset = 4L,
          endByteOffset = 33L,
        ),
      ),
    )
  }


  private fun context(
    document: ActionDocumentSnapshot? = null,
    selection: ActionSelectionSnapshot? = null,
    attributes: Map<String, ActionValue> = emptyMap(),
    semantic: ActionSemanticContext = ActionSemanticContext.Empty,
  ) = ActionContext(
    id = ActionContextId("editor-session-1"),
    revision = ActionRevision(12L),
    editorSessionId = "editor-session-1",
    document = document,
    selection = selection,
    attributes = attributes,
    semantic = semantic,
  )

  private fun document(
    version: Long = 12L,
    byteLength: Long = 128L,
  ) = ActionDocumentSnapshot(
    documentId = "document-1",
    version = version,
    byteLength = byteLength,
    lineCount = 1L,
    isReadOnly = false,
  )
}
