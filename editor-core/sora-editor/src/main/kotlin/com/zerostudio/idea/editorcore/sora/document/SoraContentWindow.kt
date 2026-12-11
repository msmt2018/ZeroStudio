package com.zerostudio.idea.editorcore.sora.document

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editorcore.sora.cursor.SoraContentCursorCoordinateMapper
import io.github.rosemoe.sora.text.Content
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A version-pinned Sora Content projection of one bounded Piece Tree document window.
 *
 * The snapshot lease is transferred to this object and remains alive until [close]. The Sora
 * Content is deliberately a disposable compatibility projection: edits must be committed to the
 * owning EditorDocument using [documentRange] and the captured [documentVersion], never by treating
 * Content as authoritative storage. No analyzer, renderer, TextMate or Sora highlighting engine
 * is created here.
 */
class SoraContentWindow private constructor(
  private val snapshot: DocumentSnapshot,
  val content: Content,
  val documentRange: TextRange,
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val cursorMapper: SoraContentCursorCoordinateMapper,
  val isComplete: Boolean,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  override fun close() {
    if (closed.compareAndSet(false, true)) snapshot.close()
  }

  companion object {
    const val DEFAULT_MAX_WINDOW_BYTES = 512 * 1024

    /**
     * Builds a Sora-compatible window from a stable snapshot without reading outside [maxBytes].
     * Ownership of [snapshot] transfers to the returned window, including on failure.
     */
    suspend fun open(
      snapshot: DocumentSnapshot,
      start: TextOffset,
      maxBytes: Int = DEFAULT_MAX_WINDOW_BYTES,
    ): SoraContentWindow {
      try {
        // The snapshot lease transfers to this factory at invocation, so every failure path,
        // including an invalid budget, must release it.
        require(maxBytes in 1..DEFAULT_MAX_WINDOW_BYTES) {
          "Sora compatibility windows are capped at $DEFAULT_MAX_WINDOW_BYTES bytes"
        }
        require(start.byteOffset <= snapshot.byteLength) {
          "Window start exceeds the captured document length"
        }
        val chunk = snapshot.read(
          TextRange(start, TextOffset(snapshot.byteLength)),
          maxBytes,
        )
        require(chunk.range.start == start) {
          "Snapshot returned a window with an unexpected start offset"
        }

        val base = snapshot.coordinateAt(start, TextCoordinateEncoding.UTF16)
        val content = Content(chunk.text)
        val lineStarts = LongArray(content.lineCount) { localLine ->
          if (localLine == 0) {
            start.byteOffset
          } else {
            snapshot.offsetAt(
              TextCoordinate(
                line = base.line + localLine,
                column = 0L,
                encoding = TextCoordinateEncoding.UTF16,
              ),
            ).byteOffset
          }
        }
        val mapper = SoraContentCursorCoordinateMapper(
          content = content,
          documentVersion = snapshot.version,
          lineStartOffsets = lineStarts,
        )
        return SoraContentWindow(
          snapshot = snapshot,
          content = content,
          documentRange = chunk.range,
          documentVersion = snapshot.version,
          cursorMapper = mapper,
          isComplete = chunk.isComplete,
        )
      } catch (failure: Throwable) {
        snapshot.close()
        throw failure
      }
    }
  }
}
