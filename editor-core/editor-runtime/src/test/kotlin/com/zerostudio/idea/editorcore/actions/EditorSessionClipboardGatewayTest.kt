package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardOperation
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.command.AdvancedEditorCommand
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
import com.zerostudio.idea.editor.api.model.DocumentMetadata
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSessionClipboardGatewayTest {
  @Test
  fun copyReadsEveryCoalescedSelectionInDocumentOrderWithinOneSnapshot() = runBlocking {
    val cursors = cursorSet(
      EditorCursor(EditorCursorId("primary"), TextOffset(0L), TextOffset(4L)),
      EditorCursor(EditorCursorId("secondary"), TextOffset(9L), TextOffset(12L)),
    )
    val fixture = fixture(text = "zero one two", cursors = cursors)
    val result = fixture.gateway.execute(EditorTextClipboardOperation.COPY, fixture.context)

    assertEquals(ActionResult.Success(), result)
    assertEquals("zero\ntwo", fixture.clipboard.text)
    assertTrue(fixture.document.lastSnapshot!!.isClosed)
    assertTrue(fixture.session.executedCommands.isEmpty())
  }

  @Test
  fun cutWritesClipboardBeforeSubmittingTransactionalSelectionReplacement() = runBlocking {
    val cursors = cursorSet(
      EditorCursor(EditorCursorId("primary"), TextOffset(0L), TextOffset(4L)),
      EditorCursor(EditorCursorId("secondary"), TextOffset(9L), TextOffset(12L)),
    )
    val fixture = fixture(text = "zero one two", cursors = cursors)
    val result = fixture.gateway.execute(EditorTextClipboardOperation.CUT, fixture.context)

    assertEquals(ActionResult.Success(), result)
    assertEquals("zero\ntwo", fixture.clipboard.text)
    assertEquals(1, fixture.session.executedCommands.size)
    assertEquals("", (fixture.session.executedCommands.single() as AdvancedEditorCommand.ReplaceSelections).text)
  }

  @Test
  fun pasteUsesSessionReplaceSelectionsCommandAndRejectsReadOnlyDocuments() = runBlocking {
    val fixture = fixture(text = "hello", cursors = EditorCursorSet.single(TextOffset(5L)))
    fixture.clipboard.text = "world 😀"

    val result = fixture.gateway.execute(EditorTextClipboardOperation.PASTE, fixture.context)

    assertEquals(ActionResult.Success(), result)
    assertEquals("world 😀", (fixture.session.executedCommands.single() as AdvancedEditorCommand.ReplaceSelections).text)

    val readOnly = fixture(text = "hello", readOnly = true)
    readOnly.clipboard.text = "world"
    val rejected = readOnly.gateway.execute(EditorTextClipboardOperation.PASTE, readOnly.context)
    assertTrue(rejected is ActionResult.Failure)
    assertTrue(readOnly.session.executedCommands.isEmpty())
  }

  @Test
  fun copyRemainsAvailableInReadOnlyDocumentsWhileCutIsDisabled() = runBlocking {
    val fixture = fixture(
      text = "hello",
      cursors = EditorCursorSet.single().select(
        EditorCursorId("primary"),
        TextOffset(0L),
        TextOffset(5L),
      ),
      readOnly = true,
    )

    val snapshot = fixture.gateway.inspect(fixture.context)
    assertTrue(snapshot.canCopy)
    assertFalse(snapshot.canCut)

    assertEquals(ActionResult.Success(),
      fixture.gateway.execute(EditorTextClipboardOperation.COPY, fixture.context))
    assertEquals("hello", fixture.clipboard.text)
    assertTrue(fixture.gateway.execute(EditorTextClipboardOperation.CUT, fixture.context) is ActionResult.Failure)
    assertTrue(fixture.session.executedCommands.isEmpty())
  }

  @Test
  fun cutDoesNotSubmitDeletionWhenClipboardWriteFails() = runBlocking {
    val fixture = fixture(
      text = "hello",
      cursors = EditorCursorSet.single().select(
        EditorCursorId("primary"),
        TextOffset(0L),
        TextOffset(5L),
      ),
    )
    fixture.clipboard.failure = IllegalStateException("clipboard unavailable")

    val result = fixture.gateway.execute(EditorTextClipboardOperation.CUT, fixture.context)

    assertTrue(result is ActionResult.Failure)
    assertTrue(fixture.session.executedCommands.isEmpty())
  }

  @Test
  fun inspectionReflectsSelectionEditabilityAndClipboardCapabilities() = runBlocking {
    val fixture = fixture(
      text = "hello",
      cursors = EditorCursorSet.single(
        TextOffset(0L),
      ).select(
        EditorCursorId("primary"),
        TextOffset(0L),
        TextOffset(5L),
      ),
    )
    fixture.clipboard.text = "paste"

    val snapshot = fixture.gateway.inspect(fixture.context)

    assertTrue(snapshot.editorAvailable)
    assertTrue(snapshot.editable)
    assertTrue(snapshot.canCopy)
    assertTrue(snapshot.canCut)
    assertTrue(snapshot.canPaste)
  }

  @Test
  fun oversizedSelectionIsNotMaterializedOrCopied() = runBlocking {
    val fixture = fixture(
      text = "0123456789",
      cursors = EditorCursorSet.single().select(
        EditorCursorId("primary"),
        TextOffset(0L),
        TextOffset(10L),
      ),
      maxClipboardBytes = 4,
    )

    val snapshot = fixture.gateway.inspect(fixture.context)
    val result = fixture.gateway.execute(EditorTextClipboardOperation.COPY, fixture.context)

    assertFalse(snapshot.canCopy)
    assertTrue(result is ActionResult.Failure)
    assertEquals(null, fixture.clipboard.text)
    assertTrue(fixture.document.lastSnapshot!!.isClosed)
  }

  @Test
  fun staleSecondaryCursorContextIsRejectedBeforeClipboardOrDocumentMutation() = runBlocking {
    val fixture = fixture(text = "hello", cursors = EditorCursorSet.single().select(
      EditorCursorId("primary"),
      TextOffset(0L),
      TextOffset(5L),
    ))
    fixture.session.updateCursors(
      fixture.session.state.cursor.add(
        EditorCursor(EditorCursorId("secondary"), TextOffset(1L), TextOffset(2L)),
      ),
    )

    val result = fixture.gateway.execute(EditorTextClipboardOperation.CUT, fixture.context)

    assertTrue(result is ActionResult.Failure)
    assertEquals(null, fixture.clipboard.text)
    assertTrue(fixture.session.executedCommands.isEmpty())
  }

  @Test
  fun malformedClipboardUtf16AndOversizedPasteAreRejected() = runBlocking {
    val fixture = fixture(text = "text", cursors = EditorCursorSet.single(TextOffset(2L)), maxClipboardBytes = 4)
    fixture.clipboard.text = "12345"
    assertTrue(fixture.gateway.execute(EditorTextClipboardOperation.PASTE, fixture.context) is ActionResult.Failure)

    val malformed = fixture(text = "text", cursors = EditorCursorSet.single(TextOffset(2L)))
    malformed.clipboard.text = "\uD800"
    assertTrue(malformed.gateway.execute(EditorTextClipboardOperation.PASTE, malformed.context) is ActionResult.Failure)
  }

  @Test
  fun clipboardCancellationPropagatesWithoutBecomingAnActionFailure() = runBlocking {
    val fixture = fixture(text = "hello", cursors = EditorCursorSet.single(TextOffset(5L)))
    fixture.clipboard.failure = CancellationException("cancelled")

    try {
      fixture.gateway.execute(EditorTextClipboardOperation.PASTE, fixture.context)
      throw AssertionError("Expected cancellation to propagate")
    } catch (cancelled: CancellationException) {
      assertEquals("cancelled", cancelled.message)
    }
  }

  private fun fixture(
    text: String,
    cursors: EditorCursorSet = EditorCursorSet.single(TextOffset(0L)),
    readOnly: Boolean = false,
    maxClipboardBytes: Int = EditorSessionClipboardGateway.DEFAULT_MAX_CLIPBOARD_BYTES,
  ): Fixture {
    val document = FakeDocument(text, readOnly)
    val session = FakeSession(
      document,
      EditorState(
        documentVersion = DOCUMENT_VERSION,
        cursor = cursors,
        configuration = EditorConfiguration(readOnly = readOnly),
      ),
    )
    val clipboard = FakeClipboard()
    val gateway = EditorSessionClipboardGateway(
      resolveSession = { id -> if (id == SESSION_ID) session else null },
      isCurrentContext = { it.editorSessionId == SESSION_ID },
      clipboard = clipboard,
      maxClipboardBytes = maxClipboardBytes,
    )
    val context = EditorActionContextFactory().capture(
      sessionId = SESSION_ID,
      contextId = com.zerostudio.idea.actions.core.model.ActionContextId("clipboard-context"),
      revision = com.zerostudio.idea.actions.core.model.ActionRevision(1L),
      session = session,
    )
    return Fixture(document, session, clipboard, gateway, context)
  }

  private fun cursorSet(vararg cursors: EditorCursor): EditorCursorSet =
    EditorCursorSet(cursors.toList(), EditorCursorId("primary"))

  private data class Fixture(
    val document: FakeDocument,
    val session: FakeSession,
    val clipboard: FakeClipboard,
    val gateway: EditorSessionClipboardGateway,
    val context: ActionContext,
  )

  private class FakeClipboard : EditorClipboardPort {
    var text: String? = null
    var failure: Throwable? = null

    override suspend fun readPlainText(maxBytes: Int): String? {
      failure?.let { throw it }
      return text?.takeIf { EditorSessionClipboardGateway.utf8ByteLength(it)?.let { bytes -> bytes <= maxBytes.toLong() } == true }
    }

    override suspend fun writePlainText(text: String) {
      failure?.let { throw it }
      this.text = text
    }
  }

  private class FakeDocument(
    var text: String,
    readOnly: Boolean,
  ) : EditorDocument {
    override val id = DocumentId("clipboard-document")
    override val version = DOCUMENT_VERSION
    override val metadata = DocumentMetadata(isReadOnly = readOnly)
    override val byteLength: Long get() = text.toByteArray(Charsets.UTF_8).size.toLong()
    override val lineCount: Long get() = text.count { it == '\n' }.toLong() + 1L
    override val history: DocumentHistory get() = error("History is not used by clipboard gateway tests")
    override val isDirty: Boolean get() = false
    override val canUndo: Boolean get() = false
    override val canRedo: Boolean get() = false
    var lastSnapshot: FakeSnapshot? = null
      private set

    override fun snapshot(): DocumentSnapshot = FakeSnapshot(
      documentId = id,
      version = version,
      text = text,
      metadata = metadata,
    ).also { lastSnapshot = it }

    override fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription =
      object : DocumentChangeSubscription { override fun close() = Unit }

    override suspend fun apply(transaction: EditTransaction): EditApplyResult =
      EditApplyResult.Rejected("Direct document mutation is not used by this gateway")

    override suspend fun save(): SaveResult =
      SaveResult.Failed(UnsupportedOperationException("Save is not used by this test"))

    override fun close() = Unit
  }

  private class FakeSnapshot(
    override val documentId: DocumentId,
    override val version: DocumentVersion,
    private val text: String,
    override val metadata: DocumentMetadata,
  ) : DocumentSnapshot {
    private val bytes = text.toByteArray(Charsets.UTF_8)
    override val byteLength: Long get() = bytes.size.toLong()
    override val lineCount: Long get() = text.count { it == '\n' }.toLong() + 1L
    var isClosed = false
      private set

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      check(!isClosed)
      require(maxBytes > 0)
      val start = range.start.byteOffset.toInt()
      val requestedEnd = range.end.byteOffset.toInt()
      require(start in 0..bytes.size && requestedEnd in start..bytes.size)
      var end = minOf(requestedEnd, start + maxBytes)
      while (end > start && end < bytes.size && (bytes[end].toInt() and 0xc0) == 0x80) end--
      val value = bytes.copyOfRange(start, end).toString(Charsets.UTF_8)
      return TextChunk(
        range = TextRange(TextOffset(start.toLong()), TextOffset(end.toLong())),
        text = value,
        isComplete = end == requestedEnd,
      )
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset =
      throw UnsupportedOperationException("Coordinate lookup is not used by clipboard gateway tests")

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate =
      throw UnsupportedOperationException("Coordinate lookup is not used by clipboard gateway tests")

    override fun close() {
      isClosed = true
    }
  }

  private class FakeSession(
    override val document: EditorDocument,
    initialState: EditorState,
  ) : EditorSession {
    private val mutableState = MutableStateFlow(initialState)
    override val stateFlow: StateFlow<EditorState> = mutableState
    override val state: EditorState get() = mutableState.value
    override val language: LanguageSession? get() = null
    val executedCommands = ArrayList<EditorCommand>()
    var commandResult: CommandResult = CommandResult.Applied

    override fun updateConfiguration(configuration: EditorConfiguration) {
      mutableState.value = mutableState.value.copy(configuration = configuration)
    }

    override fun addStateListener(listener: EditorStateListener): EditorStateSubscription =
      object : EditorStateSubscription { override fun close() = Unit }

    override suspend fun execute(command: EditorCommand): CommandResult {
      executedCommands += command
      return commandResult
    }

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
    val DOCUMENT_VERSION = DocumentVersion(7L)
    const val SESSION_ID = "clipboard-session"
  }
}
