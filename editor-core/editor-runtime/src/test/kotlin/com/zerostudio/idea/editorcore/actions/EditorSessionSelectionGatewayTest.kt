package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionDocumentSnapshot
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.feature.editor.EditorHistoryOperation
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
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
      cursors = fixture.session.state.cursor,
    )

    val result = fixture.gateway.execute(EditorSelectionOperation.SELECT_ALL, stale)

    assertTrue(result is ActionResult.Failure)
    assertEquals(fixture.initialCursorSet, fixture.session.state.cursor)
  }

  @Test
  fun historyGatewayDelegatesUndoAndRedoToDocumentHistory() = runBlocking {
    val fixture = fixture()
    fixture.document.undoAvailable = true
    fixture.document.redoAvailable = true
    val gateway = EditorSessionHistoryGateway(
      resolveSession = { id -> if (id == SESSION_ID) fixture.session else null },
      isCurrentContext = { true },
    )

    val capabilities = gateway.inspect(fixture.context)
    assertTrue(capabilities.editorAvailable)
    assertTrue(capabilities.canUndo)
    assertTrue(capabilities.canRedo)

    assertEquals(ActionResult.Success(), gateway.execute(EditorHistoryOperation.UNDO, fixture.context))
    assertEquals(ActionResult.Success(), gateway.execute(EditorHistoryOperation.REDO, fixture.context))
    assertEquals(1, fixture.document.undoCalls)
    assertEquals(1, fixture.document.redoCalls)
  }

  @Test
  fun historyGatewayRejectsUnavailableHistoryAndStaleContexts() = runBlocking {
    val fixture = fixture()
    val gateway = EditorSessionHistoryGateway(
      resolveSession = { id -> if (id == SESSION_ID) fixture.session else null },
      isCurrentContext = { true },
    )

    assertTrue(gateway.execute(EditorHistoryOperation.UNDO, fixture.context) is ActionResult.Failure)
    val stale = actionContext(
      sessionId = SESSION_ID,
      documentVersion = DOCUMENT_VERSION - 1L,
      cursors = fixture.session.state.cursor,
    )
    assertTrue(gateway.execute(EditorHistoryOperation.REDO, stale) is ActionResult.Failure)
    assertEquals(0, fixture.document.undoCalls)
    assertEquals(0, fixture.document.redoCalls)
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


  @Test
  fun editorActionRuntimeRegistersSelectionProviderAndPublishesSessionContext() = runBlocking {
    val fixture = fixture()
    val runtime = EditorActionRuntime(
      dispatchers = ActionExecutionDispatchers(main = Dispatchers.Unconfined),
      clipboard = TestClipboardPort(),
      taskDispatcher = Dispatchers.Unconfined,
    )
    try {
      val handle = runtime.attachSession(SESSION_ID, fixture.session)
      assertTrue(runtime.ownsSession(handle))
      val otherRuntime = EditorActionRuntime(
        dispatchers = ActionExecutionDispatchers(main = Dispatchers.Unconfined),
        clipboard = TestClipboardPort(),
        taskDispatcher = Dispatchers.Unconfined,
      )
      assertFalse(otherRuntime.ownsSession(handle))
      otherRuntime.close()
      val context = withTimeout(2_000L) {
        (handle.contextState.first { it is EditorActionContextState.Ready }
          as EditorActionContextState.Ready).context
      }

      assertEquals(7, runtime.actions.actionSnapshots.value.actions.size)
      checkNotNull(runtime.actions.actionSnapshots.value[ActionId("ide.editor.history.undo")]) {
        "Undo action was not registered"
      }
      checkNotNull(runtime.actions.actionSnapshots.value[ActionId("ide.editor.history.redo")]) {
        "Redo action was not registered"
      }
      checkNotNull(runtime.actions.actionSnapshots.value[ActionId("ide.editor.code.text.copy")]) {
        "Copy action was not registered"
      }
      assertEquals(SESSION_ID, context.editorSessionId)
      assertEquals("document", context.document?.documentId)

      val selectAll = runtime.actions.actionSnapshots.value[
        ActionId("ide.editor.selection.select-all")
      ] ?: error("Select All action was not registered")
      assertTrue(selectAll.handler.evaluate(context).visible)

      fixture.session.updateCursors(
        fixture.session.state.cursor.add(
          EditorCursor(
            id = EditorCursorId("secondary-runtime"),
            anchor = TextOffset(6L),
            active = TextOffset(8L),
          ),
        ),
      )
      val refreshedContext = withTimeout(2_000L) {
        (handle.contextState.first {
          it is EditorActionContextState.Ready &&
            it.context.revision.value > context.revision.value
        } as EditorActionContextState.Ready).context
      }
      // A secondary-cursor-only change invalidates the old context even though the primary
      // selection endpoints and document version remain unchanged.
      assertFalse(selectAll.handler.evaluate(context).visible)
      assertTrue(selectAll.handler.evaluate(refreshedContext).visible)

      handle.close()
      assertFalse(runtime.ownsSession(handle))
      assertEquals(EditorActionContextState.Detached, handle.contextState.value)
      fixture.session.updateConfiguration(EditorConfiguration(fontSizeSp = 16f))
      assertEquals(EditorActionContextState.Detached, handle.contextState.value)
      assertTrue(handle.owner.isClosed)
      assertFalse(selectAll.handler.evaluate(context).visible)
    } finally {
      runtime.close()
    }
  }

  @Test
  fun editorActionRuntimeRejectsDuplicateSessionIdsAndClosesAttachedOwners() = runBlocking {
    val first = fixture()
    val second = fixture()
    val runtime = EditorActionRuntime(
      dispatchers = ActionExecutionDispatchers(main = Dispatchers.Unconfined),
      clipboard = TestClipboardPort(),
      taskDispatcher = Dispatchers.Unconfined,
    )
    val handle = runtime.attachSession(SESSION_ID, first.session)
    try {
      val duplicateRejected = runCatching {
        runtime.attachSession(SESSION_ID, second.session)
      }.isFailure
      assertTrue(duplicateRejected)
    } finally {
      runtime.close()
    }

    assertTrue(handle.isClosed)
    assertEquals(EditorActionContextState.Detached, handle.contextState.value)
    assertFalse(runtime.ownsSession(handle))
    assertTrue(handle.owner.isClosed)
    assertTrue(runtime.isClosed)
  }


  @Test
  fun gatewayRejectsSecondaryCursorOnlyChangesBeforeContextCollectorPublishes() = runBlocking {
    val fixture = fixture()
    val context = EditorActionContextFactory().capture(
      sessionId = SESSION_ID,
      contextId = ActionContextId("fingerprint-context"),
      revision = ActionRevision(4L),
      session = fixture.session,
    )
    fixture.session.updateCursors(
      fixture.session.state.cursor.add(
        EditorCursor(
          id = EditorCursorId("secondary-fingerprint"),
          anchor = TextOffset(5L),
          active = TextOffset(9L),
        ),
      ),
    )

    val result = fixture.gateway.execute(EditorSelectionOperation.SELECT_ALL, context)

    assertTrue(result is ActionResult.Failure)
    assertEquals(EditorCursorSet.single(TextOffset(2L)), fixture.session.state.cursor)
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
      context = actionContext(SESSION_ID, DOCUMENT_VERSION, cursor, readOnly),
      initialCursorSet = cursor,
    )
  }

  private fun actionContext(
    sessionId: String,
    documentVersion: Long,
    cursors: EditorCursorSet,
    readOnly: Boolean = false,
  ): ActionContext {
    val contextState = EditorState(
      documentVersion = DocumentVersion(documentVersion),
      cursor = cursors,
      configuration = EditorConfiguration(readOnly = readOnly),
    )
    return ActionContext(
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
      anchorByteOffset = cursors.primary.anchor.byteOffset,
      activeByteOffset = cursors.primary.active.byteOffset,
    ),
    attributes = mapOf(
      EditorActionContextFactory.STATE_FINGERPRINT_ATTRIBUTE to
        ActionValue.Text(EditorActionContextFactory.stateFingerprint(contextState)),
    ),
  )
  }

  private fun cursorSet(vararg cursors: EditorCursor): EditorCursorSet =
    EditorCursorSet(cursors.toList(), EditorCursorId("primary"))

  private data class Fixture(
    val document: FakeDocument,
    val session: FakeSession,
    val gateway: EditorSessionSelectionGateway,
    val context: ActionContext,
    val initialCursorSet: EditorCursorSet,
  )

  private class TestClipboardPort : EditorClipboardPort {
    private var value: String? = null

    override suspend fun readPlainText(maxBytes: Int): String? = value

    override suspend fun writePlainText(text: String) {
      value = text
    }
  }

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
    var undoAvailable = false
    var redoAvailable = false
    var undoCalls = 0
    var redoCalls = 0
    override val canUndo: Boolean get() = undoAvailable
    override val canRedo: Boolean get() = redoAvailable

    override suspend fun undo(): com.zerostudio.idea.editor.api.document.HistoryOperationResult {
      undoCalls++
      if (!undoAvailable) return com.zerostudio.idea.editor.api.document.HistoryOperationResult.Unavailable(version)
      undoAvailable = false
      return com.zerostudio.idea.editor.api.document.HistoryOperationResult.Applied(version)
    }

    override suspend fun redo(): com.zerostudio.idea.editor.api.document.HistoryOperationResult {
      redoCalls++
      if (!redoAvailable) return com.zerostudio.idea.editor.api.document.HistoryOperationResult.Unavailable(version)
      redoAvailable = false
      return com.zerostudio.idea.editor.api.document.HistoryOperationResult.Applied(version)
    }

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
