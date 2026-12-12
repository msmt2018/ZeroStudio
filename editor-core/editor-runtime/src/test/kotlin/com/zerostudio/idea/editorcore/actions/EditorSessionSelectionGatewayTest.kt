package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionDocumentSnapshot
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionOperation
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.DocumentHistory
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.language.LanguageSession
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.EditorViewportState
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.api.session.EditorSession
import com.zerostudio.idea.editor.api.session.EditorState
import com.zerostudio.idea.editor.api.session.EditorStateListener
import com.zerostudio.idea.editor.api.session.EditorStateSubscription
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSessionSelectionGatewayTest {

  @Test
  fun inspectUsesCurrentSnapshotAndAllowsSelectionInReadOnlyDocuments() = runBlocking {
    val selected = cursorSet(
      EditorCursor(
        id = EditorCursorId("primary"),
        anchor = TextOffset(2L),
        active = TextOffset(7L),
      ),
    )
    val fixture = fixture(cursor = selected, readOnly = true)

    val state = fixture.gateway.inspect(fixture.context)

    assertTrue(state.editorAvailable)
    assertTrue(state.documentHasContent)
    assertTrue(state.hasSelection)
    assertFalse(state.entireDocumentSelected)
    assertTrue(state.canChangeSelection)
  }


  @Test
  fun inspectFindsSecondarySelectionWhenPrimaryCursorIsCollapsed() = runBlocking {
    val cursors = cursorSet(
      EditorCursor(EditorCursorId("primary"), TextOffset(2L), TextOffset(2L)),
      EditorCursor(EditorCursorId("secondary"), TextOffset(6L), TextOffset(8L)),
    )
    val fixture = fixture(cursor = cursors)

    val state = fixture.gateway.inspect(fixture.context)

    assertTrue(state.editorAvailable)
    assertTrue(state.hasSelection)
  }

  @Test
  fun selectAllCollapsesSecondaryCursorsAndSelectsExactDocumentByteRange() = runBlocking {
    val cursors = cursorSet(
      EditorCursor(EditorCursorId("primary"), TextOffset(2L), TextOffset(4L)),
      EditorCursor(EditorCursorId("secondary"), TextOffset(6L), TextOffset(8L)),
    )
    val fixture = fixture(cursor = cursors)

    val result = fixture.gateway.execute(EditorSelectionOperation.SELECT_ALL, fixture.context)

    assertEquals(ActionResult.Success(), result)
    assertEquals(1, fixture.session.state.cursor.size)
    assertEquals(TextRange(TextOffset(0L), TextOffset(10L)), fixture.session.state.cursor.primary.range)
    assertEquals(EditorCursorId("primary"), fixture.session.state.cursor.primaryCursorId)
  }

  @Test
  fun clearSelectionCollapsesEveryCursorAndPreservesPrimaryIdentity() = runBlocking {
    val cursors = cursorSet(
      EditorCursor(EditorCursorId("primary"), TextOffset(2L), TextOffset(4L)),
      EditorCursor(EditorCursorId("secondary"), TextOffset(6L), TextOffset(8L)),
    )
    val fixture = fixture(cursor = cursors)

    val result = fixture.gateway.execute(EditorSelectionOperation.CLEAR_SELECTION, fixture.context)

    assertEquals(ActionResult.Success(), result)
    assertEquals(EditorCursorId("primary"), fixture.session.state.cursor.primaryCursorId)
    assertTrue(fixture.session.state.cursor.cursors.all { it.isCollapsed })
    assertEquals(TextOffset(4L), fixture.session.state.cursor.primary.caret)
  }

  @Test
  fun staleDocumentOrSelectionSnapshotIsRejectedBeforeMutation() = runBlocking {
    val fixture = fixture()
    val stale = actionContext(
      sessionId = SESSION_ID,
      documentVersion = DOCUMENT_VERSION - 1L,
      cursor = fixture.session.state.cursor.primary,
    )

    val result = fixture.gateway.execute(EditorSelectionOperation.SELECT_ALL, stale)

    assertTrue(result is ActionResult.Failure)
    assertEquals(fixture.initialCursorSet, fixture.session.state.cursor)
  }

  @Test
  fun contextFactoryBindsSelectionToTheCapturedDocumentVersion() = runBlocking {
    val fixture = fixture()
    val context = EditorActionContextFactory().capture(
      sessionId = SESSION_ID,
      contextId = ActionContextId("editor-context"),
      revision = ActionRevision(12L),
      session = fixture.session,
    )

    assertEquals("document", context.document?.documentId)
    assertEquals(DOCUMENT_VERSION, context.document?.version)
    assertEquals(10L, context.document?.byteLength)
    assertEquals(fixture.session.state.cursor.primary.anchor.byteOffset, context.selection?.anchorByteOffset)
    assertEquals(fixture.session.state.cursor.primary.active.byteOffset, context.selection?.activeByteOffset)
  }

  private fun fixture(
    cursor: EditorCursorSet = EditorCursorSet.single(TextOffset(2L)),
    readOnly: Boolean = false,
  ): Fixture {
    val document = FakeDocument(readOnly = readOnly)
    val session = FakeSession(
      document = document,
      initialState = EditorState(
        documentVersion = DocumentVersion(DOCUMENT_VERSION),
        cursor = cursor,
        configuration = EditorConfiguration(readOnly = readOnly),
      ),
    )
    return Fixture(
      document = document,
      session = session,
      gateway = EditorSessionSelectionGateway { id -> if (id == SESSION_ID) session else null },
      context = actionContext(SESSION_ID, DOCUMENT_VERSION, session.state.cursor.primary, readOnly),
      initialCursorSet = cursor,
    )
  }

  private fun actionContext(
    sessionId: String,
    documentVersion: Long,
    cursor: EditorCursor,
    readOnly: Boolean = false,
  ) = ActionContext(
    id = ActionContextId("editor-context"),
    revision = ActionRevision(1L),
    editorSessionId = sessionId,
    document = ActionDocumentSnapshot(
      documentId = "document",
      version = documentVersion,
      byteLength = 10L,
      lineCount = 1L,
      isReadOnly = readOnly,
    ),
    selection = ActionSelectionSnapshot(
      documentId = "document",
      documentVersion = documentVersion,
      anchorByteOffset = cursor.anchor.byteOffset,
      activeByteOffset = cursor.active.byteOffset,
    ),
  )

  private fun cursorSet(vararg cursors: EditorCursor): EditorCursorSet =
    EditorCursorSet(cursors.toList(), EditorCursorId("primary"))

  private data class Fixture(
    val document: FakeDocument,
    val session: FakeSession,
    val gateway: EditorSessionSelectionGateway,
    val context: ActionContext,
    val initialCursorSet: EditorCursorSet,
  )

  private class FakeDocument(
    readOnly: Boolean,
  ) : EditorDocument {
    override val id = DocumentId("document")
    override val version = DocumentVersion(DOCUMENT_VERSION)
    override val metadata = com.zerostudio.idea.editor.api.model.DocumentMetadata(isReadOnly = readOnly)
    override val byteLength = 10L
    override val lineCount = 1L
    override val history: DocumentHistory get() = error("History is not used by this test")
    override val isDirty = false
    override val canUndo = false
    override val canRedo = false

    override fun snapshot(): DocumentSnapshot = FakeSnapshot(
      documentId = id,
      version = version,
      byteLength = byteLength,
      lineCount = lineCount,
      metadata = metadata,
    )

    override fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription =
      object : DocumentChangeSubscription {
        override fun close() = Unit
      }

    override suspend fun apply(transaction: EditTransaction): EditApplyResult =
      EditApplyResult.Rejected("Not used by selection actions")

    override suspend fun save(): SaveResult =
      SaveResult.Failed(UnsupportedOperationException("Not used by selection actions"))

    override fun close() = Unit
  }

  private class FakeSnapshot(
    override val documentId: DocumentId,
    override val version: DocumentVersion,
    override val byteLength: Long,
    override val lineCount: Long,
    override val metadata: com.zerostudio.idea.editor.api.model.DocumentMetadata,
  ) : DocumentSnapshot {
    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk =
      TextChunk(range, "", isComplete = true)

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset = TextOffset(0L)

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate = TextCoordinate(0L, 0L, encoding)

    override fun close() = Unit
  }

  private class FakeSession(
    override val document: EditorDocument,
    initialState: EditorState,
  ) : EditorSession {
    private val mutableState = MutableStateFlow(initialState)
    override val stateFlow: StateFlow<EditorState> = mutableState
    override val state: EditorState get() = mutableState.value
    override val language: LanguageSession? get() = null

    override fun updateConfiguration(configuration: EditorConfiguration) {
      mutableState.value = mutableState.value.copy(configuration = configuration)
    }

    override fun addStateListener(listener: EditorStateListener): EditorStateSubscription =
      object : EditorStateSubscription {
        override fun close() = Unit
      }

    override suspend fun execute(command: EditorCommand): CommandResult =
      throw UnsupportedOperationException("Not used by selection actions")

    override suspend fun attachLanguage(language: LanguageSession?) = Unit

    override fun updateCursors(cursors: EditorCursorSet) {
      mutableState.value = mutableState.value.copy(cursor = cursors)
    }

    override fun updateViewport(viewport: EditorViewportState) {
      mutableState.value = mutableState.value.copy(viewport = viewport)
    }

    override fun close() = Unit
  }

  private companion object {
    const val SESSION_ID = "editor-session"
    const val DOCUMENT_VERSION = 7L
  }
}
