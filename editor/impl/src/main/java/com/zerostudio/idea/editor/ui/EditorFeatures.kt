/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.editor.ui

import com.zerostudio.idea.editor.api.IEditor
import com.zerostudio.idea.editor.ui.IDEEditor.Companion.log
import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import io.github.rosemoe.sora.widget.SelectionMovement
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handler which implements the legacy [IEditor] contract for [IDEEditor].
 *
 * This adapter is retained only for the deprecated View/Sora editor stack. New editor features
 * belong in the independent editor-core/editor-api contracts.
 */
class EditorFeatures(var editor: IDEEditor? = null) : IEditor {

  private val appendLock = Any()
  private val pendingAppends = ArrayDeque<PendingAppend>()
  private val flushScheduled = AtomicBoolean(false)

  private val initialFlushDelayMs = 100L
  private val maxFlushDelayMs = 2_000L

  override fun getFile(): File? = withEditor { _file }

  override fun isModified(): Boolean = withEditor { this.isModified } ?: false

  override fun getLineCount(): Int = withEditor { lineCount } ?: -1

  override fun getColumnCount(line: Int): Int =
      withEditor {
        if (line !in 0 until lineCount) {
          -1
        } else {
          text.getColumnCount(line)
        }
      } ?: -1

  override fun setSelection(position: Position) {
    withEditor { setSelection(position.line, position.column) }
  }

  override fun setSelection(start: Position, end: Position) {
    withEditor {
      if (!isValidPosition(start, true) || !isValidPosition(end, true)) {
        log.warn("Invalid selection range: start={} end={}", start, end)
        return@withEditor
      }

      setSelectionRegion(start.line, start.column, end.line, end.column)
    }
  }

  override fun setSelectionAround(line: Int, column: Int) {
    withEditor {
      val lastLine = (lineCount - 1).coerceAtLeast(0)
      val safeLine = line.coerceIn(0, lastLine)
      val lastColumn = text.getColumnCount(safeLine).coerceAtLeast(0)
      val safeColumn = column.coerceIn(0, lastColumn)
      setSelection(safeLine, safeColumn)
    }
  }

  override fun getSelectionRange(): Range =
      withEditor {
        val end =
            cursor.right().let { Position(line = it.line, column = it.column, index = it.index) }
        Range(cursorPosition, end)
      } ?: Range.NONE

  override fun getCursorPosition(): Position =
      withEditor {
        cursor.left().let {
          Position(line = it.line, column = it.column, index = it.index)
        }
      } ?: Position.NONE

  override fun validateRange(range: Range) {
    withEditor {
      val document = text
      val lineCount = document.lineCount
      if (lineCount <= 0) {
        return@withEditor
      }

      fun clamp(position: Position) {
        val safeLine = position.line.coerceIn(0, lineCount - 1)
        val safeColumn = position.column.coerceIn(0, document.getColumnCount(safeLine))
        position.line = safeLine
        position.column = safeColumn
        // Keep the redundant index coordinate coherent with the canonical line/column pair.
        position.index = document.getCharIndex(safeLine, safeColumn)
      }

      clamp(range.start)
      clamp(range.end)
    }
  }

  override fun isValidRange(range: Range?, allowColumnEqual: Boolean): Boolean =
      withEditor {
        if (range == null) {
          return@withEditor false
        }
        val start = range.start
        val end = range.end
        isValidPosition(start, allowColumnEqual) &&
            isValidPosition(end, allowColumnEqual) &&
            start < end
      } ?: false

  override fun isValidPosition(position: Position?, allowColumnEqual: Boolean): Boolean =
      withEditor {
        position != null &&
            isValidLine(position.line) &&
            isValidColumn(position.line, position.column, allowColumnEqual)
      } ?: false

  override fun isValidLine(line: Int): Boolean =
      withEditor { line >= 0 && line < lineCount } ?: false

  override fun isValidColumn(line: Int, column: Int, allowColumnEqual: Boolean): Boolean =
      withEditor {
        if (line !in 0 until lineCount) {
          return@withEditor false
        }
        val columnCount = text.getColumnCount(line)
        column >= 0 && (column < columnCount || allowColumnEqual && column == columnCount)
      } ?: false

  /**
   * Appends synchronously when possible. If Sora's line-layout race is active, the immutable
   * payload is queued and retried in FIFO order. A deferred append returns -1 because its final
   * insertion line is not yet knowable.
   */
  override fun append(text: CharSequence?): Int {
    val target = editor ?: return -1
    if (target.isReleased) return -1

    // Snapshot mutable CharSequences before they can cross a delayed/asynchronous boundary.
    val payload = text?.toString().orEmpty()

    synchronized(appendLock) {
      val startLine = (target.lineCount - 1).coerceAtLeast(0)
      if (payload.isEmpty()) {
        return startLine
      }

      // Never let a newer append overtake text already waiting for a retry.
      if (pendingAppends.isNotEmpty()) {
        pendingAppends.addLast(PendingAppend(payload))
        scheduleFlush(initialFlushDelayMs)
        return -1
      }

      try {
        val currentColumn =
            target.getText().getColumnCount(startLine).coerceAtLeast(0)
        target.getText().insert(startLine, currentColumn, payload)
        return startLine
      } catch (error: ArrayIndexOutOfBoundsException) {
        pendingAppends.addLast(PendingAppend(payload))
        log.warn("EditorFeatures.append encountered the Sora layout race; queued for retry", error)
        scheduleFlush(initialFlushDelayMs)
        return -1
      }
    }
  }

  private fun scheduleFlush(delayMs: Long) {
    val target = editor ?: return
    if (target.isReleased || !flushScheduled.compareAndSet(false, true)) {
      return
    }

    target.postDelayedInLifecycle(
        {
          flushScheduled.set(false)
          flushPending()
        },
        delayMs)
  }

  /**
   * Flushes queued appends in insertion order. A transient Sora layout failure keeps the head
   * item queued and schedules another bounded-backoff attempt; payloads are never silently
   * discarded after an arbitrary retry count.
   */
  private fun flushPending() {
    val target = editor ?: return
    if (target.isReleased) return

    synchronized(appendLock) {
      while (pendingAppends.isNotEmpty()) {
        val pending = pendingAppends.peekFirst()
        try {
          val currentLine = (target.lineCount - 1).coerceAtLeast(0)
          val currentColumn =
              target.getText().getColumnCount(currentLine).coerceAtLeast(0)
          target.getText().insert(currentLine, currentColumn, pending.text)
          pendingAppends.removeFirst()
        } catch (error: ArrayIndexOutOfBoundsException) {
          pending.flushAttempts++
          val shift = pending.flushAttempts.coerceAtMost(4)
          val retryDelay = (initialFlushDelayMs shl shift).coerceAtMost(maxFlushDelayMs)
          log.debug(
              "EditorFeatures.append retry deferred (attempt {}, pending count {})",
              pending.flushAttempts,
              pendingAppends.size,
              error)
          scheduleFlush(retryDelay)
          return
        }
      }
    }
  }

  private data class PendingAppend(
      val text: String,
      var flushAttempts: Int = 0,
  )

  override fun replaceContent(newContent: CharSequence?) {
    val replacement = newContent?.toString().orEmpty()
    withEditor {
      synchronized(appendLock) {
        // A full replacement supersedes append operations queued against the previous content.
        pendingAppends.clear()
        val lastLine = text.lineCount - 1
        val lastColumn = text.getColumnCount(lastLine)
        text.replace(0, 0, lastLine, lastColumn, replacement)
      }
    }
  }

  override fun goToEnd() {
    withEditor { moveSelection(SelectionMovement.TEXT_END) }
  }

  private inline fun <T> withEditor(crossinline action: IDEEditor.() -> T): T? {
    return editor?.run {
      if (isReleased) {
        null
      } else {
        action()
      }
    }
  }
}
