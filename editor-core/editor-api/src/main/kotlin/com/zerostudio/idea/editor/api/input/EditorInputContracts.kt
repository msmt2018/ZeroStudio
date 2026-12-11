package com.zerostudio.idea.editor.api.input

import com.zerostudio.idea.editor.api.features.KeyModifier
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import java.util.LinkedHashSet

enum class InputSource { SOFT_IME, HARDWARE_KEYBOARD, CLIPBOARD, ACCESSIBILITY, PROGRAMMATIC, POINTER }
enum class KeyAction { DOWN, UP, MULTIPLE }
enum class PointerKind { TOUCH, MOUSE, STYLUS, TRACKPAD }

/**
 * A platform-neutral hardware key event.
 *
 * [repeatCount] is the platform repeat count for this physical key event. It is zero for the
 * initial press and non-negative for all subsequent events. Modifier state is immutable at the
 * API boundary so dispatchers can safely queue events off the UI thread.
 */
/**
 * Immutable snapshot of a platform-neutral hardware key event.
 *
 * The supplied modifier set is copied on construction and exposed through an unmodifiable
 * wrapper. This prevents a caller from changing a queued event by mutating its original set or
 * casting the read-only Kotlin [Set] back to a mutable collection.
 *
 * This class retains the former data-class value semantics, including component functions and
 * [copy], while ensuring the collection boundary is defensive.
 */
class KeyStroke(
  val keyCode: Int,
  val scanCode: Int = 0,
  modifiers: Set<KeyModifier> = emptySet(),
  val action: KeyAction = KeyAction.DOWN,
  val repeatCount: Int = 0,
) {
  val modifiers: Set<KeyModifier> =
    java.util.Collections.unmodifiableSet(LinkedHashSet(modifiers))

  init {
    require(repeatCount >= 0) { "repeatCount must be non-negative" }
  }

  operator fun component1(): Int = keyCode
  operator fun component2(): Int = scanCode
  operator fun component3(): Set<KeyModifier> = modifiers
  operator fun component4(): KeyAction = action
  operator fun component5(): Int = repeatCount

  fun copy(
    keyCode: Int = this.keyCode,
    scanCode: Int = this.scanCode,
    modifiers: Set<KeyModifier> = this.modifiers,
    action: KeyAction = this.action,
    repeatCount: Int = this.repeatCount,
  ): KeyStroke = KeyStroke(keyCode, scanCode, modifiers, action, repeatCount)

  override fun equals(other: Any?): Boolean =
    other is KeyStroke &&
      keyCode == other.keyCode &&
      scanCode == other.scanCode &&
      modifiers == other.modifiers &&
      action == other.action &&
      repeatCount == other.repeatCount

  override fun hashCode(): Int {
    var result = keyCode
    result = 31 * result + scanCode
    result = 31 * result + modifiers.hashCode()
    result = 31 * result + action.hashCode()
    result = 31 * result + repeatCount
    return result
  }

  override fun toString(): String =
    "KeyStroke(keyCode=$keyCode, scanCode=$scanCode, modifiers=$modifiers, action=$action, repeatCount=$repeatCount)"
}

/**
 * Snapshot of the active IME composing region.
 *
 * Document positions use canonical UTF-8 byte offsets. Selection indices are UTF-16 offsets in
 * [composingText], matching Android InputConnection's CharSequence indexing convention.
 */
data class ImeCompositionState(
  val composingText: String? = null,
  val composingStart: TextOffset? = null,
  val composingEnd: TextOffset? = null,
  val selectionStartUtf16: Int = 0,
  val selectionEndUtf16: Int = 0,
  val isActive: Boolean = false,
) {
  init {
    require(selectionStartUtf16 >= 0 && selectionEndUtf16 >= 0) {
      "IME selection indices must be non-negative"
    }
    require((composingStart == null) == (composingEnd == null)) {
      "Composing start and end must either both be present or both be absent"
    }
    if (composingStart != null && composingEnd != null) {
      require(composingStart.byteOffset <= composingEnd.byteOffset) {
        "Composing range must be ordered"
      }
      require(composingText != null) {
        "A document composing range requires composing text"
      }
    }
    if (composingText != null) {
      val composingByteLength = utf8ByteLength(composingText)
      require(selectionStartUtf16 <= composingText.length)
      require(selectionEndUtf16 <= composingText.length)
      require(isUtf16ScalarBoundary(composingText, selectionStartUtf16)) {
        "IME selection start cannot split a Unicode surrogate pair"
      }
      require(isUtf16ScalarBoundary(composingText, selectionEndUtf16)) {
        "IME selection end cannot split a Unicode surrogate pair"
      }
      if (composingStart != null && composingEnd != null) {
        require(composingEnd.byteOffset - composingStart.byteOffset == composingByteLength) {
          "Composing range length must match the composing text's UTF-8 byte length"
        }
      }
    }
    require(!isActive || composingText != null) {
      "An active composition must expose its composing text"
    }
    require(isActive || composingText == null) {
      "An inactive composition cannot retain composing text"
    }
    require(isActive || (composingStart == null && composingEnd == null)) {
      "An inactive composition cannot retain a document composing range"
    }
  }
}

sealed interface EditorInputEvent {
  val source: InputSource

  data class CommitText(
    val text: String,
    val newCursorPosition: Int = 1,
    override val source: InputSource = InputSource.SOFT_IME,
  ) : EditorInputEvent

  data class SetComposingText(
    val text: String,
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
      require(beforeLengthUtf16 >= 0) { "beforeLengthUtf16 must be non-negative" }
      require(afterLengthUtf16 >= 0) { "afterLengthUtf16 must be non-negative" }
    }
  }

  data class SetImeSelection(
    val startUtf16: Int,
    val endUtf16: Int,
    override val source: InputSource = InputSource.SOFT_IME,
  ) : EditorInputEvent {
    init {
      require(startUtf16 >= 0 && endUtf16 >= 0) {
        "IME selection indices must be non-negative"
      }
    }
  }

  data class Key(
    val stroke: KeyStroke,
    override val source: InputSource = InputSource.HARDWARE_KEYBOARD,
  ) : EditorInputEvent

  data class Paste(
    val text: String,
    override val source: InputSource = InputSource.CLIPBOARD,
  ) : EditorInputEvent

  data class PointerDown(
    val pointerId: Long,
    val xPx: Float,
    val yPx: Float,
    val kind: PointerKind,
    override val source: InputSource = InputSource.POINTER,
  ) : EditorInputEvent {
    init {
      require(pointerId >= 0L) { "pointerId must be non-negative" }
      require(xPx.isFinite() && yPx.isFinite()) { "Pointer coordinates must be finite" }
    }
  }

  data class PointerMove(
    val pointerId: Long,
    val xPx: Float,
    val yPx: Float,
    val kind: PointerKind,
    override val source: InputSource = InputSource.POINTER,
  ) : EditorInputEvent {
    init {
      require(pointerId >= 0L) { "pointerId must be non-negative" }
      require(xPx.isFinite() && yPx.isFinite()) { "Pointer coordinates must be finite" }
    }
  }

  data class PointerUp(
    val pointerId: Long,
    val xPx: Float,
    val yPx: Float,
    val kind: PointerKind,
    override val source: InputSource = InputSource.POINTER,
  ) : EditorInputEvent {
    init {
      require(pointerId >= 0L) { "pointerId must be non-negative" }
      require(xPx.isFinite() && yPx.isFinite()) { "Pointer coordinates must be finite" }
    }
  }
}

sealed interface EditorInputResult {
  data object Handled : EditorInputResult
  data object NotHandled : EditorInputResult
  data class Rejected(val reason: String) : EditorInputResult {
    init { require(reason.isNotBlank()) }
  }
  data class Failed(val cause: Throwable) : EditorInputResult
}

/**
 * Immutable input state published by an editor session.
 *
 * The cursor collection uses stable IDs and supports multiple carets/selections. It intentionally
 * does not use the deprecated index-based EditorCursorState compatibility model.
 */
data class EditorInputState(
  val cursor: EditorCursorSet,
  val composition: ImeCompositionState = ImeCompositionState(),
  val hasFocus: Boolean = false,
  val isSelecting: Boolean = false,
)

interface EditorInputHandler {
  val state: EditorInputState

  /**
   * Dispatches one input event. Implementations must serialize state-changing events, preserve
   * IME composition ordering, and return [EditorInputResult.Rejected] for invalid document state
   * rather than partially applying an event.
   */
  suspend fun dispatch(event: EditorInputEvent): EditorInputResult

  /** Commits the active composition without inserting or deleting additional text. */
  fun finishComposition()

  /** Cancels the active composition and restores the pre-composition selection when possible. */
  fun cancelComposition()
}


/** Returns false only when [offset] lies between a UTF-16 high/low surrogate pair. */
private fun isUtf16ScalarBoundary(text: String, offset: Int): Boolean {
  if (offset <= 0 || offset >= text.length) return true
  return !(Character.isHighSurrogate(text[offset - 1]) && Character.isLowSurrogate(text[offset]))
}


/** Returns the canonical UTF-8 length and rejects malformed UTF-16 input. */
private fun utf8ByteLength(text: String): Long {
  var index = 0
  var byteLength = 0L
  while (index < text.length) {
    val first = text[index]
    val codePoint = when {
      Character.isHighSurrogate(first) -> {
        require(index + 1 < text.length && Character.isLowSurrogate(text[index + 1])) {
          "Composing text contains an unpaired high surrogate"
        }
        Character.toCodePoint(first, text[index + 1])
      }
      Character.isLowSurrogate(first) -> {
        throw IllegalArgumentException("Composing text contains an unpaired low surrogate")
      }
      else -> first.code
    }
    byteLength += when {
      codePoint <= 0x7f -> 1L
      codePoint <= 0x7ff -> 2L
      codePoint <= 0xffff -> 3L
      else -> 4L
    }
    index += Character.charCount(codePoint)
  }
  return byteLength
}
