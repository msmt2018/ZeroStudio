package com.zerostudio.idea.editor.api.facade

import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.DocumentEditGroup
import com.zerostudio.idea.editor.api.document.DocumentHistory
import com.zerostudio.idea.editor.api.document.DocumentHistoryPolicy
import com.zerostudio.idea.editor.api.document.DocumentHistoryState
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.HistoryOperationResult
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.language.LanguageSession
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.EditorViewportState
import com.zerostudio.idea.editor.api.document.HistoryPosition
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.api.session.EditorSession
import com.zerostudio.idea.editor.api.session.EditorState
import com.zerostudio.idea.editor.api.session.EditorStateListener
import com.zerostudio.idea.editor.api.session.EditorStateSubscription
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ConcurrentModificationException

class DefaultEditorFacadeTest {

  @Test
  fun appendCommitsAgainstSnapshotVersionAndReturnsInsertionLine() = runBlocking {
    val document = FakeDocument("first\nsecond")
    val session = FakeSession(document)
    val facade = DefaultEditorFacade(document, session)

    val insertionLine = facade.append("\nthird")

    assertEquals(1L, insertionLine)
    assertEquals("first\nsecond\nthird", document.text)
    assertEquals(DocumentVersion(1L), document.version)
    assertTrue(document.isDirty)
  }

  @Test
  fun replaceContentUsesOneAtomicDocumentTransaction() = runBlocking {
    val document = FakeDocument("old content")
    val facade = DefaultEditorFacade(document, FakeSession(document))

    facade.replaceContent("new\ncontent")

    assertEquals("new\ncontent", document.text)
    assertEquals(DocumentVersion(1L), document.version)
    assertEquals(1, document.appliedTransactionCount)
  }

  @Test
  fun appendRejectsConcurrentDocumentMutation() = runBlocking {
    val document = FakeDocument("before").apply { forceConflictOnNextApply = true }
    val facade = DefaultEditorFacade(document, FakeSession(document))

    try {
      facade.append("after")
      throw AssertionError("Expected a version conflict")
    } catch (_: ConcurrentModificationException) {
      // The facade must not silently retry a mutation against a different snapshot.
    }

    assertEquals("before", document.text)
    assertEquals(DocumentVersion(1L), document.version)
  }

  @Test
  fun getColumnCountExcludesLfAndCrLfTerminators() = runBlocking {
    val document = FakeDocument("first\r\n\nthird\n")
    val facade = DefaultEditorFacade(document, FakeSession(document))

    assertEquals(5L, facade.getColumnCount(0L))
    assertEquals(0L, facade.getColumnCount(1L))
    assertEquals(5L, facade.getColumnCount(2L))
    assertEquals(0L, facade.getColumnCount(3L))
    assertEquals(-1L, facade.getColumnCount(4L))
    assertEquals(-1L, facade.getColumnCount(-1L))
  }

  @Test
  fun getColumnCountReadsLongLinesAcrossBoundedWindows() = runBlocking {
    val document = FakeDocument("x".repeat(40_000))
    val facade = DefaultEditorFacade(document, FakeSession(document))

    assertEquals(40_000L, facade.getColumnCount(0L))
  }

  @Test
  fun getColumnCountSupportsExplicitCoordinateEncodings() = runBlocking {
    val document = FakeDocument("a😀b")
    val facade = DefaultEditorFacade(document, FakeSession(document))

    assertEquals(6L, facade.getColumnCount(0L, TextCoordinateEncoding.UTF8))
    assertEquals(4L, facade.getColumnCount(0L, TextCoordinateEncoding.UTF16))
    assertEquals(3L, facade.getColumnCount(0L, TextCoordinateEncoding.UTF32))
  }

  @Test
  fun positionValidationUsesEncodingUnitsAndUnicodeScalarBoundaries() = runBlocking {
    val document = FakeDocument("é😀x")
    val facade = DefaultEditorFacade(document, FakeSession(document))

    assertTrue(facade.isValidPosition(TextCoordinate(0L, 0L, TextCoordinateEncoding.UTF8)))
    assertFalse(facade.isValidPosition(TextCoordinate(0L, 1L, TextCoordinateEncoding.UTF8)))
    assertTrue(facade.isValidPosition(TextCoordinate(0L, 2L, TextCoordinateEncoding.UTF8)))
    assertTrue(facade.isValidColumn(0L, 7L, TextCoordinateEncoding.UTF8, allowColumnEqual = true))
    assertFalse(facade.isValidColumn(0L, 7L, TextCoordinateEncoding.UTF8))

    assertTrue(facade.isValidPosition(TextCoordinate(0L, 1L, TextCoordinateEncoding.UTF16)))
    assertFalse(facade.isValidPosition(TextCoordinate(0L, 2L, TextCoordinateEncoding.UTF16)))
    assertTrue(facade.isValidPosition(TextCoordinate(0L, 3L, TextCoordinateEncoding.UTF16)))
    assertTrue(facade.isValidPosition(TextCoordinate(0L, 2L, TextCoordinateEncoding.UTF32)))
  }

  @Test
  fun rangeValidationPropagatesCoroutineCancellationFromSnapshotCoordinateReads() = runBlocking {
    val document = FakeDocument("content")
    val gate = CompletableDeferred<Unit>()
    document.coordinateReadGate = gate
    val facade = DefaultEditorFacade(document, FakeSession(document))
    val operation = async(start = CoroutineStart.UNDISPATCHED) {
      facade.validateRange(TextRange(TextOffset(0L), TextOffset(3L)))
    }

    operation.cancel()
    try {
      operation.await()
      throw AssertionError("Expected coroutine cancellation to propagate")
    } catch (_: CancellationException) {
      // Cancellation is control flow and must not become a successful fallback range.
    }
  }

  @Test
  fun rangeValidationRejectsOffsetsInsideUnicodeScalars() = runBlocking {
    val document = FakeDocument("é😀x")
    val facade = DefaultEditorFacade(document, FakeSession(document))

    assertTrue(
      facade.isValidRange(
        TextRange(TextOffset(0L), TextOffset(2L)),
        encoding = TextCoordinateEncoding.UTF8,
      ),
    )
    assertFalse(
      facade.isValidRange(
        TextRange(TextOffset(0L), TextOffset(1L)),
        encoding = TextCoordinateEncoding.UTF8,
      ),
    )
    assertFalse(
      facade.isValidRange(
        TextRange(TextOffset(0L), TextOffset(7L)),
        encoding = TextCoordinateEncoding.UTF8,
      ),
    )
    assertTrue(
      facade.isValidRange(
        TextRange(TextOffset(0L), TextOffset(7L)),
        allowColumnEqual = true,
        encoding = TextCoordinateEncoding.UTF8,
      ),
    )
  }

  @Test
  fun selectionAroundUsesWordBoundaryContract() = runBlocking {
    val document = FakeDocument("hello world")
    val session = FakeSession(document)
    val facade = DefaultEditorFacade(document, session)

    facade.setSelectionAround(TextCoordinate(0L, 2L, TextCoordinateEncoding.UTF16))

    assertEquals(TextRange(TextOffset(0L), TextOffset(5L)), session.state.cursor.primary.range)
  }

  @Test
  fun primaryCursorFacadeOperationsPreserveSecondaryCursors() = runBlocking {
    val document = FakeDocument("hello world")
    val session = FakeSession(document)
    val primaryId = session.state.cursor.primaryCursorId
    val secondaryId = EditorCursorId("secondary")
    session.updateCursors(
      session.state.cursor.add(
        EditorCursor(secondaryId, TextOffset(6L), TextOffset(6L)),
      ),
    )
    val facade = DefaultEditorFacade(document, session)

    facade.setSelection(TextCoordinate(0L, 1L, TextCoordinateEncoding.UTF16))
    assertEquals(2, session.state.cursor.size)
    assertEquals(TextOffset(6L), session.state.cursor[secondaryId]?.caret)

    facade.setSelectionAround(TextCoordinate(0L, 7L, TextCoordinateEncoding.UTF16))
    assertEquals(2, session.state.cursor.size)
    assertEquals(TextOffset(6L), session.state.cursor[secondaryId]?.caret)

    facade.goToEnd()
    assertEquals(2, session.state.cursor.size)
    assertEquals(TextOffset(11L), session.state.cursor.primary.caret)
    assertEquals(TextOffset(6L), session.state.cursor[secondaryId]?.caret)
    assertEquals(primaryId, session.state.cursor.primaryCursorId)
  }

  @Test
  fun sessionStateAlwaysReflectsLatestStateFlowValue() {
    val session = FakeSession(FakeDocument("content"))
    val viewport = EditorViewportState(firstVisibleVisualLine = 3L, lastVisibleVisualLine = 8L)

    session.updateViewport(viewport)

    assertEquals(viewport, session.state.viewport)
    assertEquals(session.stateFlow.value, session.state)
  }

  @Test
  fun facadeCloseReleasesOwnedSessionAndDocument() {
    val document = FakeDocument("content")
    val session = FakeSession(document)
    val facade = DefaultEditorFacade(document, session, closeUnderlying = true)

    facade.close()
    facade.close()

    assertTrue(document.closed)
    assertTrue(session.closed)
  }

  @Test
  fun facadeRejectsCursorReadsWhenSessionAndDocumentVersionsDiffer() {
    val document = FakeDocument("content")
    val session = FakeSession(document)
    val facade = DefaultEditorFacade(document, session)
    document.advanceVersion()

    try {
      facade.getSelectionRange()
      throw AssertionError("Expected a stale-session version failure")
    } catch (_: ConcurrentModificationException) {
      // A cursor range is meaningful only in the document version published by the session.
    }
  }

  @Test
  fun closeDefersOwnedResourceClosureUntilInFlightSnapshotOperationCompletes() = runBlocking {
    val document = FakeDocument("content")
    val session = FakeSession(document)
    val gate = CompletableDeferred<Unit>()
    document.coordinateReadGate = gate
    val facade = DefaultEditorFacade(document, session, closeUnderlying = true)

    val operation = async(start = CoroutineStart.UNDISPATCHED) {
      facade.setSelection(TextCoordinate(0L, 0L, TextCoordinateEncoding.UTF16))
    }

    facade.close()
    assertFalse(document.closed)
    assertFalse(session.closed)

    gate.complete(Unit)
    operation.await()

    assertTrue(document.closed)
    assertTrue(session.closed)
  }

  @Test
  fun ownedResourceCloseAttemptsBothResourcesAndPreservesSuppressedFailures() {
    val document = FakeDocument("content")
    val session = FakeSession(document)
    val sessionFailure = IllegalStateException("session close failed")
    val documentFailure = IllegalArgumentException("document close failed")
    session.closeFailure = sessionFailure
    document.closeFailure = documentFailure
    val facade = DefaultEditorFacade(document, session, closeUnderlying = true)

    val thrown = try {
      facade.close()
      throw AssertionError("Expected owned-resource close failure")
    } catch (failure: IllegalStateException) {
      failure
    }

    assertTrue(session.closed)
    assertTrue(document.closed)
    assertEquals(sessionFailure, thrown)
    assertEquals(listOf(documentFailure), thrown.suppressed.toList())
  }

  @Test
  fun facadeRejectsNewOperationsImmediatelyAfterClose() {
    val document = FakeDocument("content")
    val facade = DefaultEditorFacade(document, FakeSession(document))
    facade.close()

    try {
      facade.getSelectionRange()
      throw AssertionError("Expected a closed-facade failure")
    } catch (_: IllegalStateException) {
      // close is the admission barrier for all new facade operations.
    }
  }

  private class FakeDocument(initialText: String) : EditorDocument {
    override val id = DocumentId("facade-test-document")
    var text: String = initialText
      private set
    override var version: DocumentVersion = DocumentVersion(0L)
      private set
    override val metadata: DocumentMetadata = DocumentMetadata()
    override val byteLength: Long get() = text.toByteArray(Charsets.UTF_8).size.toLong()
    override val lineCount: Long get() = text.count { it == '\n' }.toLong() + 1L
    override val history: FakeHistory = FakeHistory(this)
    override val isDirty: Boolean get() = history.state.isDirty
    override val canUndo: Boolean get() = history.state.canUndo
    override val canRedo: Boolean get() = history.state.canRedo
    var closed: Boolean = false
      private set
    var forceConflictOnNextApply: Boolean = false
    var coordinateReadGate: CompletableDeferred<Unit>? = null
    var closeFailure: Throwable? = null
    var appliedTransactionCount: Int = 0
      private set

    override fun snapshot(): DocumentSnapshot {
      check(!closed)
      return FakeSnapshot(id, version, text, metadata) { coordinateReadGate?.await() }
    }

    override fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription =
      object : DocumentChangeSubscription {
        override fun close() = Unit
      }

    override suspend fun apply(transaction: EditTransaction): EditApplyResult {
      check(!closed)
      if (forceConflictOnNextApply) {
        forceConflictOnNextApply = false
        advanceVersion()
        return EditApplyResult.VersionConflict(transaction.expectedVersion, version)
      }
      if (transaction.expectedVersion != version) {
        return EditApplyResult.VersionConflict(transaction.expectedVersion, version)
      }
      val oldVersion = version
      val bytes = text.toByteArray(Charsets.UTF_8)
      for (edit in transaction.editsInApplicationOrder) {
        val start = edit.range.start.byteOffset
        val end = edit.range.end.byteOffset
        if (start > bytes.size || end > bytes.size) {
          return EditApplyResult.Rejected("Edit range exceeds document length")
        }
        // Facade tests use ASCII fixtures so byte offsets and String indices are identical.
        val current = text
        text = current.substring(0, start.toInt()) + edit.replacement +
          current.substring(end.toInt())
      }
      advanceVersion()
      appliedTransactionCount++
      val change = EditResult(id, oldVersion, version, transaction.edits.map { it.range })
      return EditApplyResult.Applied(change)
    }

    override suspend fun save(): SaveResult {
      history.markSaved(version)
      return SaveResult.Saved(version)
    }

    override fun close() {
      if (closed) return
      closed = true
      closeFailure?.let { throw it }
    }

    fun advanceVersion() {
      version = DocumentVersion(version.value + 1L)
      history.onDocumentVersionChanged(version)
    }
  }

  private class FakeHistory(private val document: FakeDocument) : DocumentHistory {
    override var policy: DocumentHistoryPolicy = DocumentHistoryPolicy()
      private set
    private var currentPosition = HistoryPosition(0L)
    private var savePoint = currentPosition
    private var undoCount = 0
    override val state: DocumentHistoryState
      get() = DocumentHistoryState(
        documentVersion = document.version,
        currentPosition = currentPosition,
        savePointPosition = savePoint,
        undoStepCount = undoCount,
        redoStepCount = 0,
        retainedPayloadBytes = 0L,
        retainedStorageBytes = 0L,
      )

    override fun updatePolicy(policy: DocumentHistoryPolicy) {
      this.policy = policy
    }

    override fun beginGroup(label: String): DocumentEditGroup =
      error("Edit groups are outside this facade test fixture")

    override suspend fun undo(): HistoryOperationResult =
      HistoryOperationResult.Unavailable(document.version)

    override suspend fun redo(): HistoryOperationResult =
      HistoryOperationResult.Unavailable(document.version)

    override fun markSaved(version: DocumentVersion): Boolean {
      if (version != document.version) return false
      savePoint = currentPosition
      return true
    }

    fun onDocumentVersionChanged(version: DocumentVersion) {
      currentPosition = HistoryPosition(currentPosition.value + 1L)
      undoCount++
    }
  }

  private class FakeSnapshot(
    override val documentId: DocumentId,
    override val version: DocumentVersion,
    private val text: String,
    override val metadata: DocumentMetadata,
    private val beforeCoordinateRead: suspend () -> Unit = {},
  ) : DocumentSnapshot {
    private val bytes = text.toByteArray(Charsets.UTF_8)
    override val byteLength: Long get() = bytes.size.toLong()
    private data class LineBounds(
      val startChar: Int,
      val endChar: Int,
      val startByte: Long,
      val endByte: Long,
    )

    private val lines: List<LineBounds> = buildList {
      var lineStartChar = 0
      var lineStartByte = 0L
      var charIndex = 0
      var byteOffset = 0L
      while (charIndex < text.length) {
        val codePoint = Character.codePointAt(text, charIndex)
        if (codePoint == '\r'.code || codePoint == '\n'.code) {
          add(LineBounds(lineStartChar, charIndex, lineStartByte, byteOffset))
          charIndex += Character.charCount(codePoint)
          byteOffset += utf8Width(codePoint)
          if (codePoint == '\r'.code && charIndex < text.length && text[charIndex] == '\n') {
            charIndex++
            byteOffset++
          }
          lineStartChar = charIndex
          lineStartByte = byteOffset
        } else {
          charIndex += Character.charCount(codePoint)
          byteOffset += utf8Width(codePoint)
        }
      }
      add(LineBounds(lineStartChar, text.length, lineStartByte, byteOffset))
    }

    override val lineCount: Long get() = lines.size.toLong()
    private var closed = false

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      checkOpen()
      require(maxBytes > 0)
      require(range.end.byteOffset <= byteLength)
      val start = range.start.byteOffset.toInt()
      val requestedEnd = range.end.byteOffset.toInt()
      var actualEnd = minOf(requestedEnd, start + maxBytes)
      while (actualEnd > start && actualEnd < bytes.size &&
        (bytes[actualEnd].toInt() and 0xC0) == 0x80
      ) {
        actualEnd--
      }
      val actualRange = TextRange(TextOffset(start.toLong()), TextOffset(actualEnd.toLong()))
      val chunkText = String(bytes, start, actualEnd - start, Charsets.UTF_8)
      return TextChunk(actualRange, chunkText, actualEnd == requestedEnd)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      checkOpen()
      beforeCoordinateRead()
      require(coordinate.line >= 0L && coordinate.line < lines.size)
      val line = lines[coordinate.line.toInt()]
      var charIndex = line.startChar
      var byteOffset = line.startByte
      var column = 0L
      while (charIndex < line.endChar && column < coordinate.column) {
        val codePoint = Character.codePointAt(text, charIndex)
        val width = when (coordinate.encoding) {
          TextCoordinateEncoding.UTF8 -> utf8Width(codePoint)
          TextCoordinateEncoding.UTF16 -> Character.charCount(codePoint).toLong()
          TextCoordinateEncoding.UTF32 -> 1L
        }
        require(column + width <= coordinate.column) { "Column splits a Unicode scalar" }
        column += width
        byteOffset += utf8Width(codePoint)
        charIndex += Character.charCount(codePoint)
      }
      require(column == coordinate.column) { "Column is outside the logical line" }
      return TextOffset(byteOffset)
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      checkOpen()
      beforeCoordinateRead()
      require(offset.byteOffset in 0L..byteLength)
      val lineIndex = lines.indexOfFirst { offset.byteOffset in it.startByte..it.endByte }
      require(lineIndex >= 0) { "Offset is inside a line separator" }
      val line = lines[lineIndex]
      var charIndex = line.startChar
      var byteOffset = line.startByte
      var column = 0L
      while (byteOffset < offset.byteOffset && charIndex < line.endChar) {
        val codePoint = Character.codePointAt(text, charIndex)
        val width = utf8Width(codePoint)
        require(byteOffset + width <= offset.byteOffset) { "Offset splits a UTF-8 scalar" }
        byteOffset += width
        column += when (encoding) {
          TextCoordinateEncoding.UTF8 -> width
          TextCoordinateEncoding.UTF16 -> Character.charCount(codePoint).toLong()
          TextCoordinateEncoding.UTF32 -> 1L
        }
        charIndex += Character.charCount(codePoint)
      }
      require(byteOffset == offset.byteOffset) { "Offset is not a scalar boundary" }
      return TextCoordinate(lineIndex.toLong(), column, encoding)
    }

    private fun utf8Width(codePoint: Int): Long = when {
      codePoint <= 0x7f -> 1L
      codePoint <= 0x7ff -> 2L
      codePoint <= 0xffff -> 3L
      else -> 4L
    }

    override fun close() {
      closed = true
    }

    private fun checkOpen() {
      check(!closed) { "Snapshot is closed" }
    }
  }

  private class FakeSession(override val document: EditorDocument) : EditorSession {
    private val mutableState = MutableStateFlow(
      EditorState(
        documentVersion = document.version,
        cursor = EditorCursorSet.single(),
      ),
    )
    override val stateFlow: StateFlow<EditorState> = mutableState
    override val state: EditorState get() = stateFlow.value
    override val language: LanguageSession? = null
    var closed: Boolean = false
      private set
    var closeFailure: Throwable? = null

    override fun updateConfiguration(configuration: EditorConfiguration) {
      mutableState.value = state.copy(configuration = configuration)
    }

    override fun addStateListener(listener: EditorStateListener): EditorStateSubscription =
      object : EditorStateSubscription {
        override fun close() = Unit
      }

    override suspend fun execute(command: EditorCommand): CommandResult = CommandResult.NotHandled

    override suspend fun attachLanguage(language: LanguageSession?) = Unit

    override fun updateCursors(cursors: EditorCursorSet) {
      mutableState.value = state.copy(cursor = cursors)
    }

    override fun updateViewport(viewport: EditorViewportState) {
      mutableState.value = state.copy(viewport = viewport)
    }

    override fun close() {
      if (closed) return
      closed = true
      closeFailure?.let { throw it }
    }
  }
}
