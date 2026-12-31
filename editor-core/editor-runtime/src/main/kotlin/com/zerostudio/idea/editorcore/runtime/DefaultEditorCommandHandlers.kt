package com.zerostudio.idea.editorcore.runtime

import com.zerostudio.idea.editor.api.command.AdvancedEditorCommand
import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.command.EditorCommandHandler
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.HistoryOperationResult
import com.zerostudio.idea.editor.api.document.MultiCursorEditPlanner
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.UUID

/**
 * Built-in editing, navigation, selection and history command handler for [DefaultEditorSession].
 * Every document mutation is planned against one immutable snapshot version and submitted as an
 * atomic [EditTransaction]; history commands always delegate to the document owner.
 */
internal class DefaultEditorCommandHandlers(
  private val session: DefaultEditorSession,
) : EditorCommandHandler {
  private val document get() = session.document

  override suspend fun execute(command: EditorCommand): CommandResult = when (command) {
    EditorCommand.Undo -> toCommandResult(document.undo())
    EditorCommand.Redo -> toCommandResult(document.redo())
    EditorCommand.SelectAll -> selectAll()
    EditorCommand.DeleteBackward -> deleteAdjacent(backward = true)
    EditorCommand.DeleteForward -> deleteAdjacent(backward = false)
    EditorCommand.Indent -> indentSelection(outdent = false)
    EditorCommand.Outdent -> indentSelection(outdent = true)
    EditorCommand.DuplicateLine -> duplicateCurrentLine()
    is EditorCommand.InsertText -> replaceAllCursors(command.text.toString(), "Insert text")
    is EditorCommand.ReplaceRange -> replaceRange(command.range, command.text.toString())
    is EditorCommand.SetCursorSet -> {
      session.updateCursors(command.cursors)
      CommandResult.Applied
    }
    is EditorCommand.AddCursor -> {
      session.updateCursors(session.state.cursor.add(command.cursor, command.makePrimary))
      CommandResult.Applied
    }
    is EditorCommand.RemoveCursor -> {
      session.updateCursors(session.state.cursor.remove(command.cursorId))
      CommandResult.Applied
    }
    is EditorCommand.SetPrimaryCursor -> {
      session.updateCursors(session.state.cursor.withPrimary(command.cursorId))
      CommandResult.Applied
    }
    EditorCommand.RemoveSecondaryCursors -> {
      session.updateCursors(session.state.cursor.clearSecondaryCursors())
      CommandResult.Applied
    }
    is EditorCommand.MoveCursor -> movePrimaryCursor(command.offset, command.extendSelection)
    is AdvancedEditorCommand.ReplaceSelections -> replaceAllCursors(command.text.toString(), "Replace selections")
    is AdvancedEditorCommand.SelectRange -> selectRange(command.range, command.additive)
    is AdvancedEditorCommand.AddCursorAt -> addCursorAt(command.offset, command.makePrimary)
    AdvancedEditorCommand.MoveDocumentStart -> movePrimaryCursor(TextOffset(0L), extendSelection = false)
    AdvancedEditorCommand.MoveDocumentEnd -> withSnapshot { snapshot ->
      session.updateCursors(
        session.state.cursor.move(session.state.cursor.primaryCursorId, TextOffset(snapshot.byteLength)),
      )
      CommandResult.Applied
    }
    AdvancedEditorCommand.MoveLineStart -> withSnapshot { snapshot ->
      val current = session.state.cursor
      val start = EditorTextUtilities.lineStartOffset(snapshot, current.primary.caret)
      session.updateCursors(current.move(current.primaryCursorId, start))
      CommandResult.Applied
    }
    AdvancedEditorCommand.MoveLineEnd -> withSnapshot { snapshot ->
      val current = session.state.cursor
      val end = EditorTextUtilities.lineEndOffset(snapshot, current.primary.caret)
      session.updateCursors(current.move(current.primaryCursorId, end))
      CommandResult.Applied
    }
    AdvancedEditorCommand.MoveWordLeft -> withSnapshot { snapshot ->
      val current = session.state.cursor
      val target = EditorTextUtilities.wordLeft(snapshot, current.primary.caret)
      session.updateCursors(current.move(current.primaryCursorId, target))
      CommandResult.Applied
    }
    AdvancedEditorCommand.MoveWordRight -> withSnapshot { snapshot ->
      val current = session.state.cursor
      val target = EditorTextUtilities.wordRight(snapshot, current.primary.caret)
      session.updateCursors(current.move(current.primaryCursorId, target))
      CommandResult.Applied
    }
    AdvancedEditorCommand.DeleteWordBackward -> deleteWord(backward = true)
    AdvancedEditorCommand.DeleteWordForward -> deleteWord(backward = false)
    AdvancedEditorCommand.SelectWord -> withSnapshot { snapshot ->
      val current = session.state.cursor
      val word = EditorTextUtilities.wordRangeAt(snapshot, current.primary.caret)
        ?: return@withSnapshot CommandResult.Applied
      session.updateCursors(current.select(current.primaryCursorId, word.start, word.end))
      CommandResult.Applied
    }
    AdvancedEditorCommand.SelectLine -> withSnapshot { snapshot ->
      val current = session.state.cursor
      val start = EditorTextUtilities.lineStartOffset(snapshot, current.primary.caret)
      val end = EditorTextUtilities.lineEndOffset(snapshot, current.primary.caret)
      session.updateCursors(current.select(current.primaryCursorId, start, end))
      CommandResult.Applied
    }
    AdvancedEditorCommand.SplitLine -> splitLineWithAutoIndent()
    else -> CommandResult.NotHandled
  }

  private suspend fun replaceAllCursors(rawText: String, label: String): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    val normalized = EditorTextUtilities.normalizeLineEndings(rawText, document.metadata.lineEnding)
    try {
      EditorTextUtilities.requireWellFormedUtf16(normalized)
    } catch (invalid: IllegalArgumentException) {
      return CommandResult.Rejected(invalid.message ?: "Invalid UTF-16 text")
    }
    return withSnapshot { snapshot ->
      val cursors = session.state.cursor
      val plan = MultiCursorEditPlanner.replaceAll(
        cursors = cursors,
        expectedVersion = snapshot.version,
        replacement = normalized,
        label = label,
        origin = EditOrigin.USER,
      )
      toCommandResult(document.apply(plan.transaction))
    }
  }

  private suspend fun replaceRange(range: TextRange, rawText: String): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    val normalized = EditorTextUtilities.normalizeLineEndings(rawText, document.metadata.lineEnding)
    try {
      EditorTextUtilities.requireWellFormedUtf16(normalized)
    } catch (invalid: IllegalArgumentException) {
      return CommandResult.Rejected(invalid.message ?: "Invalid UTF-16 text")
    }
    return withSnapshot { snapshot ->
      val transaction = EditTransaction(
        expectedVersion = snapshot.version,
        edits = listOf(TextEdit(range, normalized)),
        label = "Replace range",
        origin = EditOrigin.USER,
      )
      toCommandResult(document.apply(transaction))
    }
  }

  private suspend fun deleteAdjacent(backward: Boolean): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    return withSnapshot { snapshot ->
      val cursors = session.state.cursor.coalescedForEditing()
      val edits = ArrayList<TextEdit>(cursors.size)
      for (cursor in cursors.cursors) {
        val range = if (!cursor.isCollapsed) {
          cursor.range
        } else if (backward) {
          val start = EditorTextUtilities.previousBoundary(snapshot, cursor.caret)
          TextRange(start, cursor.caret)
        } else {
          val end = EditorTextUtilities.nextBoundary(snapshot, cursor.caret)
          TextRange(cursor.caret, end)
        }
        if (!range.isEmpty) edits += TextEdit(range, "")
      }
      if (edits.isEmpty()) return@withSnapshot CommandResult.Applied
      val transaction = EditTransaction(
        expectedVersion = snapshot.version,
        edits = edits,
        label = if (backward) "Delete backward" else "Delete forward",
        origin = EditOrigin.USER,
      )
      toCommandResult(document.apply(transaction))
    }
  }

  private suspend fun deleteWord(backward: Boolean): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    return withSnapshot { snapshot ->
      val cursors = session.state.cursor.coalescedForEditing()
      val edits = ArrayList<TextEdit>(cursors.size)
      for (cursor in cursors.cursors) {
        val range = if (!cursor.isCollapsed) {
          cursor.range
        } else if (backward) {
          TextRange(EditorTextUtilities.wordLeft(snapshot, cursor.caret), cursor.caret)
        } else {
          TextRange(cursor.caret, EditorTextUtilities.wordRight(snapshot, cursor.caret))
        }
        if (!range.isEmpty) edits += TextEdit(range, "")
      }
      if (edits.isEmpty()) return@withSnapshot CommandResult.Applied
      toCommandResult(
        document.apply(
          EditTransaction(
            expectedVersion = snapshot.version,
            edits = edits,
            label = if (backward) "Delete word backward" else "Delete word forward",
            origin = EditOrigin.USER,
          ),
        ),
      )
    }
  }

  private suspend fun splitLineWithAutoIndent(): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    val config = session.state.configuration
    return withSnapshot { snapshot ->
      val cursors = session.state.cursor.coalescedForEditing()
      val edits = cursors.cursors.map { cursor ->
        val indent = if (config.autoIndent) {
          EditorTextUtilities.leadingIndentation(snapshot, cursor.range.start)
        } else {
          ""
        }
        val payload = EditorTextUtilities.normalizeLineEndings("\n$indent", document.metadata.lineEnding)
        TextEdit(cursor.range, payload)
      }
      toCommandResult(
        document.apply(
          EditTransaction(
            expectedVersion = snapshot.version,
            edits = edits,
            label = "Split line",
            origin = EditOrigin.USER,
          ),
        ),
      )
    }
  }

  private suspend fun indentSelection(outdent: Boolean): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    val config = session.state.configuration
    val indentUnit = if (config.useTabs) "\t" else " ".repeat(config.tabWidth)
    return withSnapshot { snapshot ->
      val cursors = session.state.cursor.coalescedForEditing()
      val edits = ArrayList<TextEdit>()
      for (cursor in cursors.cursors) {
        if (!outdent && cursor.isCollapsed) {
          edits += TextEdit(cursor.range, indentUnit)
        } else {
          val lineStart = EditorTextUtilities.lineStartOffset(snapshot, cursor.range.start)
          if (outdent) {
            val lineEnd = EditorTextUtilities.lineEndOffset(snapshot, lineStart)
            val prefixEnd = EditorTextUtilities.clampToValidBoundary(
              snapshot,
              minOf(lineEnd.byteOffset, lineStart.byteOffset + indentUnit.length.toLong()),
            )
            val prefix = snapshot.read(TextRange(lineStart, prefixEnd), 64).text
            val removeCount = when {
              prefix.startsWith("\t") -> 1L
              else -> prefix.takeWhile { it == ' ' }.take(config.tabWidth).length.toLong()
            }
            if (removeCount > 0L) {
              edits += TextEdit(TextRange(lineStart, TextOffset(lineStart.byteOffset + removeCount)), "")
            }
          } else {
            edits += TextEdit(TextRange(lineStart, lineStart), indentUnit)
          }
        }
      }
      if (edits.isEmpty()) return@withSnapshot CommandResult.Applied
      val deduped = edits.distinctBy { it.range }
      toCommandResult(
        document.apply(
          EditTransaction(
            expectedVersion = snapshot.version,
            edits = deduped,
            label = if (outdent) "Outdent" else "Indent",
            origin = EditOrigin.USER,
          ),
        ),
      )
    }
  }

  private suspend fun duplicateCurrentLine(): CommandResult {
    if (isReadOnly()) return CommandResult.Rejected("Document is read-only")
    return withSnapshot { snapshot ->
      val caret = session.state.cursor.primary.caret
      val start = EditorTextUtilities.lineStartOffset(snapshot, caret)
      val end = EditorTextUtilities.lineEndOffset(snapshot, caret)
      val length = (end.byteOffset - start.byteOffset)
      if (length > 256L * 1024L) {
        return@withSnapshot CommandResult.Rejected("Line exceeds the bounded duplicate-line budget")
      }
      val lineText = if (length == 0L) "" else {
        snapshot.read(TextRange(start, end), length.toInt()).text
      }
      val insertion = EditorTextUtilities.normalizeLineEndings("\n$lineText", document.metadata.lineEnding)
      toCommandResult(
        document.apply(
          EditTransaction(
            expectedVersion = snapshot.version,
            edits = listOf(TextEdit(TextRange(end, end), insertion)),
            label = "Duplicate line",
            origin = EditOrigin.USER,
          ),
        ),
      )
    }
  }

  private suspend fun selectAll(): CommandResult = withSnapshot { snapshot ->
    val current = session.state.cursor
    session.updateCursors(
      current.retainPrimary().select(
        current.primaryCursorId,
        TextOffset(0L),
        TextOffset(snapshot.byteLength),
      ),
    )
    CommandResult.Applied
  }

  private suspend fun movePrimaryCursor(offset: TextOffset, extendSelection: Boolean): CommandResult =
    withSnapshot { snapshot ->
      val valid = EditorTextUtilities.clampToValidBoundary(snapshot, offset.byteOffset)
      val current = session.state.cursor
      session.updateCursors(current.move(current.primaryCursorId, valid, extendSelection))
      CommandResult.Applied
    }

  private suspend fun selectRange(range: TextRange, additive: Boolean): CommandResult =
    withSnapshot { snapshot ->
      val start = EditorTextUtilities.clampToValidBoundary(snapshot, range.start.byteOffset)
      val end = EditorTextUtilities.clampToValidBoundary(snapshot, range.end.byteOffset)
      val current = session.state.cursor
      if (additive) {
        val id = EditorCursorId("cursor-${UUID.randomUUID()}")
        session.updateCursors(current.add(EditorCursor(id, start, end), makePrimary = true))
      } else {
        session.updateCursors(current.select(current.primaryCursorId, start, end))
      }
      CommandResult.Applied
    }

  private suspend fun addCursorAt(offset: TextOffset, makePrimary: Boolean): CommandResult =
    withSnapshot { snapshot ->
      val valid = EditorTextUtilities.clampToValidBoundary(snapshot, offset.byteOffset)
      val id = EditorCursorId("cursor-${UUID.randomUUID()}")
      session.updateCursors(
        session.state.cursor.add(EditorCursor(id, valid, valid), makePrimary),
      )
      CommandResult.Applied
    }

  private suspend fun withSnapshot(
    block: suspend (com.zerostudio.idea.editor.api.document.DocumentSnapshot) -> CommandResult,
  ): CommandResult {
    val snapshot = document.snapshot()
    return try {
      block(snapshot)
    } finally {
      snapshot.close()
    }
  }

  private fun isReadOnly(): Boolean =
    document.metadata.isReadOnly || session.state.configuration.readOnly

  private fun toCommandResult(result: EditApplyResult): CommandResult = when (result) {
    is EditApplyResult.Applied -> CommandResult.Applied
    is EditApplyResult.VersionConflict -> CommandResult.Rejected(
      "Document version conflict: expected ${result.expectedVersion.value}, current ${result.currentVersion.value}",
    )
    is EditApplyResult.Rejected -> CommandResult.Rejected(result.reason)
    is EditApplyResult.Failed -> CommandResult.Failed(result.cause)
  }

  private fun toCommandResult(result: HistoryOperationResult): CommandResult = when (result) {
    is HistoryOperationResult.Applied -> CommandResult.Applied
    is HistoryOperationResult.Unavailable -> CommandResult.Rejected("No history entry available")
    is HistoryOperationResult.Failed -> CommandResult.Failed(result.cause)
  }
}