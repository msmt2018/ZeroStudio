package com.zerostudio.idea.editor.api.session

import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.language.LanguageSession
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.EditorCursorState
import com.zerostudio.idea.editor.api.model.EditorMode
import com.zerostudio.idea.editor.api.model.EditorViewportState
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.LineEnding
import kotlinx.coroutines.flow.StateFlow

data class EditorConfiguration(
  val mode: EditorMode = EditorMode.CODE,
  val readOnly: Boolean = false,
  val tabWidth: Int = 4,
  val useTabs: Boolean = false,
  val wordWrap: Boolean = false,
  val showLineNumbers: Boolean = true,
  val relativeLineNumbers: Boolean = false,
  val pinLineNumber: Boolean = false,
  val stickyScroll: Boolean = false,
  val highlightCurrentLine: Boolean = true,
  val showWhitespace: Boolean = false,
  val showSoftWrapIndicators: Boolean = false,
  val showIndentGuides: Boolean = true,
  val showMinimap: Boolean = false,
  val fontSizeSp: Float = 14f,
  val lineHeightMultiplier: Float = 1f,
  val lineSpacingMultiplier: Float = 1f,
  val fontFamily: String? = null,
  val fontFeatureSettings: String? = null,
  val cursorBlinkEnabled: Boolean = true,
  val autoIndent: Boolean = true,
  val autoClosingPairs: Boolean = true,
  val completionEnabled: Boolean = true,
  val showSuggestions: Boolean = true,
  val completeOnEnter: Boolean = true,
  val fastDelete: Boolean = false,
  val lineEnding: LineEnding = LineEnding.LF,
  val insertFinalNewline: Boolean = false,
  val trimTrailingWhitespace: Boolean = false,
) {
  init {
    require(tabWidth > 0)
    require(fontSizeSp.isFinite() && fontSizeSp > 0f)
    require(lineHeightMultiplier.isFinite() && lineHeightMultiplier > 0f)
    require(lineSpacingMultiplier.isFinite() && lineSpacingMultiplier > 0f)
  }
}

data class EditorState(
  val documentVersion: DocumentVersion,
  val cursor: EditorCursorSet,
  val viewport: EditorViewportState = EditorViewportState(),
  val isFocused: Boolean = false,
  val isComposing: Boolean = false,
  val isSelecting: Boolean = false,
  val isBusy: Boolean = false,
  val configuration: EditorConfiguration = EditorConfiguration(),
)

/**
 * A listener registration. Closing is idempotent and prevents callbacks that have not started
 * from being invoked; a callback already executing may finish. Closing never waits for a callback,
 * so a listener may safely close its own subscription from inside a callback.
 */
interface EditorStateSubscription : AutoCloseable

fun interface EditorStateListener {
  fun onStateChanged(state: EditorState)
}

interface EditorSession : AutoCloseable {
  val document: EditorDocument

  /**
   * Hot, read-only stream of the complete editor state. It must always expose the latest state,
   * including immediately when a collector subscribes. State updates must be published atomically:
   * [state] and [stateFlow].value must describe the same state before listener callbacks run.
   *
   * StateFlow conflation is intentional: consumers render the newest state and must not use this
   * stream as an audit log of every intermediate input event. Discrete domain events belong to
   * the editor-event module. After [close], the flow retains its final value and emits no updates.
   */
  val stateFlow: StateFlow<EditorState>

  /** Synchronous compatibility view of [stateFlow].value. */
  val state: EditorState
  val language: LanguageSession?

  fun updateConfiguration(configuration: EditorConfiguration)

  /**
   * Registers for subsequent state publications. This callback API does not replay the current
   * value; read [stateFlow].value for the initial snapshot. Implementations serialize callbacks
   * in publication order on a session-owned notification context (not necessarily the main
   * thread), invoke them only after the new state is visible, and never invoke them while holding
   * the state mutation lock. A listener failure must not prevent delivery to other listeners.
   * Reentrant state updates are queued after the current notification batch rather than delivered
   * recursively. Prefer [stateFlow] for lifecycle-aware UI observation.
   */
  fun addStateListener(listener: EditorStateListener): EditorStateSubscription

  /**
   * Executes [command] against this session and its authoritative [document].
   *
   * Implementations must preserve structured coroutine cancellation: cancellation is propagated
   * to the caller and is not translated to [CommandResult.NotHandled] or [CommandResult.Failed].
   * Ordinary handler failures may be returned as [CommandResult.Failed] or propagated as
   * exceptions, but must never be reported as [CommandResult.Applied].
   *
   * A command that changes document text must commit through [EditorDocument.apply] using an
   * [com.zerostudio.idea.editor.api.document.EditTransaction] bound to the version on which the
   * command was planned. The document owns atomicity and history recording. Undo and redo must
   * delegate to [EditorDocument.undo] and [EditorDocument.redo], so command execution cannot
   * create a second, divergent history stack. A command reports [CommandResult.Applied] only
   * after its requested document transaction or history operation has committed.
   *
   * This API does not prescribe a host's handler registry or extension registration policy.
   */
  suspend fun execute(command: EditorCommand): CommandResult

  suspend fun attachLanguage(language: LanguageSession?)
  /** Replaces the complete single-/multi-cursor state atomically. */
  fun updateCursors(cursors: EditorCursorSet)

  /**
   * Compatibility bridge for callers still using the original selection-list model.
   * New implementations should consume [updateCursors] and preserve stable cursor identities.
   */
  @Deprecated("Use updateCursors(EditorCursorSet)")
  fun updateCursor(cursor: EditorCursorState) {
    updateCursors(EditorCursorSet.fromLegacy(cursor))
  }

  fun updateViewport(viewport: EditorViewportState)

  /**
   * Closes this session idempotently. No new state publications or listener callbacks may begin
   * after closure; [stateFlow] retains the final state and remains readable by existing collectors.
   */
  override fun close()
}
