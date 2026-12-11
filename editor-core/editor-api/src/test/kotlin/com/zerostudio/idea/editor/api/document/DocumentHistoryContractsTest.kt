package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentHistoryContractsTest {
  @Test
  fun historyPolicyRejectsUnboundedOrInvalidConfiguration() {
    assertThrows(IllegalArgumentException::class.java) {
      DocumentHistoryPolicy(maxSteps = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      DocumentHistoryPolicy(maxRetainedStorageBytes = -1)
    }
  }

  @Test
  fun historyDepthIsNotArtificiallyCappedByDefault() {
    assertEquals(Int.MAX_VALUE, DocumentHistoryPolicy().maxSteps)
  }

  @Test
  fun historyStateTracksSavePointByHistoryPosition() {
    val saved = HistoryPosition(4)
    val state = DocumentHistoryState(
      documentVersion = DocumentVersion(12),
      currentPosition = saved,
      savePointPosition = saved,
      undoStepCount = 3,
      redoStepCount = 0,
      retainedPayloadBytes = 1024,
      retainedStorageBytes = 4096,
    )

    assertTrue(state.canUndo)
    assertFalse(state.canRedo)
    assertTrue(state.isAtSavePoint)
    assertFalse(state.isDirty)
  }

  @Test
  fun historyStateIsDirtyWhenSavePointWasPrunedOrCursorMoved() {
    val state = DocumentHistoryState(
      documentVersion = DocumentVersion(13),
      currentPosition = HistoryPosition(5),
      savePointPosition = null,
      undoStepCount = 1,
      redoStepCount = 2,
      retainedPayloadBytes = 0,
      retainedStorageBytes = 0,
    )

    assertFalse(state.isAtSavePoint)
    assertTrue(state.isDirty)
  }

  @Test
  fun undoingToSavedHistoryIdentityRestoresCleanStateDespiteNewerVersion() {
    val savedPosition = HistoryPosition(40)
    val afterEdit = DocumentHistoryState(
      documentVersion = DocumentVersion(19),
      currentPosition = HistoryPosition(41),
      savePointPosition = savedPosition,
      undoStepCount = 2,
      redoStepCount = 0,
      retainedPayloadBytes = 12,
      retainedStorageBytes = 64,
    )
    val afterUndo = afterEdit.copy(
      documentVersion = DocumentVersion(20),
      currentPosition = savedPosition,
      undoStepCount = 1,
      redoStepCount = 1,
    )

    assertTrue(afterEdit.isDirty)
    assertFalse(afterUndo.isDirty)
    assertTrue(afterUndo.documentVersion.value > afterEdit.documentVersion.value)
  }

  @Test
  fun redoAwayFromSavedHistoryIdentityMakesDocumentDirtyAgain() {
    val savedPosition = HistoryPosition(40)
    val saved = DocumentHistoryState(
      documentVersion = DocumentVersion(20),
      currentPosition = savedPosition,
      savePointPosition = savedPosition,
      undoStepCount = 1,
      redoStepCount = 1,
      retainedPayloadBytes = 0,
      retainedStorageBytes = 64,
    )
    val redone = saved.copy(
      documentVersion = DocumentVersion(21),
      currentPosition = HistoryPosition(41),
      undoStepCount = 2,
      redoStepCount = 0,
    )

    assertFalse(saved.isDirty)
    assertTrue(redone.isDirty)
  }

  @Test
  fun replacingRedoBranchMustUseANewHistoryIdentity() {
    val savedPosition = HistoryPosition(40)
    val branched = DocumentHistoryState(
      documentVersion = DocumentVersion(22),
      currentPosition = HistoryPosition(42),
      savePointPosition = savedPosition,
      undoStepCount = 2,
      redoStepCount = 0,
      retainedPayloadBytes = 32,
      retainedStorageBytes = 128,
    )

    assertTrue(branched.isDirty)
    assertFalse(branched.currentPosition == savedPosition)
  }

  @Test
  fun fragmentValidatesGlobalUtf8ByteLength() {
    val text = "A😀é"
    val bytes = text.toByteArray(Charsets.UTF_8).size.toLong()
    val fragment = DocumentFragment(
      documentId = DocumentId("doc"),
      version = DocumentVersion(2),
      pageIndex = 0,
      range = TextRange(TextOffset(0), TextOffset(bytes)),
      text = text,
    )

    assertEquals(bytes, fragment.range.length)
    assertThrows(IllegalArgumentException::class.java) {
      fragment.copy(range = TextRange(TextOffset(0), TextOffset(bytes - 1)))
    }
  }

  @Test
  fun completeFragmentWindowMustBeContiguousAndCoverRequest() {
    val documentId = DocumentId("doc")
    val version = DocumentVersion(7)
    val first = DocumentFragment(
      documentId,
      version,
      0,
      TextRange(TextOffset(0), TextOffset(2)),
      "ab",
    )
    val second = DocumentFragment(
      documentId,
      version,
      1,
      TextRange(TextOffset(2), TextOffset(4)),
      "cd",
    )

    val window = DocumentFragmentWindow(
      documentId,
      version,
      TextRange(TextOffset(0), TextOffset(4)),
      listOf(first, second),
      isComplete = true,
    )
    assertEquals(2, window.fragments.size)

    assertThrows(IllegalArgumentException::class.java) {
      DocumentFragmentWindow(
        documentId,
        version,
        TextRange(TextOffset(0), TextOffset(5)),
        listOf(first, second),
        isComplete = true,
      )
    }
  }

  @Test
  fun incompleteFragmentWindowCannotContainGaps() {
    val documentId = DocumentId("doc")
    val version = DocumentVersion(1)
    val fragment = DocumentFragment(
      documentId,
      version,
      0,
      TextRange(TextOffset(0), TextOffset(2)),
      "ab",
    )

    assertThrows(IllegalArgumentException::class.java) {
      DocumentFragmentWindow(
        documentId,
        version,
        TextRange(TextOffset(0), TextOffset(5)),
        listOf(
          fragment,
          DocumentFragment(
            documentId,
            version,
            1,
            TextRange(TextOffset(3), TextOffset(5)),
            "de",
          ),
        ),
        isComplete = false,
      )
    }
  }
}
