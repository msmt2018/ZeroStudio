package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentRevisionStateTest {
  private val documentId = DocumentId("revision-test")

  private fun initial() = DocumentRevisionState.initial(
    documentId = documentId,
    version = DocumentVersion(0L),
    generation = 1L,
    isReadOnly = false,
    initiallySaved = true,
  )

  @Test
  fun commitMakesDocumentDirtyUntilSavedVersionCatchesUp() {
    val edited = initial().withCommittedVersion(DocumentVersion(1L))
    assertTrue(edited.isDirty)
    assertTrue(edited.accepts(documentId, DocumentVersion(1L), 1L))
    assertFalse(edited.accepts(documentId, DocumentVersion(0L), 1L))
    assertFalse(edited.accepts(documentId, DocumentVersion(1L), 2L))

    val newer = edited.withCommittedVersion(DocumentVersion(2L))
    val savedOlder = newer.withSavedVersion(DocumentVersion(1L))
    assertTrue(savedOlder.isDirty)
    assertEquals(DocumentVersion(1L), savedOlder.savedVersion)

    val savedCurrent = savedOlder.withSavedVersion(DocumentVersion(2L))
    assertFalse(savedCurrent.isDirty)
    assertEquals(DocumentVersion(2L), savedCurrent.savedVersion)
  }

  @Test
  fun rejectsNonMonotonicCommitAndSaveRollback() {
    val state = initial().withCommittedVersion(DocumentVersion(2L))
      .withSavedVersion(DocumentVersion(2L))

    assertThrows(IllegalArgumentException::class.java) {
      state.withCommittedVersion(DocumentVersion(2L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      state.withSavedVersion(DocumentVersion(1L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      state.withSavedVersion(DocumentVersion(3L))
    }
  }

  @Test
  fun externalRevisionMustAdvanceMonotonically() {
    val first = initial().withExternalRevision(4L)
    assertEquals(4L, first.externalRevision)

    assertThrows(IllegalArgumentException::class.java) {
      first.withExternalRevision(4L)
    }
    assertThrows(IllegalArgumentException::class.java) {
      first.withExternalRevision(3L)
    }
    assertEquals(5L, first.withExternalRevision(5L).externalRevision)
  }
}