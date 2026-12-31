package com.zerostudio.idea.editorcore.runtime

import com.zerostudio.idea.editor.api.command.AdvancedEditorCommand
import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.features.KeyModifier
import com.zerostudio.idea.editor.api.input.EditorInputEvent
import com.zerostudio.idea.editor.api.input.EditorInputResult
import com.zerostudio.idea.editor.api.input.KeyStroke
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultEditorSessionTest {
  @Test
  fun engineCreatesVersionSyncedSessionWithAccurateCapabilities() = runBlocking {
    val engine = DefaultEditorEngine()
    val document = newDocument("hello")
    val session = engine.createSession(document)
    try {
      assertTrue(engine.capabilitySnapshot.isProductionReady(
        com.zerostudio.idea.editor.api.engine.EngineFeature.DOCUMENT_TRANSACTIONS,
      ))
      assertFalse(engine.capabilitySnapshot.supports(
        com.zerostudio.idea.editor.api.engine.EngineFeature.MINIMAP,
      ))

      assertEquals(CommandResult.Applied, session.execute(EditorCommand.InsertText("hi ")))
      assertEquals("hi hello", readAll(document))
      assertEquals(document.version, session.state.documentVersion)
      assertEquals(TextOffset(3L), session.state.cursor.primary.caret)

      assertEquals(CommandResult.Applied, session.execute(EditorCommand.Undo))
      assertEquals("hello", readAll(document))
      assertEquals(document.version, session.state.documentVersion)
    } finally {
      engine.close()
      document.close()
    }
  }

  @Test
  fun multiCursorEditAndUnicodeDeleteNeverSplitScalars() = runBlocking {
    val document = newDocument("A😀B")
    val session = DefaultEditorSession(document)
    try {
      val cursors = EditorCursorSet(
        listOf(
          EditorCursor(EditorCursorId("primary"), TextOffset(5L), TextOffset(5L)),
          EditorCursor(EditorCursorId("second"), TextOffset(0L), TextOffset(0L)),
        ),
        EditorCursorId("primary"),
      )
      session.updateCursors(cursors)
      assertEquals(CommandResult.Applied, session.execute(EditorCommand.InsertText("!")))
      assertEquals("!A😀!B", readAll(document))

      session.updateCursors(EditorCursorSet.single(TextOffset(6L)))
      assertEquals(CommandResult.Applied, session.execute(EditorCommand.DeleteBackward))
      assertEquals("!A!B", readAll(document))
    } finally {
      session.close()
      document.close()
    }
  }

  @Test
  fun imeComposingCommitAndKeyboardShortcutsWorkEndToEnd() = runBlocking {
    val document = newDocument("  val x = 1")
    val session = DefaultEditorSession(document)
    val input = DefaultEditorInputHandler(session)
    try {
      session.updateCursors(EditorCursorSet.single(TextOffset(document.byteLength)))
      assertEquals(EditorInputResult.Handled, input.dispatch(EditorInputEvent.SetComposingText("ni")))
      assertTrue(input.state.composition.isActive)
      assertEquals("  val x = 1ni", readAll(document))

      assertEquals(EditorInputResult.Handled, input.dispatch(EditorInputEvent.CommitText("你")))
      assertFalse(input.state.composition.isActive)
      assertEquals("  val x = 1你", readAll(document))

      assertEquals(
        EditorInputResult.Handled,
        input.dispatch(EditorInputEvent.Key(KeyStroke(EditorKeyCodes.ENTER))),
      )
      assertEquals("  val x = 1你\n  ", readAll(document))

      assertEquals(
        EditorInputResult.Handled,
        input.dispatch(EditorInputEvent.Key(KeyStroke(EditorKeyCodes.Z, modifiers = setOf(KeyModifier.CTRL)))),
      )
      assertEquals("  val x = 1你", readAll(document))

      assertEquals(CommandResult.Applied, session.execute(AdvancedEditorCommand.MoveLineStart))
      assertEquals(TextOffset(0L), session.state.cursor.primary.caret)
    } finally {
      session.close()
      document.close()
    }
  }

  private fun newDocument(text: String) = PieceTreeEditorDocument(
    id = DocumentId("runtime-session-test"),
    storage = PieceTreeDocumentBuffer.fromText(text),
    saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
  )

  private suspend fun readAll(document: PieceTreeEditorDocument): String =
    document.snapshot().use { snapshot ->
      snapshot.read(TextRange(TextOffset(0L), TextOffset(snapshot.byteLength)), 64 * 1024).text
    }
}