package com.zerostudio.idea.editor.api.input

import com.zerostudio.idea.editor.api.model.EditorCursorState
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.features.KeyModifier

enum class InputSource { SOFT_IME, HARDWARE_KEYBOARD, CLIPBOARD, ACCESSIBILITY, PROGRAMMATIC, POINTER }
enum class KeyAction { DOWN, UP, MULTIPLE }
enum class PointerKind { TOUCH, MOUSE, STYLUS, TRACKPAD }
enum class CursorAffinity { UPSTREAM, DOWNSTREAM }

data class KeyStroke(
  val keyCode: Int,
  val scanCode: Int = 0,
  val modifiers: Set<KeyModifier> = emptySet(),
  val action: KeyAction = KeyAction.DOWN,
  val repeatCount: Int = 0,
)

data class ImeCompositionState(
  val composingText: String? = null,
  val composingStart: TextOffset? = null,
  val composingEnd: TextOffset? = null,
  val selectionStartUtf16: Int = 0,
  val selectionEndUtf16: Int = 0,
  val isActive: Boolean = false,
)

sealed interface EditorInputEvent {
  val source: InputSource

  data class CommitText(
    val text: CharSequence,
    val newCursorPosition: Int = 1,
    override val source: InputSource = InputSource.SOFT_IME,
  ) : EditorInputEvent

  data class SetComposingText(
    val text: CharSequence,
    val newCursorPosition: Int = 1,
    override val source: InputSource = InputSource.SOFT_IME,
  ) : EditorInputEvent

  data object FinishComposingText : EditorInputEvent {
    override val source = InputSource.SOFT_IME
  }

  data class DeleteSurroundingText(
    val beforeLengthUtf16: Int,
    val afterLengthUtf16: Int,
    override val source: InputSource = InputSource.SOFT_IME,
  ) : EditorInputEvent {
    init {
      require(beforeLengthUtf16 >= 0)
      require(afterLengthUtf16 >= 0)
    }
  }

  data class SetImeSelection(
    val startUtf16: Int,
    val endUtf16: Int,
    override val source: InputSource = InputSource.SOFT_IME,
  ) : EditorInputEvent

  data class Key(
    val stroke: KeyStroke,
    override val source: InputSource = InputSource.HARDWARE_KEYBOARD,
  ) : EditorInputEvent

  data class Paste(
    val text: CharSequence,
    override val source: InputSource = InputSource.CLIPBOARD,
  ) : EditorInputEvent

  data class PointerDown(
    val pointerId: Long,
    val xPx: Float,
    val yPx: Float,
    val kind: PointerKind,
    override val source: InputSource = InputSource.POINTER,
  ) : EditorInputEvent

  data class PointerMove(
    val pointerId: Long,
    val xPx: Float,
    val yPx: Float,
    val kind: PointerKind,
    override val source: InputSource = InputSource.POINTER,
  ) : EditorInputEvent

  data class PointerUp(
    val pointerId: Long,
    val xPx: Float,
    val yPx: Float,
    val kind: PointerKind,
    override val source: InputSource = InputSource.POINTER,
  ) : EditorInputEvent
}

sealed interface EditorInputResult {
  data object Handled : EditorInputResult
  data object NotHandled : EditorInputResult
  data class Rejected(val reason: String) : EditorInputResult
  data class Failed(val cause: Throwable) : EditorInputResult
}

data class EditorInputState(
  val cursor: EditorCursorState,
  val composition: ImeCompositionState = ImeCompositionState(),
  val hasFocus: Boolean = false,
  val isSelecting: Boolean = false,
)

interface EditorInputHandler {
  val state: EditorInputState
  suspend fun dispatch(event: EditorInputEvent): EditorInputResult
  fun finishComposition()
  fun cancelComposition()
}
