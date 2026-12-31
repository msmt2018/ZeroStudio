package com.zerostudio.idea.editorcore.runtime

import com.zerostudio.idea.editor.api.command.AdvancedEditorCommand
import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.features.KeyModifier
import com.zerostudio.idea.editor.api.input.EditorInputEvent
import com.zerostudio.idea.editor.api.input.EditorInputHandler
import com.zerostudio.idea.editor.api.input.EditorInputResult
import com.zerostudio.idea.editor.api.input.EditorInputState
import com.zerostudio.idea.editor.api.input.ImeCompositionState
import com.zerostudio.idea.editor.api.input.KeyAction
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Platform-neutral key code constants matching Android KeyEvent values (usable in JVM tests). */
object EditorKeyCodes {
  const val DPAD_LEFT = 21
  const val DPAD_RIGHT = 22
  const val TAB = 61
  const val ENTER = 66
  const val DEL = 67
  const val FORWARD_DEL = 112
  const val MOVE_HOME = 122
  const val MOVE_END = 123
  const val A = 29
  const val Y = 53
  const val Z = 54
}

/**
 * Serialized IME/keyboard input pipeline backed by [DefaultEditorSession].
 * Never mutates storage directly; every edit goes through session commands and document transactions.
 */
class DefaultEditorInputHandler(
  private val session: DefaultEditorSession,
) : EditorInputHandler {
  private val mutex = Mutex()

  @Volatile
  private var composition: ImeCompositionState = ImeCompositionState()

  override val state: EditorInputState
    get() = EditorInputState(
      cursor = session.state.cursor,
      composition = composition,
      hasFocus = session.state.isFocused,
      isSelecting = session.state.isSelecting,
    )

  override suspend fun dispatch(event: EditorInputEvent): EditorInputResult = mutex.withLock {
    when (event) {
      is EditorInputEvent.CommitText -> handleCommitText(event.text)
      is EditorInputEvent.SetComposingText -> handleSetComposingText(event.text, event.newCursorPosition)
      EditorInputEvent.FinishComposingText -> {
        finishCompositionLocked()
        EditorInputResult.Handled
      }
      is EditorInputEvent.DeleteSurroundingText -> handleDeleteSurrounding(
        event.beforeLengthUtf16,
        event.afterLengthUtf16,
      )
      is EditorInputEvent.SetImeSelection -> handleSetImeSelection(event.startUtf16, event.endUtf16)
      is EditorInputEvent.Paste -> {
        finishCompositionLocked()
        toInputResult(session.execute(AdvancedEditorCommand.ReplaceSelections(event.text)))
      }
      is EditorInputEvent.Key -> handleKey(event)
      is EditorInputEvent.PointerDown,
      is EditorInputEvent.PointerMove,
      is EditorInputEvent.PointerUp,
      -> EditorInputResult.NotHandled
    }
  }

  override fun finishComposition() {
    finishCompositionLocked()
  }

  override fun cancelComposition() {
    composition = ImeCompositionState()
    session.updateInteractionState(isComposing = false)
  }

  private fun finishCompositionLocked() {
    if (composition.isActive) {
      composition = ImeCompositionState()
      session.updateInteractionState(isComposing = false)
    }
  }

  private suspend fun handleCommitText(rawText: String): EditorInputResult {
    val active = composition
    val composingStart = active.composingStart
    val composingEnd = active.composingEnd
    val normalized = EditorTextUtilities.normalizeLineEndings(rawText, session.document.metadata.lineEnding)
    val result = if (active.isActive && composingStart != null && composingEnd != null) {
      session.execute(
        EditorCommand.ReplaceRange(TextRange(composingStart, composingEnd), normalized),
      )
    } else if (normalized == "\n" || normalized == "\r\n" || normalized == "\r") {
      session.execute(AdvancedEditorCommand.SplitLine)
    } else {
      session.execute(AdvancedEditorCommand.ReplaceSelections(normalized))
    }
    if (result is CommandResult.Applied) {
      composition = ImeCompositionState()
      session.updateInteractionState(isComposing = false)
    }
    return toInputResult(result)
  }

  private suspend fun handleSetComposingText(rawText: String, newCursorPosition: Int): EditorInputResult {
    val active = composition
    val composingStart = active.composingStart
    val composingEnd = active.composingEnd

    if (rawText.isEmpty()) {
      val result = if (active.isActive && composingStart != null && composingEnd != null) {
        session.execute(EditorCommand.ReplaceRange(TextRange(composingStart, composingEnd), ""))
      } else {
        CommandResult.Applied
      }
      if (result is CommandResult.Applied) {
        composition = ImeCompositionState()
        session.updateInteractionState(isComposing = false)
      }
      return toInputResult(result)
    }

    val normalized = EditorTextUtilities.normalizeLineEndings(rawText, session.document.metadata.lineEnding)
    try {
      EditorTextUtilities.requireWellFormedUtf16(normalized)
    } catch (invalid: IllegalArgumentException) {
      return EditorInputResult.Rejected(invalid.message ?: "Malformed composing text")
    }

    val targetRange = if (active.isActive && composingStart != null && composingEnd != null) {
      TextRange(composingStart, composingEnd)
    } else {
      session.state.cursor.primary.range
    }
    val applied = session.execute(EditorCommand.ReplaceRange(targetRange, normalized))
    if (applied !is CommandResult.Applied) return toInputResult(applied)

    val start = targetRange.start
    val end = TextOffset(Math.addExact(start.byteOffset, EditorTextUtilities.utf8ByteLength(normalized)))
    val selectionUtf16 = if (newCursorPosition > 0) normalized.length else 0
    composition = ImeCompositionState(
      composingText = normalized,
      composingStart = start,
      composingEnd = end,
      selectionStartUtf16 = selectionUtf16,
      selectionEndUtf16 = selectionUtf16,
      isActive = true,
    )
    session.updateInteractionState(isComposing = true)
    return EditorInputResult.Handled
  }

  private suspend fun handleDeleteSurrounding(beforeUtf16: Int, afterUtf16: Int): EditorInputResult {
    if (beforeUtf16 == 0 && afterUtf16 == 0) return EditorInputResult.Handled
    val snapshot = session.document.snapshot()
    return try {
      val caret = session.state.cursor.primary.caret
      val start = if (beforeUtf16 > 0) {
        EditorTextUtilities.offsetByUtf16Units(snapshot, caret, -beforeUtf16)
      } else {
        caret
      }
      val end = if (afterUtf16 > 0) {
        EditorTextUtilities.offsetByUtf16Units(snapshot, caret, afterUtf16)
      } else {
        caret
      }
      if (start == end) return EditorInputResult.Handled
      val result = session.execute(EditorCommand.ReplaceRange(TextRange(start, end), ""))
      if (result is CommandResult.Applied) finishCompositionLocked()
      toInputResult(result)
    } finally {
      snapshot.close()
    }
  }

  private suspend fun handleSetImeSelection(startUtf16: Int, endUtf16: Int): EditorInputResult {
    val snapshot = session.document.snapshot()
    return try {
      val start = EditorTextUtilities.offsetByUtf16Units(snapshot, TextOffset(0L), startUtf16)
      val end = EditorTextUtilities.offsetByUtf16Units(snapshot, TextOffset(0L), endUtf16)
      val current = session.state.cursor
      session.updateCursors(current.select(current.primaryCursorId, start, end))
      EditorInputResult.Handled
    } finally {
      snapshot.close()
    }
  }

  private suspend fun handleKey(event: EditorInputEvent.Key): EditorInputResult {
    if (event.stroke.action != KeyAction.DOWN) return EditorInputResult.NotHandled
    val stroke = event.stroke
    val ctrlOrMeta = KeyModifier.CTRL in stroke.modifiers || KeyModifier.META in stroke.modifiers
    val shift = KeyModifier.SHIFT in stroke.modifiers

    if (ctrlOrMeta) {
      return when (stroke.keyCode) {
        EditorKeyCodes.Z -> toInputResult(session.execute(if (shift) EditorCommand.Redo else EditorCommand.Undo))
        EditorKeyCodes.Y -> toInputResult(session.execute(EditorCommand.Redo))
        EditorKeyCodes.A -> toInputResult(session.execute(EditorCommand.SelectAll))
        else -> EditorInputResult.NotHandled
      }
    }

    return when (stroke.keyCode) {
      EditorKeyCodes.DEL -> toInputResult(session.execute(EditorCommand.DeleteBackward))
      EditorKeyCodes.FORWARD_DEL -> toInputResult(session.execute(EditorCommand.DeleteForward))
      EditorKeyCodes.ENTER -> toInputResult(session.execute(AdvancedEditorCommand.SplitLine))
      EditorKeyCodes.TAB -> toInputResult(session.execute(if (shift) EditorCommand.Outdent else EditorCommand.Indent))
      EditorKeyCodes.MOVE_HOME -> toInputResult(session.execute(AdvancedEditorCommand.MoveLineStart))
      EditorKeyCodes.MOVE_END -> toInputResult(session.execute(AdvancedEditorCommand.MoveLineEnd))
      EditorKeyCodes.DPAD_LEFT -> moveStep(backward = true, extendSelection = shift)
      EditorKeyCodes.DPAD_RIGHT -> moveStep(backward = false, extendSelection = shift)
      else -> EditorInputResult.NotHandled
    }
  }

  private suspend fun moveStep(backward: Boolean, extendSelection: Boolean): EditorInputResult {
    val snapshot = session.document.snapshot()
    return try {
      val current = session.state.cursor
      val target = if (backward) {
        EditorTextUtilities.previousBoundary(snapshot, current.primary.caret)
      } else {
        EditorTextUtilities.nextBoundary(snapshot, current.primary.caret)
      }
      session.updateCursors(current.move(current.primaryCursorId, target, extendSelection))
      EditorInputResult.Handled
    } finally {
      snapshot.close()
    }
  }

  private fun toInputResult(result: CommandResult): EditorInputResult = when (result) {
    CommandResult.Applied -> EditorInputResult.Handled
    CommandResult.NotHandled -> EditorInputResult.NotHandled
    is CommandResult.Rejected -> EditorInputResult.Rejected(result.reason)
    is CommandResult.Failed -> EditorInputResult.Failed(result.cause)
  }
}